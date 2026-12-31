package com.poltavalight.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.poltavalight.MainActivity
import com.poltavalight.R
import com.poltavalight.data.DailySchedule
import com.poltavalight.data.EmergencyEvent
import com.poltavalight.data.ScheduleDiff
import com.poltavalight.data.SlotStatus
import com.poltavalight.data.analyzeCrossMidnightPhase
import com.poltavalight.data.formatDuration
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * Helper for creating and showing notifications using strict Lucide icons (no emojis in system alerts),
 * cross-midnight countdown precision, schedule diff summaries, and active-only emergency checks.
 */
class NotificationHelper(private val context: Context) {

    companion object {
        const val CHANNEL_EMERGENCY = "emergency_channel"
        const val CHANNEL_SCHEDULE = "schedule_channel"
        const val CHANNEL_REMINDER = "reminder_channel"
        const val CHANNEL_ONGOING = "ongoing_channel"

        private const val NOTIFICATION_ID_EMERGENCY = 1001
        private const val NOTIFICATION_ID_SCHEDULE = 1002
        private const val NOTIFICATION_ID_REMINDER = 1003
        private const val NOTIFICATION_ID_ONGOING = 1004
        private const val NOTIFICATION_ID_TOMORROW = 1005
    }

    fun createChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val emergencyChannel = NotificationChannel(
            CHANNEL_EMERGENCY,
            "Аварійні відключення (ГАВ/СГАВ)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Термінові сповіщення про аварійні відключення"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 500, 200, 500, 200, 500)
        }

        val scheduleChannel = NotificationChannel(
            CHANNEL_SCHEDULE,
            "Зміна графіку",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Сповіщення про зміни в графіку відключень"
        }

        val reminderChannel = NotificationChannel(
            CHANNEL_REMINDER,
            "Нагадування перед зміною",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Попередження перед відключенням або увімкненням світла"
            enableVibration(true)
        }

        val ongoingChannel = NotificationChannel(
            CHANNEL_ONGOING,
            "Поточний статус (у шторці)",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Постійне тихе сповіщення з таймером та статусом світла"
            setShowBadge(false)
        }

        manager.createNotificationChannels(
            listOf(emergencyChannel, scheduleChannel, reminderChannel, ongoingChannel)
        )
    }

    /**
     * Show emergency notification ONLY for genuinely active GAV/SGAV events.
     */
    fun showEmergencyNotification(
        events: List<EmergencyEvent>,
        cal: Calendar = Calendar.getInstance()
    ) {
        if (!hasNotificationPermission()) return

        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val activeEvents = events.filter { it.isCurrentlyActive(nowMin, cal) }
        if (activeEvents.isEmpty()) return

        val event = activeEvents.first()
        val typeLabel = when (event.typeId) {
            1 -> "ГАВ"
            2 -> "СГАВ"
            else -> "Аварійне"
        }

        val title = "$typeLabel — Аварійне відключення"
        val time = String.format(Locale.US, "%02d:%02d", event.beginHour, event.beginMinute)
        val text = buildString {
            append("Діє з $time")
            if (event.reasonName.isNotBlank()) append(". ${event.reasonName}")
            if (event.note.isNotBlank()) append(". ${event.note}")
        }.trim()

        val notification = NotificationCompat.Builder(context, CHANNEL_EMERGENCY)
            .setSmallIcon(R.drawable.ic_lucide_zap_off)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(createMainIntent())
            .build()

        NotificationManagerCompat.from(context)
            .notify(NOTIFICATION_ID_EMERGENCY, notification)
    }

    /**
     * Show schedule change notification with human-readable delta (e.g. "+1 год 30 хв світла").
     */
    fun showScheduleChangedNotification(queueName: String, diff: ScheduleDiff? = null) {
        if (!hasNotificationPermission()) return

        val detailText = if (diff != null) {
            val deltaStr = when {
                diff.deltaLightMinutes > 0 -> "+${formatDuration(diff.deltaLightMinutes)} зі світлом"
                diff.deltaLightMinutes < 0 -> "-${formatDuration(abs(diff.deltaLightMinutes))} зі світлом"
                else -> "зсув годин без зміни загальної тривалості"
            }
            val sample = diff.changedRanges.take(2).joinToString("; ")
            "$queueName: $deltaStr ($sample)."
        } else {
            "Графік відключень ($queueName) оновився. Торкніться для перегляду."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_SCHEDULE)
            .setSmallIcon(R.drawable.ic_lucide_refresh_cw)
            .setContentTitle("Графік оновлено · $queueName")
            .setContentText(detailText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detailText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(createMainIntent())
            .build()

        NotificationManagerCompat.from(context)
            .notify(NOTIFICATION_ID_SCHEDULE, notification)
    }

    /**
     * Notify user when POE publishes tomorrow's schedule.
     */
    fun showTomorrowSchedulePublishedNotification(
        queueName: String,
        tomorrow: DailySchedule? = null
    ) {
        if (!hasNotificationPermission()) return

        val statsText = tomorrow?.calculateStats()?.let { st ->
            String.format(Locale.US, "Зі світлом: %.1f год, без світла: %.1f год.", st.hoursOn, st.hoursOff)
        } ?: "Торкніться, щоб переглянути розклад."

        val text = "$queueName: $statsText"
        val notification = NotificationCompat.Builder(context, CHANNEL_SCHEDULE)
            .setSmallIcon(R.drawable.ic_lucide_clock)
            .setContentTitle("Опубліковано графік на завтра")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(createMainIntent())
            .build()

        NotificationManagerCompat.from(context)
            .notify(NOTIFICATION_ID_TOMORROW, notification)
    }

    /**
     * Show smart advance reminder before OFF, SWITCHING, or ON (power restoration).
     */
    fun showOutageReminderNotification(
        startTime: String,
        status: SlotStatus,
        queueName: String,
        leadMinutes: Int = 15
    ) {
        if (!hasNotificationPermission()) return

        val iconRes = when (status) {
            SlotStatus.ON -> R.drawable.ic_lucide_lightbulb
            SlotStatus.OFF -> R.drawable.ic_lucide_lightbulb_off
            else -> R.drawable.ic_lucide_clock
        }

        val (title, text) = when (status) {
            SlotStatus.OFF -> Pair(
                "Відключення за $leadMinutes хв",
                "$queueName: планове знеструмлення о $startTime. Збережіть роботу та зарядіть пристрої."
            )
            SlotStatus.SWITCHING -> Pair(
                "Перемикання за $leadMinutes хв",
                "$queueName: можливе перемикання о $startTime."
            )
            SlotStatus.ON -> Pair(
                "Світло увімкнуть за $leadMinutes хв",
                "$queueName: очікується відновлення живлення за графіком о $startTime."
            )
            SlotStatus.UNKNOWN -> Pair(
                "Зміна статусу за $leadMinutes хв",
                "$queueName: зміна графіка о $startTime."
            )
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDER)
            .setSmallIcon(iconRes)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(createMainIntent())
            .build()

        NotificationManagerCompat.from(context)
            .notify(NOTIFICATION_ID_REMINDER, notification)
    }

    /**
     * Sync live ongoing status indicator in status drawer & lock screen with cross-midnight & GAV awareness.
     */
    fun syncOngoingStatusNotification(
        queueTitle: String,
        schedule: DailySchedule?,
        tomorrowSchedule: DailySchedule? = null,
        emergencies: List<EmergencyEvent> = emptyList(),
        enabled: Boolean
    ) {
        if (!enabled || !hasNotificationPermission()) {
            cancelOngoingNotification()
            return
        }
        if (schedule == null || schedule.slots.isEmpty()) {
            updateOngoingNotification(
                queueName = queueTitle,
                statusText = "Очікування даних",
                subtitleText = "Торкніться для оновлення графіка",
                isPowerOn = true
            )
            return
        }

        val cal = Calendar.getInstance()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val activeGav = emergencies.firstOrNull { it.isCurrentlyActive(nowMin, cal) }
        val phase = analyzeCrossMidnightPhase(schedule, tomorrowSchedule, nowMin)

        if (phase == null) {
            cancelOngoingNotification()
            return
        }

        val statusLabel = if (activeGav != null) {
            val tag = if (activeGav.typeId == 2) "СГАВ" else "ГАВ"
            "$tag · АВАРІЙНЕ"
        } else {
            when (phase.status) {
                SlotStatus.ON -> "СВІТЛО Є"
                SlotStatus.OFF -> "СВІТЛА НЕМАЄ"
                SlotStatus.SWITCHING -> "ПЕРЕМИКАННЯ"
                SlotStatus.UNKNOWN -> "НЕВІДОМО"
            }
        }

        val remMin = phase.remainingMinutes(nowMin)
        val endStr = phase.endClockFormatted()
        val dayNote = if (phase.wrapsIntoTomorrow) " завтра" else ""
        val subtitle = if (phase.nextStatus != null) {
            val nextWord = when (phase.nextStatus) {
                SlotStatus.OFF -> "Вимкнення"
                SlotStatus.ON -> "Увімкнення"
                SlotStatus.SWITCHING -> "Перемикання"
                SlotStatus.UNKNOWN -> "Зміна"
            }
            "$nextWord о $endStr$dayNote • залишилось ${formatDuration(remMin)}"
        } else {
            "До $endStr$dayNote без змін • залишилось ${formatDuration(remMin)}"
        }

        updateOngoingNotification(
            queueName = queueTitle,
            statusText = statusLabel,
            subtitleText = subtitle,
            isPowerOn = activeGav == null && phase.status != SlotStatus.OFF
        )
    }

    fun updateOngoingNotification(
        queueName: String,
        statusText: String,
        subtitleText: String,
        isPowerOn: Boolean = true
    ) {
        if (!hasNotificationPermission()) return

        val notification = NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(if (isPowerOn) R.drawable.ic_lucide_zap else R.drawable.ic_lucide_zap_off)
            .setContentTitle("$queueName · $statusText")
            .setContentText(subtitleText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(createMainIntent())
            .build()

        NotificationManagerCompat.from(context)
            .notify(NOTIFICATION_ID_ONGOING, notification)
    }

    fun cancelOngoingNotification() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_ONGOING)
    }

    private fun createMainIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        return PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
