package com.poltavalight.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.poltavalight.data.ScheduleRepository
import com.poltavalight.data.SlotStatus
import com.poltavalight.data.analyzeCrossMidnightPhase
import com.poltavalight.widget.LightAppWidgetProvider
import java.util.Calendar

/**
 * Handles Doze-proof advance transition reminders and exact phase-boundary widget/ongoing updates.
 */
class OutageAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val repo = ScheduleRepository(context)
        val helper = NotificationHelper(context)
        val queue = repo.getSelectedQueueNumber()
        val queueTitle = repo.getSelectedQueueLabel()
        val settings = repo.getNotificationSettings()
        val today = repo.getCachedSchedule(queue)
        val tomorrow = repo.getCachedTomorrowSchedule(queue)
        val emergencies = repo.getCachedEmergencies()

        when (intent.action) {
            OutageAlarmScheduler.ACTION_PHASE_BOUNDARY -> {
                helper.syncOngoingStatusNotification(
                    queueTitle = queueTitle,
                    schedule = today,
                    tomorrowSchedule = tomorrow,
                    emergencies = emergencies,
                    enabled = settings.enabled && settings.ongoingIndicatorEnabled
                )
                LightAppWidgetProvider.updateAllWidgets(context)
                OutageAlarmScheduler.syncAlarms(context)
            }

            OutageAlarmScheduler.ACTION_ADVANCE_REMINDER -> {
                val cal = Calendar.getInstance()
                if (settings.enabled && !repo.isInQuietHours(cal)) {
                    val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
                    val phase = analyzeCrossMidnightPhase(today, tomorrow, nowMin)
                    val nextSt = phase?.nextStatus
                    if (phase != null && nextSt != null) {
                        val remaining = phase.remainingMinutes(nowMin)
                        val maxWindow = settings.reminderLeadMinutes + 12
                        val allowed = when (nextSt) {
                            SlotStatus.OFF, SlotStatus.SWITCHING -> settings.reminderEnabled
                            SlotStatus.ON -> settings.powerRestoredReminderEnabled &&
                                (phase.status == SlotStatus.OFF || phase.status == SlotStatus.SWITCHING)
                            SlotStatus.UNKNOWN -> false
                        }
                        if (allowed && remaining in 1..maxWindow) {
                            val prefs = context.getSharedPreferences("poltava_light_prefs", Context.MODE_PRIVATE)
                            val dayOffset = if (phase.trueEndAbsMin >= 1440) 1 else 0
                            val normMin = phase.trueEndAbsMin % 1440
                            val h = normMin / 60
                            val m = normMin % 60
                            val reminderKey = "${cal.get(Calendar.DAY_OF_YEAR) + dayOffset}_${queue}_${h}_${m}_${nextSt.name}"
                            val lastKey = prefs.getString("last_reminder_slot", "") ?: ""
                            if (lastKey != reminderKey) {
                                helper.showOutageReminderNotification(
                                    startTime = phase.endClockFormatted(),
                                    status = nextSt,
                                    queueName = queueTitle,
                                    leadMinutes = remaining
                                )
                                prefs.edit().putString("last_reminder_slot", reminderKey).apply()
                            }
                        }
                    }
                }
                OutageAlarmScheduler.syncAlarms(context)
            }
        }
    }
}
