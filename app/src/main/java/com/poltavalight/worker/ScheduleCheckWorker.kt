package com.poltavalight.worker

import android.content.Context
import android.util.Log
import androidx.work.*
import com.poltavalight.data.DailySchedule
import com.poltavalight.data.ScheduleRepository
import com.poltavalight.data.SlotStatus
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker that periodically checks POE every 15 minutes for:
 * - Emergency outages (GAV/SGAV)
 * - Today's schedule changes
 * - Tomorrow's schedule publication
 * - Upcoming outage/switching reminders (with midnight wrap-around support & quiet hours)
 * - Lock-screen live ongoing status indicator sync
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

        // Always keep lock-screen ongoing indicator fresh (even from cache)
        notificationHelper.syncOngoingStatusNotification(
            queueNumber = selectedQueue,
            schedule = result.schedule,
            enabled = settings.enabled && settings.ongoingIndicatorEnabled
        )

        if (result.error != null) {
            Log.w(TAG, "Check failed: ${result.error}")
            return Result.retry()
        }

        val cal = Calendar.getInstance()
        val inQuietHours = repository.isInQuietHours(cal)

        if (settings.enabled) {
            // 1. Emergency outages (GAV / SGAV) — always alerts if emergencyEnabled
            if (settings.emergencyEnabled && repository.hasNewEmergency(result.emergencies)) {
                notificationHelper.showEmergencyNotification(result.emergencies)
            }

            // 2. Tomorrow's schedule published alert
            val tomorrow = result.tomorrowSchedule
            if (tomorrow != null && tomorrow.slots.isNotEmpty() && tomorrow.rawHash.isNotEmpty()) {
                if (repository.hasNewTomorrowSchedule(tomorrow.rawHash)) {
                    if (settings.tomorrowPublishedEnabled && !inQuietHours) {
                        notificationHelper.showTomorrowSchedulePublishedNotification(queueLabel)
                    }
                    repository.saveTomorrowHash(tomorrow.rawHash)
                }
            }

            // 3. Today's schedule changes & upcoming outage reminder
            val schedule = result.schedule
            if (schedule != null && schedule.slots.isNotEmpty()) {
                if (settings.scheduleChangeEnabled && !inQuietHours && repository.hasScheduleChanged(schedule.rawHash)) {
                    notificationHelper.showScheduleChangedNotification(queueLabel)
                }

                if (settings.reminderEnabled && !inQuietHours) {
                    checkUpcomingOutageOrSwitching(
                        today = schedule,
                        tomorrow = tomorrow,
                        leadMinutes = settings.reminderLeadMinutes,
                        notificationHelper = notificationHelper,
                        queueLabel = queueLabel,
                        cal = cal
                    )
                }

                repository.saveCurrentState(schedule.rawHash, result.emergencies)
            }
        } else {
            // Still persist hashes so enabling notifications later doesn't fire stale alerts
            result.schedule?.let {
                if (it.rawHash.isNotEmpty()) repository.saveCurrentState(it.rawHash, result.emergencies)
            }
            result.tomorrowSchedule?.let {
                if (it.rawHash.isNotEmpty()) repository.saveTomorrowHash(it.rawHash)
            }
        }

        return Result.success()
    }

    /**
     * Checks upcoming outage/switching transitions within leadMinutes window,
     * properly handling midnight wrap-around (e.g. 23:45 -> 00:00 tomorrow).
     */
    private fun checkUpcomingOutageOrSwitching(
        today: DailySchedule,
        tomorrow: DailySchedule?,
        leadMinutes: Int,
        notificationHelper: NotificationHelper,
        queueLabel: String,
        cal: Calendar
    ) {
        val currentTotalMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val minDiff = (leadMinutes - 5).coerceAtLeast(3)
        val maxDiff = leadMinutes + 10

        // Build unified timeline: today's slots [0..1410] + tomorrow's first 2 hours [1440..1560]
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
            if (entry.status != SlotStatus.OFF && entry.status != SlotStatus.SWITCHING) continue

            val diff = entry.absMin - currentTotalMinutes
            if (diff in minDiff..maxDiff) {
                val prev = entries.getOrNull(i - 1)
                if (prev == null || prev.status == SlotStatus.ON) {
                    val timeStr = String.format(Locale.US, "%02d:%02d", entry.startHour, entry.startMin)
                    val prefs = applicationContext.getSharedPreferences("poltava_light_prefs", Context.MODE_PRIVATE)
                    val lastReminder = prefs.getString("last_reminder_slot", "") ?: ""
                    val dayOffset = if (entry.absMin >= 1440) 1 else 0
                    val reminderKey = "${cal.get(Calendar.DAY_OF_YEAR) + dayOffset}_${entry.startHour}_${entry.startMin}_${entry.status.name}"

                    if (lastReminder != reminderKey) {
                        notificationHelper.showOutageReminderNotification(
                            startTime = timeStr,
                            status = entry.status,
                            queueName = queueLabel,
                            leadMinutes = leadMinutes
                        )
                        prefs.edit().putString("last_reminder_slot", reminderKey).apply()
                    }
                }
            }
        }
    }
}
