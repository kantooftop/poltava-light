package com.poltavalight.worker

import android.content.Context
import android.util.Log
import androidx.work.*
import com.poltavalight.data.DailySchedule
import com.poltavalight.data.ScheduleRepository
import com.poltavalight.data.SlotStatus
import com.poltavalight.widget.LightAppWidgetProvider
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker that periodically checks POE every 15 minutes for:
 * - Genuinely active emergency outages (GAV/SGAV)
 * - Today's intra-day schedule changes (with per-queue diff summary)
 * - Tomorrow's schedule publication (with hours preview)
 * - Fallback transition reminders + re-arming exact AlarmManager triggers
 * - Lock-screen live ongoing status indicator & Home Screen Widgets sync
 */
class ScheduleCheckWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    companion object {
        const val WORK_NAME = "schedule_check_worker"
        private const val TAG = "ScheduleCheckWorker"

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<ScheduleCheckWorker>(
                15, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    1, TimeUnit.MINUTES
                )
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    override fun doWork(): Result {
        val repository = ScheduleRepository(applicationContext)
        val notificationHelper = NotificationHelper(applicationContext)
        val selectedQueue = repository.getSelectedQueueNumber()
        val queueLabel = repository.getSelectedQueueLabel()
        val settings = repository.getNotificationSettings()

        val result = repository.performCheck(selectedQueue)
        val cal = Calendar.getInstance()

        // Always sync lock-screen ongoing indicator, widgets, and exact AlarmManager triggers
        notificationHelper.syncOngoingStatusNotification(
            queueTitle = queueLabel,
            schedule = result.schedule,
            tomorrowSchedule = result.tomorrowSchedule,
            emergencies = result.emergencies,
            enabled = settings.enabled && settings.ongoingIndicatorEnabled
        )
        LightAppWidgetProvider.updateAllWidgets(applicationContext)
        OutageAlarmScheduler.syncAlarms(applicationContext)

        if (result.error != null) {
            Log.w(TAG, "Check failed: ${result.error}")
            return Result.retry()
        }

        val inQuietHours = repository.isInQuietHours(cal)

        if (settings.enabled) {
            // 1. Active Emergency outages (GAV / SGAV) — bypasses quiet hours
            if (settings.emergencyEnabled && repository.hasNewEmergency(result.emergencies, cal)) {
                notificationHelper.showEmergencyNotification(result.emergencies, cal)
            }

            // 2. Tomorrow's schedule published alert (per-queue hash)
            val tomorrow = result.tomorrowSchedule
            if (tomorrow != null && tomorrow.slots.isNotEmpty() && tomorrow.rawHash.isNotEmpty()) {
                if (repository.hasNewTomorrowSchedule(selectedQueue, tomorrow.rawHash)) {
                    if (settings.tomorrowPublishedEnabled && !inQuietHours) {
                        notificationHelper.showTomorrowSchedulePublishedNotification(queueLabel, tomorrow)
                    }
                    repository.saveTomorrowHash(selectedQueue, tomorrow.rawHash)
                }
            }

            // 3. Today's intra-day schedule changes & transition reminders
            val schedule = result.schedule
            if (schedule != null && schedule.slots.isNotEmpty()) {
                if (settings.scheduleChangeEnabled &&
                    !inQuietHours &&
                    repository.hasScheduleChanged(selectedQueue, schedule.date, schedule.rawHash)
                ) {
                    val diff = repository.getLatestScheduleDiff(selectedQueue)
                    notificationHelper.showScheduleChangedNotification(queueLabel, diff)
                }

                if (!inQuietHours && (settings.reminderEnabled || settings.powerRestoredReminderEnabled)) {
                    checkUpcomingTransitions(
                        queueNumber = selectedQueue,
                        today = schedule,
                        tomorrow = tomorrow,
                        leadMinutes = settings.reminderLeadMinutes,
                        remindOutage = settings.reminderEnabled,
                        remindRestore = settings.powerRestoredReminderEnabled,
                        notificationHelper = notificationHelper,
                        queueLabel = queueLabel,
                        cal = cal
                    )
                }

                repository.saveCurrentState(
                    queueNumber = selectedQueue,
                    scheduleDate = schedule.date,
                    scheduleHash = schedule.rawHash,
                    emergencies = result.emergencies,
                    cal = cal
                )
            } else {
                repository.saveCurrentState(
                    queueNumber = selectedQueue,
                    scheduleDate = "",
                    scheduleHash = "",
                    emergencies = result.emergencies,
                    cal = cal
                )
            }
        } else {
            val schedule = result.schedule
            repository.saveCurrentState(
                queueNumber = selectedQueue,
                scheduleDate = schedule?.date.orEmpty(),
                scheduleHash = schedule?.rawHash.orEmpty(),
                emergencies = result.emergencies,
                cal = cal
            )
            result.tomorrowSchedule?.let {
                if (it.rawHash.isNotEmpty()) repository.saveTomorrowHash(selectedQueue, it.rawHash)
            }
        }

        return Result.success()
    }

    private fun checkUpcomingTransitions(
        queueNumber: String,
        today: DailySchedule,
        tomorrow: DailySchedule?,
        leadMinutes: Int,
        remindOutage: Boolean,
        remindRestore: Boolean,
        notificationHelper: NotificationHelper,
        queueLabel: String,
        cal: Calendar
    ) {
        val currentTotalMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val minDiff = (leadMinutes - 5).coerceAtLeast(2)
        val maxDiff = leadMinutes + 10

        data class TimelineEntry(val absMin: Int, val startHour: Int, val startMin: Int, val status: SlotStatus)

        val entries = ArrayList<TimelineEntry>(54)
        for (s in today.slots) {
            entries.add(TimelineEntry(s.startHour * 60 + s.startMinute, s.startHour, s.startMinute, s.status))
        }
        if (tomorrow != null) {
            for (s in tomorrow.slots) {
                val m = s.startHour * 60 + s.startMinute
                if (m <= 120) {
                    entries.add(TimelineEntry(1440 + m, s.startHour, s.startMinute, s.status))
                }
            }
        }
        entries.sortBy { it.absMin }

        for (i in entries.indices) {
            val entry = entries[i]
            val prev = entries.getOrNull(i - 1) ?: continue
            if (prev.status == entry.status) continue

            val diff = entry.absMin - currentTotalMinutes
            if (diff !in minDiff..maxDiff) continue

            val shouldNotify = when (entry.status) {
                SlotStatus.OFF, SlotStatus.SWITCHING -> remindOutage && prev.status == SlotStatus.ON
                SlotStatus.ON -> remindRestore && (prev.status == SlotStatus.OFF || prev.status == SlotStatus.SWITCHING)
                SlotStatus.UNKNOWN -> false
            }
            if (!shouldNotify) continue

            val timeStr = String.format(Locale.US, "%02d:%02d", entry.startHour, entry.startMin)
            val prefs = applicationContext.getSharedPreferences("poltava_light_prefs", Context.MODE_PRIVATE)
            val lastReminder = prefs.getString("last_reminder_slot", "") ?: ""
            val dayOffset = if (entry.absMin >= 1440) 1 else 0
            val reminderKey = "${cal.get(Calendar.DAY_OF_YEAR) + dayOffset}_${queueNumber}_${entry.startHour}_${entry.startMin}_${entry.status.name}"

            if (lastReminder != reminderKey) {
                notificationHelper.showOutageReminderNotification(
                    startTime = timeStr,
                    status = entry.status,
                    queueName = queueLabel,
                    leadMinutes = diff
                )
                prefs.edit().putString("last_reminder_slot", reminderKey).apply()
            }
        }
    }
}
