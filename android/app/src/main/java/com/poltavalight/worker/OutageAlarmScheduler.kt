package com.poltavalight.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.poltavalight.data.ScheduleRepository
import com.poltavalight.data.SlotStatus
import com.poltavalight.data.analyzeCrossMidnightPhase
import java.util.Calendar

/**
 * Schedules Doze-resilient RTC_WAKEUP alarms via AlarmManager.setAndAllowWhileIdle
 * (requires zero special SCHEDULE_EXACT_ALARM permissions on Android 12–14+):
 * 1) Advance transition reminder (10 / 15 / 30 min before power cut or power return).
 * 2) Exact phase-boundary refresh (+2s past 00 / 30 min mark) so widgets and lock-screen
 *    ongoing notification flip immediately when an outage begins or ends.
 */
object OutageAlarmScheduler {

    const val ACTION_ADVANCE_REMINDER = "com.poltavalight.alarm.ACTION_ADVANCE_REMINDER"
    const val ACTION_PHASE_BOUNDARY = "com.poltavalight.alarm.ACTION_PHASE_BOUNDARY"

    private const val REQ_BOUNDARY = 4101
    private const val REQ_REMINDER = 4102

    fun syncAlarms(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val repo = ScheduleRepository(context)
        val queue = repo.getSelectedQueueNumber()
        val today = repo.getCachedSchedule(queue)
        val tomorrow = repo.getCachedTomorrowSchedule(queue)
        val settings = repo.getNotificationSettings()

        val nowCal = Calendar.getInstance()
        val nowMillis = nowCal.timeInMillis
        val nowMin = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)

        val phase = analyzeCrossMidnightPhase(today, tomorrow, nowMin)
        if (phase == null) {
            cancelAlarm(context, alarmManager, ACTION_BOUNDARY = true)
            cancelAlarm(context, alarmManager, ACTION_BOUNDARY = false)
            return
        }

        // Midnight base of today 00:00:00.000
        val startOfDayMillis = (nowCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val boundaryMillis = startOfDayMillis + phase.trueEndAbsMin * 60_000L

        // 1. Schedule Phase Boundary Refresh (+2s after slot boundary) for widgets & lock screen
        if (boundaryMillis + 2_000L > nowMillis + 5_000L) {
            val boundaryPi = buildPendingIntent(context, ACTION_PHASE_BOUNDARY, REQ_BOUNDARY)
            try {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    boundaryMillis + 2_000L,
                    boundaryPi
                )
            } catch (_: Exception) {
                // Fallback on restricted OEM devices
            }
        }

        // 2. Schedule Advance Transition Reminder
        val nextSt = phase.nextStatus
        val shouldRemindForNext = settings.enabled && nextSt != null && when (nextSt) {
            SlotStatus.OFF, SlotStatus.SWITCHING -> settings.reminderEnabled
            SlotStatus.ON -> settings.powerRestoredReminderEnabled &&
                (phase.status == SlotStatus.OFF || phase.status == SlotStatus.SWITCHING)
            SlotStatus.UNKNOWN -> false
        }

        if (shouldRemindForNext) {
            val reminderMillis = boundaryMillis - settings.reminderLeadMinutes * 60_000L
            if (reminderMillis > nowMillis + 5_000L) {
                val reminderPi = buildPendingIntent(context, ACTION_ADVANCE_REMINDER, REQ_REMINDER)
                try {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        reminderMillis,
                        reminderPi
                    )
                } catch (_: Exception) {
                    // Ignore OEM restriction
                }
            } else {
                cancelAlarm(context, alarmManager, ACTION_BOUNDARY = false)
            }
        } else {
            cancelAlarm(context, alarmManager, ACTION_BOUNDARY = false)
        }
    }

    private fun cancelAlarm(context: Context, alarmManager: AlarmManager, ACTION_BOUNDARY: Boolean) {
        val action = if (ACTION_BOUNDARY) ACTION_PHASE_BOUNDARY else ACTION_ADVANCE_REMINDER
        val req = if (ACTION_BOUNDARY) REQ_BOUNDARY else REQ_REMINDER
        val pi = buildPendingIntent(context, action, req)
        try {
            alarmManager.cancel(pi)
        } catch (_: Exception) {
            // Ignore
        }
    }

    private fun buildPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, OutageAlarmReceiver::class.java).apply {
            this.action = action
            setPackage(context.packageName)
        }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
