package com.poltavalight.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.poltavalight.MainActivity
import com.poltavalight.R
import com.poltavalight.data.DailySchedule
import com.poltavalight.data.EmergencyEvent
import com.poltavalight.data.HardwareThemeMode
import com.poltavalight.data.ScheduleRepository
import com.poltavalight.data.SlotStatus
import com.poltavalight.data.analyzeCrossMidnightPhase
import com.poltavalight.data.formatDuration
import com.poltavalight.data.groupSlotsIntoBlocks
import com.poltavalight.worker.OutageAlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * Tactile Hardware Home Screen Widget for PoltavaLight — now with cross-midnight transition awareness,
 * custom location titles ("Дім · 4.2"), active GAV/SGAV emergency alert state, and OLED/TE-01 colors.
 */
class LightAppWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_WIDGET_REFRESH = "com.poltavalight.widget.ACTION_REFRESH"

        fun updateAllWidgets(context: Context) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, LightAppWidgetProvider::class.java)
            val ids = appWidgetManager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                val intent = Intent(context, LightAppWidgetProvider::class.java).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
                context.sendBroadcast(intent)
            }
            SplitAppWidgetProvider.updateAllWidgets(context)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val repository = ScheduleRepository(context)
        val queue = repository.getSelectedQueueNumber()
        val schedule = repository.getCachedSchedule(queue)
        val tomorrow = repository.getCachedTomorrowSchedule(queue)
        val emergencies = repository.getCachedEmergencies()
        val queueLabel = repository.getSelectedQueueLabel()
        val lastCheck = repository.getLastCheckTime()
        val themeMode = repository.getThemeMode()

        if (schedule == null || schedule.slots.isEmpty()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    repository.performCheck(queue)
                    OutageAlarmScheduler.syncAlarms(context)
                    updateAllWidgets(context)
                } catch (_: Exception) {
                    // Ignore network error on initial update
                }
            }
        }

        for (appWidgetId in appWidgetIds) {
            try {
                updateWidgetView(
                    context = context,
                    manager = appWidgetManager,
                    widgetId = appWidgetId,
                    schedule = schedule,
                    tomorrow = tomorrow,
                    emergencies = emergencies,
                    queueLabel = queueLabel,
                    lastCheckTime = lastCheck,
                    themeMode = themeMode
                )
            } catch (_: Exception) {
                // Prevent launcher crash
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)

        if (intent.action == ACTION_WIDGET_REFRESH) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val repo = ScheduleRepository(context)
                    repo.performCheck()
                    OutageAlarmScheduler.syncAlarms(context)
                    updateAllWidgets(context)
                } catch (_: Exception) {
                    // Ignore network failure in background refresh
                } finally {
                    pendingResult.finish()
                }
            }
        } else if (intent.action == ScheduleRepository.ACTION_SCHEDULE_UPDATED) {
            updateAllWidgets(context)
        }
    }

    private fun updateWidgetView(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        schedule: DailySchedule?,
        tomorrow: DailySchedule?,
        emergencies: List<EmergencyEvent>,
        queueLabel: String,
        lastCheckTime: String,
        themeMode: HardwareThemeMode
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_light_layout)

        views.setTextViewText(R.id.widget_queue_title, queueLabel)
        views.setTextViewText(R.id.widget_updated_time, "Оновлено: $lastCheckTime")

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            widgetId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

        val refreshIntent = Intent(context, LightAppWidgetProvider::class.java).apply {
            action = ACTION_WIDGET_REFRESH
        }
        val refreshPendingIntent = PendingIntent.getBroadcast(
            context,
            widgetId,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_btn_refresh, refreshPendingIntent)

        if (schedule == null || schedule.slots.isEmpty()) {
            views.setTextViewText(R.id.widget_status_text, "Невідомо")
            views.setTextColor(R.id.widget_status_text, Color.parseColor("#8E8E93"))
            views.setImageViewResource(R.id.widget_status_dot, R.drawable.widget_dot_switching)
            views.setTextViewText(R.id.widget_timer_text, "Торкніться для оновлення")
            views.setTextViewText(R.id.widget_subtitle_text, "Дані графіка відсутні")
            views.setTextViewText(R.id.widget_next_events, "")
            manager.updateAppWidget(widgetId, views)
            return
        }

        val cal = Calendar.getInstance()
        val curTotalMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val activeGav = emergencies.firstOrNull { it.isCurrentlyActive(curTotalMin, cal) }
        val phase = analyzeCrossMidnightPhase(schedule, tomorrow, curTotalMin)
        val currentStatus = phase?.status ?: SlotStatus.UNKNOWN

        val onHex = if (themeMode == HardwareThemeMode.NTH24_OLED) "#2EF29B" else "#B8FF3B"
        val offHex = if (themeMode == HardwareThemeMode.NTH24_OLED) "#FF3B30" else "#FF5A1F"

        val (statusColorHex, statusLabel, statusDotRes) = if (activeGav != null) {
            val tag = if (activeGav.typeId == 2) "СГАВ" else "ГАВ"
            Triple(offHex, "$tag · АВАРІЙНЕ", R.drawable.widget_dot_off)
        } else {
            when (currentStatus) {
                SlotStatus.ON -> Triple(onHex, "СВІТЛО Є", R.drawable.widget_dot_on)
                SlotStatus.OFF -> Triple(offHex, "СВІТЛА НЕМАЄ", R.drawable.widget_dot_off)
                SlotStatus.SWITCHING -> Triple("#FFB800", "ПЕРЕМИКАННЯ", R.drawable.widget_dot_switching)
                SlotStatus.UNKNOWN -> Triple("#858379", "НЕВІДОМО", R.drawable.widget_dot_switching)
            }
        }

        views.setTextViewText(R.id.widget_status_text, statusLabel)
        views.setTextColor(R.id.widget_status_text, Color.parseColor(statusColorHex))
        views.setImageViewResource(R.id.widget_status_dot, statusDotRes)

        if (phase != null && phase.nextStatus != null) {
            val remainingMin = phase.remainingMinutes(curTotalMin)
            val durationText = formatDuration(remainingMin)
            val nextTimeFormatted = phase.endClockFormatted()
            val daySuffix = if (phase.wrapsIntoTomorrow) " (завтра)" else ""

            val heroAction = when (phase.nextStatus) {
                SlotStatus.OFF -> "Вимкнення о $nextTimeFormatted$daySuffix"
                SlotStatus.ON -> "Світло о $nextTimeFormatted$daySuffix"
                SlotStatus.SWITCHING -> "Перемикання о $nextTimeFormatted$daySuffix"
                SlotStatus.UNKNOWN -> "Зміна о $nextTimeFormatted$daySuffix"
            }

            views.setTextViewText(R.id.widget_timer_text, heroAction)
            views.setTextViewText(R.id.widget_subtitle_text, "Залишилось: $durationText")
        } else if (phase != null) {
            val remText = formatDuration(phase.remainingMinutes(curTotalMin))
            val horizon = if (phase.wrapsIntoTomorrow) "завтра о ${phase.endClockFormatted()}" else "кінця доби"
            views.setTextViewText(R.id.widget_timer_text, statusLabel)
            views.setTextViewText(R.id.widget_subtitle_text, "До $horizon без змін ($remText)")
        } else {
            views.setTextViewText(R.id.widget_timer_text, statusLabel)
            views.setTextViewText(R.id.widget_subtitle_text, "До кінця доби змін немає")
        }

        val blocks = groupSlotsIntoBlocks(schedule.slots)
        val futureBlocks = blocks.filter { (it.startHour * 60 + it.startMinute) > curTotalMin }
        val previewItems = mutableListOf<String>()
        for (b in futureBlocks.take(2)) {
            val lbl = when (b.status) {
                SlotStatus.ON -> "Світло"
                SlotStatus.OFF -> "Вимкн."
                SlotStatus.SWITCHING -> "Перемик."
                SlotStatus.UNKNOWN -> "—"
            }
            previewItems.add(String.format(Locale.US, "%02d:%02d %s", b.startHour, b.startMinute, lbl))
        }
        if (previewItems.size < 2 && tomorrow != null && tomorrow.slots.isNotEmpty()) {
            val tBlocks = groupSlotsIntoBlocks(tomorrow.slots)
            val lastTodaySt = blocks.lastOrNull()?.status
            for (tb in tBlocks) {
                if (previewItems.isEmpty() && tb.status == lastTodaySt) continue
                val lbl = when (tb.status) {
                    SlotStatus.ON -> "Світло"
                    SlotStatus.OFF -> "Вимкн."
                    SlotStatus.SWITCHING -> "Перемик."
                    SlotStatus.UNKNOWN -> "—"
                }
                previewItems.add(String.format(Locale.US, "%02d:%02d %s (завтра)", tb.startHour, tb.startMinute, lbl))
                if (previewItems.size >= 2) break
            }
        }

        if (previewItems.isNotEmpty()) {
            views.setTextViewText(R.id.widget_next_events, "Далі: ${previewItems.joinToString(" • ")}")
        } else {
            views.setTextViewText(R.id.widget_next_events, "")
        }

        manager.updateAppWidget(widgetId, views)
    }
}
