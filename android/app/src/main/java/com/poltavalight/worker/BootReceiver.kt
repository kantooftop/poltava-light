package com.poltavalight.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.poltavalight.data.ScheduleRepository
import com.poltavalight.widget.LightAppWidgetProvider

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                ScheduleCheckWorker.enqueue(context)
                OutageAlarmScheduler.syncAlarms(context)
                LightAppWidgetProvider.updateAllWidgets(context)

                val repo = ScheduleRepository(context)
                val settings = repo.getNotificationSettings()
                val queue = repo.getSelectedQueueNumber()
                NotificationHelper(context).syncOngoingStatusNotification(
                    queueTitle = repo.getSelectedQueueLabel(),
                    schedule = repo.getCachedSchedule(queue),
                    tomorrowSchedule = repo.getCachedTomorrowSchedule(queue),
                    emergencies = repo.getCachedEmergencies(),
                    enabled = settings.enabled && settings.ongoingIndicatorEnabled
                )
            }
        }
    }
}
