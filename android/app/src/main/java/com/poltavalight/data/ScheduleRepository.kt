package com.poltavalight.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Repository combining concurrent API fetching, single-pass HTML parsing,
 * compact multi-queue offline caching (Today + Tomorrow for all 12 queues),
 * automatic offline midnight rollover, per-queue diff tracking, pinned named locations,
 * and dual hardware theme persistence.
 */
class ScheduleRepository(private val context: Context) {

    private val api = PoeApiService()
    private val parser = ScheduleParser()
    private val prefs: SharedPreferences =
        context.getSharedPreferences("poltava_light_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_LAST_EMERGENCY_IDS = "last_emergency_ids"
        private const val KEY_LAST_CHECK_TIME = "last_check_time"
        private const val KEY_LAST_CHECK_TIMESTAMP = "last_check_timestamp"
        private const val KEY_CACHED_TODAY_YMD = "cached_today_ymd"
        private const val KEY_CACHED_SCHEDULE_DATE = "cached_schedule_date"
        private const val KEY_CACHED_SCHEDULE_SUMMARY = "cached_schedule_summary"
        private const val KEY_CACHED_POE_UPDATED_AT = "cached_poe_updated_at"
        private const val KEY_CACHED_DISPATCH_SPANS = "cached_dispatch_spans"
        private const val KEY_CACHED_TOMORROW_DATE = "cached_tomorrow_date"
        private const val KEY_CACHED_TOMORROW_SUMMARY = "cached_tomorrow_summary"
        private const val KEY_CACHED_TOMORROW_SPANS = "cached_tomorrow_spans"
        private const val KEY_CACHED_EMERGENCIES_JSON = "cached_emergencies_json"

        private const val KEY_SELECTED_QUEUE = "selected_queue"
        private const val KEY_PINNED_QUEUES = "pinned_queues_json"
        private const val KEY_QUEUE_CUSTOM_NAMES = "queue_custom_names_json"

        private const val KEY_THEME_MODE = "hardware_theme_mode"
        private const val KEY_VISUALIZER_MODE = "hero_visualizer_mode"

        private const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
        private const val KEY_NOTIFY_EMERGENCY = "notify_emergency"
        private const val KEY_NOTIFY_SCHEDULE_CHANGE = "notify_schedule_change"
        private const val KEY_NOTIFY_TOMORROW = "notify_tomorrow_published"
        private const val KEY_NOTIFY_REMINDER = "notify_reminder"
        private const val KEY_NOTIFY_POWER_RESTORED = "notify_power_restored"
        private const val KEY_REMINDER_LEAD_MIN = "reminder_lead_minutes"
        private const val KEY_QUIET_HOURS = "quiet_hours_enabled"
        private const val KEY_ONGOING_INDICATOR = "ongoing_indicator_enabled"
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

        val LOCATION_NAME_PRESETS = listOf("Дім", "Робота", "Батьки", "Дача", "Офіс")

        private val IO_POOL = Executors.newFixedThreadPool(2)
    }

    // ====================================================================
    // HARDWARE THEME & VISUALIZER PREFERENCES
    // ====================================================================

    fun getThemeMode(): HardwareThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, HardwareThemeMode.TE01_FIELD.name)
        return try {
            HardwareThemeMode.valueOf(raw ?: HardwareThemeMode.TE01_FIELD.name)
        } catch (_: Exception) {
            HardwareThemeMode.TE01_FIELD
        }
    }

    fun setThemeMode(mode: HardwareThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun getVisualizerMode(): HeroVisualizerMode {
        val raw = prefs.getString(KEY_VISUALIZER_MODE, HeroVisualizerMode.LED_MATRIX.name)
        return try {
            HeroVisualizerMode.valueOf(raw ?: HeroVisualizerMode.LED_MATRIX.name)
        } catch (_: Exception) {
            HeroVisualizerMode.LED_MATRIX
        }
    }

    fun setVisualizerMode(mode: HeroVisualizerMode) {
        prefs.edit().putString(KEY_VISUALIZER_MODE, mode.name).apply()
    }

    // ====================================================================
    // SELECTED QUEUE, PINNED FAVORITES & CUSTOM LOCATION LABELS
    // ====================================================================

    fun getSelectedQueueNumber(): String {
        val q = prefs.getString(KEY_SELECTED_QUEUE, "4.2") ?: "4.2"
        return if (q in ALL_POLTAVA_QUEUES) q else "4.2"
    }

    fun getQueueCustomName(queueNumber: String): String {
        return loadCustomNamesMap()[queueNumber]?.trim().orEmpty()
    }

    fun getSelectedQueueLabel(): String {
        val q = getSelectedQueueNumber()
        val custom = getQueueCustomName(q)
        return if (custom.isNotBlank()) "$custom · $q" else "Черга $q"
    }

    fun setSelectedQueue(queueNumber: String) {
        prefs.edit()
            .putString(KEY_SELECTED_QUEUE, queueNumber)
            .apply()
    }

    fun setQueueCustomName(queueNumber: String, customName: String) {
        val map = loadCustomNamesMap().toMutableMap()
        val cleaned = customName.trim().take(18)
        if (cleaned.isEmpty()) {
            map.remove(queueNumber)
        } else {
            map[queueNumber] = cleaned
        }
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)

        val editor = prefs.edit().putString(KEY_QUEUE_CUSTOM_NAMES, obj.toString())
        // Auto-pin when user explicitly assigns a location label (e.g. "Дім", "Батьки")
        if (cleaned.isNotEmpty()) {
            val pins = loadPinnedSet().toMutableList()
            if (queueNumber !in pins && pins.size < 4) {
                pins.add(queueNumber)
                editor.putString(KEY_PINNED_QUEUES, JSONArray(pins).toString())
            }
        }
        editor.apply()
    }

    fun togglePinQueue(queueNumber: String): List<SavedQueue> {
        val pins = loadPinnedSet().toMutableList()
        if (queueNumber in pins) {
            if (pins.size > 1) {
                pins.remove(queueNumber)
            }
        } else {
            if (pins.size >= 4) {
                pins.removeAt(0)
            }
            pins.add(queueNumber)
        }
        prefs.edit().putString(KEY_PINNED_QUEUES, JSONArray(pins).toString()).apply()
        return getSavedQueues()
    }

    fun getSavedQueues(): List<SavedQueue> {
        val names = loadCustomNamesMap()
        val pins = loadPinnedSet()
        return ALL_POLTAVA_QUEUES.map { q ->
            val custom = names[q]?.trim().orEmpty()
            SavedQueue(
                id = q,
                label = if (custom.isNotBlank()) custom else "Черга $q",
                queueNumber = q,
                customName = custom,
                isPinned = q in pins
            )
        }
    }

    private fun loadPinnedSet(): LinkedHashSet<String> {
        val raw = prefs.getString(KEY_PINNED_QUEUES, null)
        val set = LinkedHashSet<String>()
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val q = arr.optString(i)
                    if (q in ALL_POLTAVA_QUEUES) set.add(q)
                }
            } catch (_: Exception) {
                // Ignore malformed JSON
            }
        }
        if (set.isEmpty()) {
            set.add(getSelectedQueueNumber())
        }
        return set
    }

    private fun loadCustomNamesMap(): Map<String, String> {
        val raw = prefs.getString(KEY_QUEUE_CUSTOM_NAMES, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "").trim()
                if (k in ALL_POLTAVA_QUEUES && v.isNotEmpty()) {
                    map[k] = v
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    // ====================================================================
    // NOTIFICATION SETTINGS
    // ====================================================================

    fun getNotificationSettings(): NotificationSettings {
        return NotificationSettings(
            enabled = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true),
            emergencyEnabled = prefs.getBoolean(KEY_NOTIFY_EMERGENCY, true),
            scheduleChangeEnabled = prefs.getBoolean(KEY_NOTIFY_SCHEDULE_CHANGE, true),
            tomorrowPublishedEnabled = prefs.getBoolean(KEY_NOTIFY_TOMORROW, true),
            reminderEnabled = prefs.getBoolean(KEY_NOTIFY_REMINDER, true),
            powerRestoredReminderEnabled = prefs.getBoolean(KEY_NOTIFY_POWER_RESTORED, true),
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
            .putBoolean(KEY_NOTIFY_POWER_RESTORED, settings.powerRestoredReminderEnabled)
            .putInt(KEY_REMINDER_LEAD_MIN, settings.reminderLeadMinutes)
            .putBoolean(KEY_QUIET_HOURS, settings.quietHoursEnabled)
            .putBoolean(KEY_ONGOING_INDICATOR, settings.ongoingIndicatorEnabled)
            .apply()
    }

    fun isInQuietHours(cal: Calendar = Calendar.getInstance()): Boolean {
        if (!prefs.getBoolean(KEY_QUIET_HOURS, false)) return false
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return hour >= 23 || hour < 7
    }

    fun hasAskedBatteryOptimization(): Boolean {
        return prefs.getBoolean(KEY_BATTERY_PROMPT_SHOWN, false)
    }

    fun markBatteryOptimizationAsked() {
        prefs.edit().putBoolean(KEY_BATTERY_PROMPT_SHOWN, true).apply()
    }

    fun isCacheFresh(maxAgeMs: Long = 90_000L): Boolean {
        val lastTs = prefs.getLong(KEY_LAST_CHECK_TIMESTAMP, 0L)
        if (lastTs == 0L) return false
        return (System.currentTimeMillis() - lastTs) in 0..maxAgeMs
    }

    // ====================================================================
    // LIVE NETWORK CHECK + ATOMIC MULTI-QUEUE SNAPSHOT + DIFF RECORDING
    // ====================================================================

    fun performCheck(queueNumber: String = getSelectedQueueNumber()): CheckResult {
        return try {
            val gpvFuture = IO_POOL.submit(Callable { api.fetchGpvHtml() })
            val emergencyFuture = IO_POOL.submit(Callable { api.fetchEmergencyJson() })

            val gpvHtml = gpvFuture.get()
            val emergencyJson = emergencyFuture.get()

            val bundle = parser.parseFullGpvDocument(gpvHtml)
            val schedule = bundle.todayQueues[queueNumber]
                ?: DailySchedule(
                    date = bundle.dateText,
                    slots = emptyList(),
                    summaryText = bundle.summaryText,
                    poeUpdatedAt = bundle.poeUpdatedAt,
                    dispatchSpans = bundle.todayDispatchSpans
                )
            val tomorrowSchedule = bundle.tomorrowQueues[queueNumber]
            val emergencies = parser.parseEmergencyJson(emergencyJson)

            val checkTime = currentTimeFormatted()
            val now = System.currentTimeMillis()

            // Detect and persist intra-day schedule diffs for ALL queues before overwriting cache
            detectAndSaveDiffs(bundle, checkTime)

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
            ensureOfflineMidnightRollover()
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
        ensureOfflineMidnightRollover()
        return CheckResult(
            schedule = getCachedSchedule(queueNumber),
            tomorrowSchedule = getCachedTomorrowSchedule(queueNumber),
            emergencies = getCachedEmergencies()
        )
    }

    // ====================================================================
    // PER-QUEUE CHANGE DETECTION, DIFFS & ACTIVE-ONLY EMERGENCY DEDUP
    // ====================================================================

    fun hasScheduleChanged(
        queueNumber: String,
        newDate: String,
        newHash: String
    ): Boolean {
        if (newHash.isBlank()) return false
        val lastHash = prefs.getString("last_schedule_hash_$queueNumber", "") ?: ""
        val lastDate = prefs.getString("last_schedule_date_$queueNumber", "") ?: ""
        if (lastHash.isEmpty()) return false
        // Normal midnight date rollover is NOT an intra-day schedule modification
        if (lastDate.isNotEmpty() && newDate.isNotEmpty() && lastDate != newDate) return false
        return lastHash != newHash
    }

    fun hasNewTomorrowSchedule(queueNumber: String, tomorrowHash: String): Boolean {
        if (tomorrowHash.isBlank()) return false
        val lastHash = prefs.getString("last_tomorrow_hash_$queueNumber", "") ?: ""
        return lastHash != tomorrowHash
    }

    fun saveTomorrowHash(queueNumber: String, tomorrowHash: String) {
        prefs.edit().putString("last_tomorrow_hash_$queueNumber", tomorrowHash).apply()
    }

    fun hasNewEmergency(
        emergencies: List<EmergencyEvent>,
        cal: Calendar = Calendar.getInstance()
    ): Boolean {
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val activeEmergencies = emergencies.filter { it.isCurrentlyActive(nowMin, cal) }
        if (activeEmergencies.isEmpty()) return false

        val newIds = activeEmergencies
            .map { "${it.typeId}_${it.date}_${it.beginHour}:${it.beginMinute}" }
            .toSortedSet()
            .joinToString(",")

        val lastIds = prefs.getString(KEY_LAST_EMERGENCY_IDS, "") ?: ""
        return newIds != lastIds
    }

    fun saveCurrentState(
        queueNumber: String,
        scheduleDate: String,
        scheduleHash: String,
        emergencies: List<EmergencyEvent>,
        cal: Calendar = Calendar.getInstance()
    ) {
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val emergencyIds = emergencies
            .filter { it.isCurrentlyActive(nowMin, cal) }
            .map { "${it.typeId}_${it.date}_${it.beginHour}:${it.beginMinute}" }
            .toSortedSet()
            .joinToString(",")

        val editor = prefs.edit()
            .putString(KEY_LAST_EMERGENCY_IDS, emergencyIds)
        if (scheduleHash.isNotEmpty()) {
            editor.putString("last_schedule_hash_$queueNumber", scheduleHash)
            editor.putString("last_schedule_date_$queueNumber", scheduleDate)
        }
        editor.apply()
    }

    private fun detectAndSaveDiffs(bundle: ParsedGpvBundle, detectedAt: String) {
        val prevCachedDate = prefs.getString(KEY_CACHED_SCHEDULE_DATE, "") ?: ""
        if (prevCachedDate.isBlank() || bundle.dateText.isBlank() || prevCachedDate != bundle.dateText) {
            // New day started: clear yesterday's diffs
            val editor = prefs.edit()
            for (q in ALL_POLTAVA_QUEUES) {
                editor.remove("schedule_diff_$q")
            }
            editor.apply()
            return
        }

        val editor = prefs.edit()
        var wroteAny = false
        for ((q, newSchedule) in bundle.todayQueues) {
            val oldSchedule = getCachedScheduleRaw(q) ?: continue
            if (oldSchedule.rawHash.isNotBlank() &&
                newSchedule.rawHash.isNotBlank() &&
                oldSchedule.rawHash != newSchedule.rawHash
            ) {
                val diff = computeScheduleDiff(
                    queueNumber = q,
                    date = bundle.dateText,
                    oldSlots = oldSchedule.slots,
                    newSlots = newSchedule.slots,
                    detectedAt = detectedAt
                )
                if (diff != null) {
                    val obj = JSONObject().apply {
                        put("date", diff.date)
                        put("delta", diff.deltaLightMinutes)
                        put("at", diff.detectedAt)
                        put("ranges", JSONArray(diff.changedRanges))
                    }
                    editor.putString("schedule_diff_$q", obj.toString())
                    wroteAny = true
                }
            }
        }
        if (wroteAny) editor.apply()
    }

    fun getLatestScheduleDiff(queueNumber: String = getSelectedQueueNumber()): ScheduleDiff? {
        val raw = prefs.getString("schedule_diff_$queueNumber", null) ?: return null
        val currentCachedDate = prefs.getString(KEY_CACHED_SCHEDULE_DATE, "") ?: ""
        return try {
            val obj = JSONObject(raw)
            val date = obj.optString("date", "")
            if (currentCachedDate.isNotEmpty() && date.isNotEmpty() && date != currentCachedDate) {
                return null
            }
            val arr = obj.optJSONArray("ranges") ?: return null
            val ranges = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val r = arr.optString(i)
                if (r.isNotBlank()) ranges.add(r)
            }
            if (ranges.isEmpty()) return null
            ScheduleDiff(
                queueNumber = queueNumber,
                date = date,
                deltaLightMinutes = obj.optInt("delta", 0),
                changedRanges = ranges,
                detectedAt = obj.optString("at", "")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun dismissScheduleDiff(queueNumber: String = getSelectedQueueNumber()) {
        prefs.edit().remove("schedule_diff_$queueNumber").apply()
    }

    // ====================================================================
    // OFFLINE MIDNIGHT ROLLOVER (Promotes Tomorrow -> Today at 00:00 offline)
    // ====================================================================

    private fun todayYmdString(cal: Calendar = Calendar.getInstance()): String {
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    private fun yesterdayYmdString(cal: Calendar = Calendar.getInstance()): String {
        val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        return todayYmdString(c)
    }

    private fun ensureOfflineMidnightRollover() {
        val cachedYmd = prefs.getString(KEY_CACHED_TODAY_YMD, null) ?: return
        val nowCal = Calendar.getInstance()
        val todayYmd = todayYmdString(nowCal)
        if (cachedYmd == todayYmd) return

        // Only roll over if cached Today was yesterday AND we have Tomorrow slots cached
        val hasTomorrow = ALL_POLTAVA_QUEUES.any { prefs.contains("cached_tomorrow_slots_$it") }
        if (!hasTomorrow || cachedYmd != yesterdayYmdString(nowCal)) return

        try {
            val tmrDate = prefs.getString(KEY_CACHED_TOMORROW_DATE, "") ?: ""
            val tmrSummary = prefs.getString(KEY_CACHED_TOMORROW_SUMMARY, "") ?: ""
            val tmrSpans = prefs.getString(KEY_CACHED_TOMORROW_SPANS, "[]") ?: "[]"

            val editor = prefs.edit()
            editor.putString(KEY_CACHED_TODAY_YMD, todayYmd)
            if (tmrDate.isNotBlank()) editor.putString(KEY_CACHED_SCHEDULE_DATE, tmrDate)
            editor.putString(KEY_CACHED_SCHEDULE_SUMMARY, tmrSummary)
            editor.putString(KEY_CACHED_DISPATCH_SPANS, tmrSpans)

            for (q in ALL_POLTAVA_QUEUES) {
                val tmrSlots = prefs.getString("cached_tomorrow_slots_$q", null)
                if (tmrSlots != null) {
                    editor.putString("cached_slots_$q", tmrSlots)
                }
                editor.remove("cached_tomorrow_slots_$q")
                editor.remove("schedule_diff_$q")
            }
            editor.remove(KEY_CACHED_TOMORROW_DATE)
            editor.remove(KEY_CACHED_TOMORROW_SUMMARY)
            editor.remove(KEY_CACHED_TOMORROW_SPANS)
            editor.apply()
        } catch (_: Exception) {
            // Ignore rollover failure
        }
    }

    // ====================================================================
    // TIME FORMATTING & SNAPSHOT SERIALIZATION
    // ====================================================================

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

    private fun serializeDispatchSpans(spans: List<DispatchSpan>): String {
        val arr = JSONArray()
        for (sp in spans) {
            val obj = JSONObject()
            obj.put("sh", sp.startHour)
            obj.put("sm", sp.startMinute)
            obj.put("eh", sp.endHour)
            obj.put("em", sp.endMinute)
            obj.put("v", sp.volumeLabel)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun deserializeDispatchSpans(raw: String?): List<DispatchSpan> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<DispatchSpan>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    DispatchSpan(
                        startHour = o.optInt("sh", 0),
                        startMinute = o.optInt("sm", 0),
                        endHour = o.optInt("eh", 0),
                        endMinute = o.optInt("em", 0),
                        volumeLabel = o.optString("v", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistFullSnapshot(
        bundle: ParsedGpvBundle,
        emergencies: List<EmergencyEvent>,
        checkTime: String,
        timestamp: Long
    ) {
        try {
            val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
            val editor = prefs.edit()
            editor.putString(KEY_LAST_CHECK_TIME, checkTime)
            editor.putLong(KEY_LAST_CHECK_TIMESTAMP, timestamp)
            editor.putString(KEY_CACHED_TODAY_YMD, todayYmdString(cal))
            editor.putString(KEY_CACHED_SCHEDULE_DATE, bundle.dateText)
            editor.putString(KEY_CACHED_SCHEDULE_SUMMARY, bundle.summaryText)
            editor.putString(KEY_CACHED_POE_UPDATED_AT, bundle.poeUpdatedAt)
            editor.putString(KEY_CACHED_DISPATCH_SPANS, serializeDispatchSpans(bundle.todayDispatchSpans))

            for ((queueNum, schedule) in bundle.todayQueues) {
                editor.putString("cached_slots_$queueNum", serializeSlotsCompact(schedule.slots))
            }

            if (bundle.tomorrowQueues.isNotEmpty()) {
                val firstTomorrowDate = bundle.tomorrowDateText.takeIf { it.isNotBlank() }
                    ?: bundle.tomorrowQueues.values.firstOrNull()?.date
                    ?: "Завтра"
                editor.putString(KEY_CACHED_TOMORROW_DATE, firstTomorrowDate)
                editor.putString(KEY_CACHED_TOMORROW_SUMMARY, bundle.tomorrowSummaryText)
                editor.putString(KEY_CACHED_TOMORROW_SPANS, serializeDispatchSpans(bundle.tomorrowDispatchSpans))
                for ((queueNum, tmrSchedule) in bundle.tomorrowQueues) {
                    editor.putString("cached_tomorrow_slots_$queueNum", serializeSlotsCompact(tmrSchedule.slots))
                }
            } else {
                editor.remove(KEY_CACHED_TOMORROW_DATE)
                editor.remove(KEY_CACHED_TOMORROW_SUMMARY)
                editor.remove(KEY_CACHED_TOMORROW_SPANS)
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

    private fun getCachedScheduleRaw(queueNumber: String): DailySchedule? {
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
            val poeUpdated = prefs.getString(KEY_CACHED_POE_UPDATED_AT, "") ?: ""
            val spans = deserializeDispatchSpans(prefs.getString(KEY_CACHED_DISPATCH_SPANS, null))
            DailySchedule(
                date = date,
                slots = slots,
                summaryText = summary,
                rawHash = computeSlotsHash(slots),
                poeUpdatedAt = poeUpdated,
                dispatchSpans = spans
            )
        } catch (_: Exception) {
            null
        }
    }

    fun getCachedSchedule(queueNumber: String = getSelectedQueueNumber()): DailySchedule? {
        ensureOfflineMidnightRollover()
        return getCachedScheduleRaw(queueNumber)
    }

    fun getCachedAllQueues(): Map<String, DailySchedule?> {
        ensureOfflineMidnightRollover()
        return ALL_POLTAVA_QUEUES.associateWith { q ->
            if (prefs.contains("cached_slots_$q")) getCachedScheduleRaw(q) else null
        }
    }

    fun getCachedAllTomorrowQueues(): Map<String, DailySchedule?> {
        ensureOfflineMidnightRollover()
        return ALL_POLTAVA_QUEUES.associateWith { q ->
            if (prefs.contains("cached_tomorrow_slots_$q")) getCachedTomorrowSchedule(q) else null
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
            val summary = prefs.getString(KEY_CACHED_TOMORROW_SUMMARY, "")
                ?.takeIf { it.isNotBlank() } ?: "Опубліковано графік на завтра"
            val poeUpdated = prefs.getString(KEY_CACHED_POE_UPDATED_AT, "") ?: ""
            val spans = deserializeDispatchSpans(prefs.getString(KEY_CACHED_TOMORROW_SPANS, null))
            DailySchedule(
                date = date,
                slots = slots,
                summaryText = summary,
                rawHash = computeSlotsHash(slots),
                poeUpdatedAt = poeUpdated,
                dispatchSpans = spans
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
