package com.poltavalight

import android.app.Application
import com.poltavalight.worker.NotificationHelper
import com.poltavalight.worker.OutageAlarmScheduler
import com.poltavalight.worker.ScheduleCheckWorker

/**
 * Application class — initializes notification channels, enqueues the periodic background worker,
 * and arms Doze-resilient transition alarms on app start.
 */
class PoltavaLightApp : Application() {

    override fun onCreate() {
        super.onCreate()

        NotificationHelper(this).createChannels()
        ScheduleCheckWorker.enqueue(this)
        OutageAlarmScheduler.syncAlarms(this)
    }
}
