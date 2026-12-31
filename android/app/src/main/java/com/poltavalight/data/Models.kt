package com.poltavalight.data

import androidx.compose.runtime.Immutable
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale

/**
 * Tactile Hardware visual mode (from DESIGN.md).
 */
enum class HardwareThemeMode {
    TE01_FIELD, // Teenage Engineering x Braun matte graphite
    NTH24_OLED  // Nothing OS x True #000000 AMOLED battery-saver
}

/**
 * Hero display mode inside the main instrument deck.
 */
enum class HeroVisualizerMode {
    LED_MATRIX,   // 48-segment dual-row linear LED matrix
    RADIAL_CHRONO // 48-capsule 24h tactical chronograph radar
}

/**
 * Status of a single 30-minute time slot for a queue.
 */
enum class SlotStatus {
    ON,        // Power is on
    OFF,       // Power is off
    SWITCHING, // Switching period, power may be off
    UNKNOWN
}

/**
 * A single 30-minute time slot in the daily schedule.
 */
@Immutable
data class TimeSlot(
    val startHour: Int,
    val startMinute: Int, // 0 or 30
    val status: SlotStatus,
    val title: String = ""
)

/**
 * Official Ukrenergo / Poltavaoblenergo GPV volume span (e.g. 12:30–20:00 -> "1 черга").
 */
@Immutable
data class DispatchSpan(
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val volumeLabel: String // e.g. "1 черга", "3.5 черги"
) {
    fun startMin(): Int = startHour * 60 + startMinute
    fun endMin(): Int = if (endHour == 23 && endMinute == 59) 1440 else (endHour * 60 + endMinute)
    fun isActiveAt(nowMin: Int): Boolean = nowMin in startMin() until endMin()
}

/**
 * Detected diff when Poltavaoblenergo updates an active daily schedule.
 */
@Immutable
data class ScheduleDiff(
    val queueNumber: String,
    val date: String,
    val deltaLightMinutes: Int,
    val changedRanges: List<String>,
    val detectedAt: String
)

/**
 * Continuous phase computed across Today + Tomorrow (handles 00:00 wrap-around).
 */
@Immutable
data class CrossMidnightPhase(
    val status: SlotStatus,
    val phaseStartMin: Int,       // Start within today [0..1439] (or negative if started yesterday, clamped to 0)
    val trueEndAbsMin: Int,       // Can exceed 1440 when continuing into tomorrow (e.g. 1620 = 03:00 tomorrow)
    val nextStatus: SlotStatus?,  // Status after trueEndAbsMin (null if end of known horizon)
    val wrapsIntoTomorrow: Boolean
) {
    val totalDurationMinutes: Int
        get() = (trueEndAbsMin - phaseStartMin).coerceAtLeast(30)

    fun elapsedMinutes(nowMin: Int): Int =
        (nowMin - phaseStartMin).coerceIn(0, totalDurationMinutes)

    fun remainingMinutes(nowMin: Int): Int =
        (trueEndAbsMin - nowMin).coerceAtLeast(0)

    fun progressFraction(nowMin: Int): Float =
        (elapsedMinutes(nowMin).toFloat() / totalDurationMinutes.toFloat()).coerceIn(0f, 1f)

    fun endClockFormatted(): String {
        val norm = if (trueEndAbsMin == 1440) 1440 else (trueEndAbsMin % 1440)
        return String.format(Locale.US, "%02d:%02d", norm / 60, norm % 60)
    }
}

/**
 * Contiguous light window for Smart Appliance Planner (supports cross-midnight and multi-queue overlap).
 */
@Immutable
data class PlannedLightWindow(
    val startAbsMin: Int,
    val endAbsMin: Int,
    val durationMinutes: Int,
    val crossesMidnight: Boolean
)

/**
 * Full daily schedule for a queue.
 */
@Immutable
data class DailySchedule(
    val date: String, // e.g. "19 грудня 2026 року"
    val slots: List<TimeSlot>,
    val summaryText: String = "",
    val rawHash: String = computeSlotsHash(slots),
    val poeUpdatedAt: String = "",
    val dispatchSpans: List<DispatchSpan> = emptyList()
) {
    /**
     * Total hours with light (ON), without light (OFF), and switching.
     */
    fun calculateStats(): ScheduleStats {
        var onSlots = 0
        var offSlots = 0
        var switchingSlots = 0

        for (slot in slots) {
            when (slot.status) {
                SlotStatus.ON -> onSlots++
                SlotStatus.OFF -> offSlots++
                SlotStatus.SWITCHING -> switchingSlots++
                SlotStatus.UNKNOWN -> {}
            }
        }

        return ScheduleStats(
            hoursOn = onSlots * 0.5,
            hoursOff = offSlots * 0.5,
            hoursSwitching = switchingSlots * 0.5
        )
    }

    /**
     * Smart Planner: finds the longest contiguous window with light (ON) within this single day.
     */
    fun findLongestLightWindow(): LightWindow? {
        if (slots.isEmpty()) return null

        var bestStart = -1
        var bestCount = 0
        var currentStart = -1
        var currentCount = 0

        for (i in slots.indices) {
            if (slots[i].status == SlotStatus.ON) {
                if (currentCount == 0) currentStart = i
                currentCount++
                if (currentCount > bestCount) {
                    bestCount = currentCount
                    bestStart = currentStart
                }
            } else {
                currentCount = 0
                currentStart = -1
            }
        }

        if (bestCount == 0 || bestStart == -1) return null

        val startSlot = slots[bestStart]
        val lastSlot = slots[bestStart + bestCount - 1]
        var endH = lastSlot.startHour
        var endM = lastSlot.startMinute + 30
        if (endM >= 60) {
            endH += 1
            endM = 0
        }

        return LightWindow(
            startHour = startSlot.startHour,
            startMinute = startSlot.startMinute,
            endHour = endH,
            endMinute = endM,
            durationMinutes = bestCount * 30
        )
    }

    /**
     * Creates a formatted summary text suitable for sharing in Telegram / messengers.
     * (Per design guidelines, emojis are permitted in messenger share export only.)
     */
    fun toShareText(queueTitle: String, dayPrefix: String = ""): String {
        val stats = calculateStats()
        val sb = StringBuilder()
        val headerTag = if (dayPrefix.isNotBlank()) " ($dayPrefix)" else ""
        sb.append("⚡ Полтава Світло — $queueTitle$headerTag\n")
        if (date.isNotBlank()) sb.append("📅 $date\n")
        if (poeUpdatedAt.isNotBlank()) sb.append("🕒 Дані ПОЕ: $poeUpdatedAt\n")
        sb.append("───────────────────\n")

        val blocks = groupSlotsIntoBlocks(slots)
        for (b in blocks) {
            val emoji = when (b.status) {
                SlotStatus.ON -> "✅"
                SlotStatus.OFF -> "⛔"
                SlotStatus.SWITCHING -> "⚠️"
                SlotStatus.UNKNOWN -> "❓"
            }
            val statusLabel = when (b.status) {
                SlotStatus.ON -> "Світло є"
                SlotStatus.OFF -> "Світла немає"
                SlotStatus.SWITCHING -> "Перемикання"
                SlotStatus.UNKNOWN -> "Невідомо"
            }
            sb.append(
                String.format(
                    Locale.US,
                    "%s %02d:%02d – %02d:%02d: %s (%s)\n",
                    emoji,
                    b.startHour, b.startMinute,
                    b.endHour, b.endMinute,
                    statusLabel,
                    formatDuration(b.durationMinutes)
                )
            )
        }

        sb.append("───────────────────\n")
        sb.append(String.format(Locale.US, "🟢 Зі світлом: %.1f год\n", stats.hoursOn))
        sb.append(String.format(Locale.US, "🔴 Без світла: %.1f год\n", stats.hoursOff))
        if (stats.hoursSwitching > 0.0) {
            sb.append(String.format(Locale.US, "🟡 Перемикання: %.1f год\n", stats.hoursSwitching))
        }

        val window = findLongestLightWindow()
        if (window != null) {
            sb.append(
                String.format(
                    Locale.US,
                    "💡 Найдовше вікно: %02d:%02d – %02d:%02d (%s)\n",
                    window.startHour, window.startMinute,
                    window.endHour, window.endMinute,
                    formatDuration(window.durationMinutes)
                )
            )
        }

        return sb.toString().trim()
    }
}

@Immutable
data class ScheduleStats(
    val hoursOn: Double,
    val hoursOff: Double,
    val hoursSwitching: Double
)

@Immutable
data class LightWindow(
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val durationMinutes: Int
)

/**
 * Saved / Pinned queue entry (e.g. "Дім" -> "4.2", "Батьки" -> "2.2").
 */
@Immutable
data class SavedQueue(
    val id: String,
    val label: String,           // Custom name ("Дім", "Робота") or "Черга 4.2"
    val queueNumber: String,     // e.g. "4.2"
    val customName: String = "", // Non-empty when user named this location
    val isPinned: Boolean = false
) {
    val displayTitle: String
        get() = if (customName.isNotBlank()) "$customName · $queueNumber" else "Черга $queueNumber"

    val shortPillTitle: String
        get() = if (customName.isNotBlank()) "$customName $queueNumber" else queueNumber
}

@Immutable
data class ScheduleBlock(
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val status: SlotStatus,
    val durationMinutes: Int
)

/**
 * Emergency outage event (GAV / SGAV / GOP).
 */
@Immutable
data class EmergencyEvent(
    val date: String,
    val beginHour: Int,
    val beginMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val typeName: String, // "ГАВ", "СГАВ", "ГОП"
    val typeId: Int,
    val reasonName: String,
    val note: String,
    val createdDate: String,
    val volume: Int
) {
    /**
     * Determines whether this emergency event is genuinely currently active.
     */
    fun isCurrentlyActive(currentTotalMinutes: Int, cal: Calendar): Boolean {
        if (typeId != 1 && typeId != 2) return false

        val combined = "$note $reasonName $typeName".lowercase(Locale.ROOT)
        if (combined.contains("скасован") ||
            combined.contains("відбій") ||
            combined.contains("відмін") ||
            combined.contains("припинен")
        ) {
            return false
        }

        if (date.isNotBlank() && !date.equals("null", ignoreCase = true)) {
            val d = cal.get(Calendar.DAY_OF_MONTH)
            val m = cal.get(Calendar.MONTH) + 1
            val y = cal.get(Calendar.YEAR)
            val todayFormat1 = String.format(Locale.US, "%02d-%02d-%04d", d, m, y)
            val todayFormat2 = String.format(Locale.US, "%02d.%02d.%04d", d, m, y)
            if (!date.contains(todayFormat1) && !date.contains(todayFormat2)) {
                return false
            }
        }

        if ((endHour > 0 || endMinute > 0) && !(endHour == 23 && endMinute == 59)) {
            val endMins = endHour * 60 + endMinute
            if (currentTotalMinutes >= endMins) {
                return false
            }
        }

        val startMins = beginHour * 60 + beginMinute
        if (currentTotalMinutes < startMins) {
            return false
        }

        return true
    }
}

/**
 * Combined result of checking the POE website.
 */
@Immutable
data class CheckResult(
    val schedule: DailySchedule?,
    val emergencies: List<EmergencyEvent>,
    val error: String? = null,
    val tomorrowSchedule: DailySchedule? = null
)

/**
 * Flexible notification & lock-screen live indicator preferences.
 */
@Immutable
data class NotificationSettings(
    val enabled: Boolean = true,
    val emergencyEnabled: Boolean = true,
    val scheduleChangeEnabled: Boolean = true,
    val tomorrowPublishedEnabled: Boolean = true,
    val reminderEnabled: Boolean = true,
    val powerRestoredReminderEnabled: Boolean = true,
    val reminderLeadMinutes: Int = 15, // 10, 15, or 30
    val quietHoursEnabled: Boolean = false, // 23:00 - 07:00
    val ongoingIndicatorEnabled: Boolean = false
)

/**
 * Deterministic MD5 over sorted 30-min slots so cached & network schedules share identical hashes.
 */
fun computeSlotsHash(slots: List<TimeSlot>): String {
    if (slots.isEmpty()) return ""
    val sorted = slots.sortedWith(compareBy({ it.startHour }, { it.startMinute }))
    val hashInput = buildString(sorted.size * 10) {
        for (s in sorted) {
            append(s.startHour).append(':').append(s.startMinute).append('=').append(s.status.ordinal).append(',')
        }
    }
    return try {
        val digest = MessageDigest.getInstance("MD5")
        val bytes = digest.digest(hashInput.toByteArray())
        val hexChars = "0123456789abcdef"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(hexChars[v ushr 4]).append(hexChars[v and 0x0F])
        }
        sb.toString()
    } catch (_: Exception) {
        hashInput.hashCode().toString()
    }
}

/**
 * Computes human-readable diff between previous and updated today schedule slots.
 */
fun computeScheduleDiff(
    queueNumber: String,
    date: String,
    oldSlots: List<TimeSlot>,
    newSlots: List<TimeSlot>,
    detectedAt: String
): ScheduleDiff? {
    if (oldSlots.size < 48 || newSlots.size < 48) return null
    val oldArr = Array(48) { SlotStatus.UNKNOWN }
    val newArr = Array(48) { SlotStatus.UNKNOWN }
    for (s in oldSlots) oldArr[((s.startHour * 60 + s.startMinute) / 30).coerceIn(0, 47)] = s.status
    for (s in newSlots) newArr[((s.startHour * 60 + s.startMinute) / 30).coerceIn(0, 47)] = s.status

    var oldOn = 0
    var newOn = 0
    val ranges = mutableListOf<String>()
    var i = 0
    while (i < 48) {
        if (oldArr[i] == SlotStatus.ON) oldOn++
        if (newArr[i] == SlotStatus.ON) newOn++
        i++
    }

    var idx = 0
    while (idx < 48) {
        if (oldArr[idx] != newArr[idx]) {
            val fromSt = oldArr[idx]
            val toSt = newArr[idx]
            val startIdx = idx
            while (idx + 1 < 48 && oldArr[idx + 1] == fromSt && newArr[idx + 1] == toSt) {
                idx++
            }
            val startM = startIdx * 30
            val endM = (idx + 1) * 30
            val sStr = String.format(Locale.US, "%02d:%02d", startM / 60, startM % 60)
            val eStr = String.format(Locale.US, "%02d:%02d", endM / 60, endM % 60)
            ranges.add("$sStr–$eStr: ${shortStatusWord(fromSt)} -> ${shortStatusWord(toSt)}")
        }
        idx++
    }

    if (ranges.isEmpty()) return null
    return ScheduleDiff(
        queueNumber = queueNumber,
        date = date,
        deltaLightMinutes = (newOn - oldOn) * 30,
        changedRanges = ranges,
        detectedAt = detectedAt
    )
}

private fun shortStatusWord(status: SlotStatus): String = when (status) {
    SlotStatus.ON -> "Світло"
    SlotStatus.OFF -> "Вимкн."
    SlotStatus.SWITCHING -> "Перемик."
    SlotStatus.UNKNOWN -> "—"
}

/**
 * Analyzes the true continuous current phase across Today [0..1440] and Tomorrow [1440..2880].
 * When Today ends with ON (e.g. 21:00–24:00) and Tomorrow starts with ON (00:00–03:00),
 * seamlessly merges them so timers, widgets, lock-screen indicator, and alarms know the REAL transition at 03:00!
 */
fun analyzeCrossMidnightPhase(
    today: DailySchedule?,
    tomorrow: DailySchedule?,
    nowMin: Int
): CrossMidnightPhase? {
    if (today == null || today.slots.isEmpty()) return null
    val hasTomorrow = tomorrow != null && tomorrow.slots.size >= 48
    val totalSlots = if (hasTomorrow) 96 else 48
    val timeline = Array(totalSlots) { SlotStatus.UNKNOWN }

    for (s in today.slots) {
        val idx = ((s.startHour * 60 + s.startMinute) / 30).coerceIn(0, 47)
        timeline[idx] = s.status
    }
    if (hasTomorrow && tomorrow != null) {
        for (s in tomorrow.slots) {
            val idx = 48 + ((s.startHour * 60 + s.startMinute) / 30).coerceIn(0, 47)
            timeline[idx] = s.status
        }
    }

    val curIdx = (nowMin / 30).coerceIn(0, 47)
    val curStatus = timeline[curIdx]
    if (curStatus == SlotStatus.UNKNOWN) return null

    var startIdx = curIdx
    while (startIdx > 0 && timeline[startIdx - 1] == curStatus) {
        startIdx--
    }

    var endIdx = curIdx + 1
    while (endIdx < totalSlots && timeline[endIdx] == curStatus) {
        endIdx++
    }

    val nextStatus = if (endIdx < totalSlots) timeline[endIdx].takeIf { it != SlotStatus.UNKNOWN } else null
    val trueEndAbsMin = endIdx * 30
    return CrossMidnightPhase(
        status = curStatus,
        phaseStartMin = startIdx * 30,
        trueEndAbsMin = trueEndAbsMin,
        nextStatus = nextStatus,
        wrapsIntoTomorrow = trueEndAbsMin > 1440
    )
}

/**
 * Finds contiguous light windows (ON) of at least [minDurationMinutes], seamlessly spanning midnight
 * when Tomorrow's schedule is available. If [secondaryToday] is provided, finds OVERLAP windows
 * where BOTH queues have power simultaneously!
 */
fun findContinuousLightWindows(
    primaryToday: DailySchedule?,
    primaryTomorrow: DailySchedule?,
    refMin: Int,
    minDurationMinutes: Int,
    secondaryToday: DailySchedule? = null,
    secondaryTomorrow: DailySchedule? = null
): List<PlannedLightWindow> {
    if (primaryToday == null || primaryToday.slots.isEmpty()) return emptyList()
    val includeTomorrow = refMin >= 0 &&
        primaryTomorrow != null && primaryTomorrow.slots.size >= 48 &&
        (secondaryToday == null || (secondaryTomorrow != null && secondaryTomorrow.slots.size >= 48))

    val totalSlots = if (includeTomorrow) 96 else 48
    val isLit = BooleanArray(totalSlots)

    val pArr = Array(totalSlots) { SlotStatus.UNKNOWN }
    for (s in primaryToday.slots) {
        pArr[((s.startHour * 60 + s.startMinute) / 30).coerceIn(0, 47)] = s.status
    }
    if (includeTomorrow && primaryTomorrow != null) {
        for (s in primaryTomorrow.slots) {
            pArr[48 + ((s.startHour * 60 + s.startMinute) / 30).coerceIn(0, 47)] = s.status
        }
    }

    if (secondaryToday != null && secondaryToday.slots.isNotEmpty()) {
        val sArr = Array(totalSlots) { SlotStatus.UNKNOWN }
        for (s in secondaryToday.slots) {
            sArr[((s.startHour * 60 + s.startMinute) / 30).coerceIn(0, 47)] = s.status
        }
        if (includeTomorrow && secondaryTomorrow != null) {
            for (s in secondaryTomorrow.slots) {
                sArr[48 + ((s.startHour * 60 + s.startMinute) / 30).coerceIn(0, 47)] = s.status
            }
        }
        for (i in 0 until totalSlots) {
            isLit[i] = pArr[i] == SlotStatus.ON && sArr[i] == SlotStatus.ON
        }
    } else {
        for (i in 0 until totalSlots) {
            isLit[i] = pArr[i] == SlotStatus.ON
        }
    }

    val results = mutableListOf<PlannedLightWindow>()
    var i = 0
    while (i < totalSlots) {
        if (isLit[i]) {
            val startSlot = i
            while (i + 1 < totalSlots && isLit[i + 1]) {
                i++
            }
            val rawStartMin = startSlot * 30
            val rawEndMin = (i + 1) * 30
            // Skip windows that only exist strictly tomorrow (starting >= 1440) when viewing Today,
            // EXCEPT windows starting today that wrap across midnight!
            if (rawStartMin < 1440) {
                val effStart = if (refMin >= 0) maxOf(rawStartMin, refMin) else rawStartMin
                val dur = rawEndMin - effStart
                if (dur >= minDurationMinutes) {
                    results.add(
                        PlannedLightWindow(
                            startAbsMin = effStart,
                            endAbsMin = rawEndMin,
                            durationMinutes = dur,
                            crossesMidnight = rawEndMin > 1440
                        )
                    )
                }
            }
        }
        i++
    }
    return results
}

fun formatAbsClock(absMin: Int): String {
    val norm = when {
        absMin == 1440 -> 1440
        absMin > 1440 -> absMin % 1440
        else -> absMin
    }
    return String.format(Locale.US, "%02d:%02d", norm / 60, norm % 60)
}

fun groupSlotsIntoBlocks(slots: List<TimeSlot>): List<ScheduleBlock> {
    if (slots.isEmpty()) return emptyList()

    val sorted = slots.sortedWith(compareBy({ it.startHour }, { it.startMinute }))
    val blocks = mutableListOf<ScheduleBlock>()

    var currentStatus = sorted[0].status
    var blockStartH = sorted[0].startHour
    var blockStartM = sorted[0].startMinute
    var count = 1

    for (i in 1 until sorted.size) {
        val slot = sorted[i]
        if (slot.status == currentStatus) {
            count++
        } else {
            val endSlot = sorted[i - 1]
            var endH = endSlot.startHour
            var endM = endSlot.startMinute + 30
            if (endM >= 60) {
                endH += 1
                endM = 0
            }
            blocks.add(
                ScheduleBlock(
                    startHour = blockStartH,
                    startMinute = blockStartM,
                    endHour = endH,
                    endMinute = endM,
                    status = currentStatus,
                    durationMinutes = count * 30
                )
            )

            currentStatus = slot.status
            blockStartH = slot.startHour
            blockStartM = slot.startMinute
            count = 1
        }
    }

    val last = sorted.last()
    var endH = last.startHour
    var endM = last.startMinute + 30
    if (endM >= 60) {
        endH += 1
        endM = 0
    }
    blocks.add(
        ScheduleBlock(
            startHour = blockStartH,
            startMinute = blockStartM,
            endHour = endH,
            endMinute = endM,
            status = currentStatus,
            durationMinutes = count * 30
        )
    )

    return blocks
}

fun formatDuration(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "$h год $m хв"
        h > 0 -> "$h год"
        else -> "$m хв"
    }
}
