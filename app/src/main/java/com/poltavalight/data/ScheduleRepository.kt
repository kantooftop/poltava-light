package com.poltavalight.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Repository combining concurrent API fetching, single-pass HTML parsing,
 * compact multi-queue offline caching (Today + Tomorrow for all 12 queues),
 * and hardware theme state persistence.
 */
class ScheduleRepository(private val context: Context) {

    private val api = PoeApiService()
    private val parser = ScheduleParser()
    private val prefs: SharedPreferences =
        context.getSharedPreferences("poltava_light_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_LAST_SCHEDULE_HASH = "last_schedule_hash"
        private const val KEY_LAST_EMERGENCY_IDS = "last_emergency_ids"
        private const val KEY_LAST_CHECK_TIME = "last_check_time"
        private const val KEY_LAST_CHECK_TIMESTAMP = "last_check_timestamp"
        private const val KEY_CACHED_SCHEDULE_DATE = "cached_schedule_date"
        private const val KEY_CACHED_SCHEDULE_SUMMARY = "cached_schedule_summary"
        private const val KEY_CACHED_TOMORROW_DATE = "cached_tomorrow_date"
        private const val KEY_CACHED_EMERGENCIES_JSON = "cached_emergencies_json"
        private const val KEY_SELECTED_QUEUE = "selected_queue"
        private const val KEY_SELECTED_QUEUE_LABEL = "selected_queue_label"
        private const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
        private const val KEY_NOTIFY_EMERGENCY = "notify_emergency"
        private const val KEY_NOTIFY_SCHEDULE_CHANGE = "notify_schedule_change"
        private const val KEY_NOTIFY_TOMORROW = "notify_tomorrow_published"
        private const val KEY_NOTIFY_REMINDER = "notify_reminder"
        private const val KEY_REMINDER_LEAD_MIN = "reminder_lead_minutes"
        private const val KEY_QUIET_HOURS = "quiet_hours_enabled"
        private const val KEY_ONGOING_INDICATOR = "ongoing_indicator_enabled"
        private const val KEY_LAST_TOMORROW_HASH = "last_tomorrow_hash"
        private const val KEY_BATTERY_PROMPT_SHOWN = "battery_prompt_shown"

        const val ACTION_SCHEDULE_UPDATED = "com.poltavalight.action.SCHEDULE_UPDATED"

        val ALL_POLTAVA_QUEUES = listOf(
            "1.1", "1.2",
            "2.1", "2.2",
            "3.1", "3.2",
            "4.1", "4.2",
            "5.1", "5.2",
            "6.1", "6.2"
        )

        private val IO_POOL = Executors.newFixedThreadPool(2)
    }

    fun getSelectedQueueNumber(): String {
        return prefs.getString(KEY_SELECTED_QUEUE, "4.2") ?: "4.2"
    }

    fun getSelectedQueueLabel(): String {
        return "Черга ${getSelectedQueueNumber()}"
    }

    fun setSelectedQueue(queueNumber: String, label: String = "Черга $queueNumber") {
        prefs.edit()
            .putString(KEY_SELECTED_QUEUE, queueNumber)
            .putString(KEY_SELECTED_QUEUE_LABEL, "Черга $queueNumber")
            .apply()
    }

    fun getNotificationSettings(): NotificationSettings {
        return NotificationSettings(
            enabled = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true),
            emergencyEnabled = prefs.getBoolean(KEY_NOTIFY_EMERGENCY, true),
            scheduleChangeEnabled = prefs.getBoolean(KEY_NOTIFY_SCHEDULE_CHANGE, true),
            tomorrowPublishedEnabled = prefs.getBoolean(KEY_NOTIFY_TOMORROW, true),
            reminderEnabled = prefs.getBoolean(KEY_NOTIFY_REMINDER, true),
            reminderLeadMinutes = prefs.getInt(KEY_REMINDER_LEAD_MIN, 15),
            quietHoursEnabled = prefs.getBoolean(KEY_QUIET_HOURS, false),
            ongoingIndicatorEnabled = prefs.getBoolean(KEY_ONGOING_INDICATOR, false)
        )
    }

    fun saveNotificationSettings(settings: NotificationSettings) {
        prefs.edit()
            .putBoolean(KEY_NOTIFICATIONS_ENABLED, settings.enabled)
            .putBoolean(KEY_NOTIFY_EMERGENCY, settings.emergencyEnabled)
            .putBoolean(KEY_NOTIFY_SCHEDULE_CHANGE, settings.scheduleChangeEnabled)
            .putBoolean(KEY_NOTIFY_TOMORROW, settings.tomorrowPublishedEnabled)
            .putBoolean(KEY_NOTIFY_REMINDER, settings.reminderEnabled)
            .putInt(KEY_REMINDER_LEAD_MIN, settings.reminderLeadMinutes)
            .putBoolean(KEY_QUIET_HOURS, settings.quietHoursEnabled)
            .putBoolean(KEY_ONGOING_INDICATOR, settings.ongoingIndicatorEnabled)
            .apply()
    }

    fun isInQuietHours(cal: java.util.Calendar = java.util.Calendar.getInstance()): Boolean {
        if (!prefs.getBoolean(KEY_QUIET_HOURS, false)) return false
        val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
        return hour >= 23 || hour < 7
    }

    fun hasNewTomorrowSchedule(tomorrowHash: String): Boolean {
        if (tomorrowHash.isBlank()) return false
        val lastHash = prefs.getString(KEY_LAST_TOMORROW_HASH, "") ?: ""
        return lastHash != tomorrowHash
    }

    fun saveTomorrowHash(tomorrowHash: String) {
        prefs.edit().putString(KEY_LAST_TOMORROW_HASH, tomorrowHash).apply()
    }

    fun hasAskedBatteryOptimization(): Boolean {
        return prefs.getBoolean(KEY_BATTERY_PROMPT_SHOWN, false)
    }

    fun markBatteryOptimizationAsked() {
        prefs.edit().putBoolean(KEY_BATTERY_PROMPT_SHOWN, true).apply()
    }

    fun isNotificationsEnabled(): Boolean {
        return prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled).apply()
    }

    fun getSavedQueues(): List<SavedQueue> {
        return ALL_POLTAVA_QUEUES.map { q ->
            SavedQueue(id = q, label = "Черга $q", queueNumber = q)
        }
    }

    /**
     * Returns true if all 12 queues were fetched recently, allowing 0ms queue switching
     * without redundant network traffic.
     */
    fun isCacheFresh(maxAgeMs: Long = 90_000L): Boolean {
        val lastTs = prefs.getLong(KEY_LAST_CHECK_TIMESTAMP, 0L)
        if (lastTs == 0L) return false
        return (System.currentTimeMillis() - lastTs) in 0..maxAgeMs
    }

    /**
     * Concurrent fetch (GPV HTML + Emergency JSON in parallel) + single-pass DOM parse
     * + atomic SharedPreferences batch write for all 12 queues (Today & Tomorrow).
     */
    fun performCheck(queueNumber: String = getSelectedQueueNumber()): CheckResult {
        return try {
            val gpvFuture = IO_POOL.submit(Callable { api.fetchGpvHtml() })
            val emergencyFuture = IO_POOL.submit(Callable { api.fetchEmergencyJson() })

            val gpvHtml = gpvFuture.get()
            val emergencyJson = emergencyFuture.get()

            val bundle = parser.parseFullGpvDocument(gpvHtml)
            val schedule = bundle.todayQueues[queueNumber]
                ?: DailySchedule(date = bundle.dateText, slots = emptyList(), summaryText = bundle.summaryText)
            val tomorrowSchedule = bundle.tomorrowQueues[queueNumber]
            val emergencies = parser.parseEmergencyJson(emergencyJson)

            val checkTime = currentTimeFormatted()
            val now = System.currentTimeMillis()

            persistFullSnapshot(
                bundle = bundle,
                emergencies = emergencies,
                checkTime = checkTime,
                timestamp = now
            )

            notifyDataUpdated()

            CheckResult(
                schedule = schedule,
                tomorrowSchedule = tomorrowSchedule,
                emergencies = emergencies
            )
        } catch (e: Exception) {
            val causeMsg = e.cause?.localizedMessage ?: e.localizedMessage ?: "Помилка зв'язку з сайтом обленерго"
            CheckResult(
                schedule = getCachedSchedule(queueNumber),
                tomorrowSchedule = getCachedTomorrowSchedule(queueNumber),
                emergencies = getCachedEmergencies(),
                error = causeMsg
            )
        }
    }

    fun getCachedCheckResult(queueNumber: String = getSelectedQueueNumber()): CheckResult {
        return CheckResult(
            schedule = getCachedSchedule(queueNumber),
            tomorrowSchedule = getCachedTomorrowSchedule(queueNumber),
            emergencies = getCachedEmergencies()
        )
    }

    fun hasScheduleChanged(newHash: String): Boolean {
        val lastHash = prefs.getString(KEY_LAST_SCHEDULE_HASH, "") ?: ""
        return lastHash.isNotEmpty() && lastHash != newHash
    }

    fun hasNewEmergency(emergencies: List<EmergencyEvent>): Boolean {
        val activeEmergencies = emergencies.filter { it.typeId == 1 || it.typeId == 2 }
        if (activeEmergencies.isEmpty()) return false

        val newIds = activeEmergencies.map { "${it.typeId}_${it.date}_${it.beginHour}:${it.beginMinute}" }
            .toSet()
            .joinToString(",")

        val lastIds = prefs.getString(KEY_LAST_EMERGENCY_IDS, "") ?: ""
        return newIds != lastIds
    }

    fun saveCurrentState(scheduleHash: String, emergencies: List<EmergencyEvent>) {
        val emergencyIds = emergencies
            .filter { it.typeId == 1 || it.typeId == 2 }
            .map { "${it.typeId}_${it.date}_${it.beginHour}:${it.beginMinute}" }
            .toSet()
            .joinToString(",")

        prefs.edit()
            .putString(KEY_LAST_SCHEDULE_HASH, scheduleHash)
            .putString(KEY_LAST_EMERGENCY_IDS, emergencyIds)
            .apply()
    }

    fun getLastCheckTime(): String {
        return prefs.getString(KEY_LAST_CHECK_TIME, "—") ?: "—"
    }

    fun getRelativeUpdateTime(): String {
        val lastTs = prefs.getLong(KEY_LAST_CHECK_TIMESTAMP, 0L)
        if (lastTs == 0L) {
            val t = prefs.getString(KEY_LAST_CHECK_TIME, "") ?: ""
            return if (t.isNotEmpty()) t else "нещодавно"
        }
        val diffMinutes = ((System.currentTimeMillis() - lastTs) / (1000 * 60)).toInt()
        return when {
            diffMinutes < 1 -> "щойно"
            diffMinutes < 60 -> "$diffMinutes хв тому"
            diffMinutes < 1440 -> "${diffMinutes / 60} год тому"
            else -> "понад добу тому"
        }
    }

    private fun currentTimeFormatted(): String {
        val sdf = SimpleDateFormat("HH:mm dd.MM", Locale("uk", "UA"))
        return sdf.format(Date())
    }

    private fun serializeSlotsCompact(slots: List<TimeSlot>): String {
        val arr = JSONArray()
        for (slot in slots) {
            val obj = JSONObject()
            obj.put("h", slot.startHour)
            obj.put("m", slot.startMinute)
            obj.put("s", slot.status.name)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun persistFullSnapshot(
        bundle: ParsedGpvBundle,
        emergencies: List<EmergencyEvent>,
        checkTime: String,
        timestamp: Long
    ) {
        try {
            val editor = prefs.edit()
            editor.putString(KEY_LAST_CHECK_TIME, checkTime)
            editor.putLong(KEY_LAST_CHECK_TIMESTAMP, timestamp)
            editor.putString(KEY_CACHED_SCHEDULE_DATE, bundle.dateText)
            editor.putString(KEY_CACHED_SCHEDULE_SUMMARY, bundle.summaryText)

            for ((queueNum, schedule) in bundle.todayQueues) {
                editor.putString("cached_slots_$queueNum", serializeSlotsCompact(schedule.slots))
            }

            if (bundle.tomorrowQueues.isNotEmpty()) {
                val firstTomorrowDate = bundle.tomorrowQueues.values.firstOrNull()?.date ?: "Завтра"
                editor.putString(KEY_CACHED_TOMORROW_DATE, firstTomorrowDate)
                for ((queueNum, tmrSchedule) in bundle.tomorrowQueues) {
                    editor.putString("cached_tomorrow_slots_$queueNum", serializeSlotsCompact(tmrSchedule.slots))
                }
            } else {
                editor.remove(KEY_CACHED_TOMORROW_DATE)
                for (q in ALL_POLTAVA_QUEUES) {
                    editor.remove("cached_tomorrow_slots_$q")
                }
            }

            val emArr = JSONArray()
            for (ev in emergencies) {
                val obj = JSONObject()
                obj.put("date", ev.date)
                obj.put("bh", ev.beginHour)
                obj.put("bm", ev.beginMinute)
                obj.put("eh", ev.endHour)
                obj.put("em", ev.endMinute)
                obj.put("tn", ev.typeName)
                obj.put("ti", ev.typeId)
                obj.put("rn", ev.reasonName)
                obj.put("note", ev.note)
                obj.put("vol", ev.volume)
                emArr.put(obj)
            }
            editor.putString(KEY_CACHED_EMERGENCIES_JSON, emArr.toString())
            editor.apply()
        } catch (_: Exception) {
            // Ignore disk write failure
        }
    }

    fun getCachedSchedule(queueNumber: String = getSelectedQueueNumber()): DailySchedule? {
        val raw = prefs.getString("cached_slots_$queueNumber", null)
            ?: prefs.getString("cached_schedule_slots", null)
            ?: return null

        return try {
            val arr = JSONArray(raw)
            val slots = ArrayList<TimeSlot>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                slots.add(
                    TimeSlot(
                        startHour = obj.getInt("h"),
                        startMinute = obj.getInt("m"),
                        status = SlotStatus.valueOf(obj.getString("s"))
                    )
                )
            }
            val date = prefs.getString(KEY_CACHED_SCHEDULE_DATE, "") ?: ""
            val summary = prefs.getString(KEY_CACHED_SCHEDULE_SUMMARY, "") ?: ""
            DailySchedule(
                date = date,
                slots = slots,
                summaryText = summary
            )
        } catch (_: Exception) {
            null
        }
    }

    fun getCachedAllQueues(): Map<String, DailySchedule?> {
        return ALL_POLTAVA_QUEUES.associateWith { q ->
            if (prefs.contains("cached_slots_$q")) getCachedSchedule(q) else null
        }
    }

    fun getCachedTomorrowSchedule(queueNumber: String = getSelectedQueueNumber()): DailySchedule? {
        val raw = prefs.getString("cached_tomorrow_slots_$queueNumber", null) ?: return null
        return try {
            val arr = JSONArray(raw)
            val slots = ArrayList<TimeSlot>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                slots.add(
                    TimeSlot(
                        startHour = obj.getInt("h"),
                        startMinute = obj.getInt("m"),
                        status = SlotStatus.valueOf(obj.getString("s"))
                    )
                )
            }
            if (slots.isEmpty()) return null
            val date = prefs.getString(KEY_CACHED_TOMORROW_DATE, "Завтра") ?: "Завтра"
            DailySchedule(
                date = date,
                slots = slots,
                summaryText = "Опубліковано графік на завтра"
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun cleanStr(value: String?): String {
        if (value == null) return ""
        val trimmed = value.trim()
        return if (trimmed.equals("null", ignoreCase = true) || trimmed.equals("undefined", ignoreCase = true)) {
            ""
        } else {
            trimmed
        }
    }

    fun getCachedEmergencies(): List<EmergencyEvent> {
        val raw = prefs.getString(KEY_CACHED_EMERGENCIES_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<EmergencyEvent>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    EmergencyEvent(
                        date = cleanStr(obj.optString("date", "")),
                        beginHour = obj.optInt("bh", 0),
                        beginMinute = obj.optInt("bm", 0),
                        endHour = obj.optInt("eh", 0),
                        endMinute = obj.optInt("em", 0),
                        typeName = cleanStr(obj.optString("tn", "")),
                        typeId = obj.optInt("ti", 0),
                        reasonName = cleanStr(obj.optString("rn", "")),
                        note = cleanStr(obj.optString("note", "")),
                        createdDate = "",
                        volume = obj.optInt("vol", 0)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun notifyDataUpdated() {
        try {
            val intent = Intent(ACTION_SCHEDULE_UPDATED).apply {
                setPackage(context.packageName)
            }
            context.sendBroadcast(intent)
        } catch (_: Exception) {
            // Ignore broadcast failure
        }
    }
}
