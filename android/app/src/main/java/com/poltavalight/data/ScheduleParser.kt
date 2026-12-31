package com.poltavalight.data

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import java.util.Calendar
import java.util.Locale

/**
 * Single-pass parsed bundle containing both Today's and Tomorrow's schedules across all 12 queues,
 * structured Ukrenergo queue dispatch spans, and the official POE server update timestamp.
 */
data class ParsedGpvBundle(
    val todayQueues: Map<String, DailySchedule>,
    val tomorrowQueues: Map<String, DailySchedule>,
    val dateText: String,
    val summaryText: String,
    val poeUpdatedAt: String = "",
    val todayDispatchSpans: List<DispatchSpan> = emptyList(),
    val tomorrowDateText: String = "",
    val tomorrowSummaryText: String = "",
    val tomorrowDispatchSpans: List<DispatchSpan> = emptyList()
)

/**
 * Parses the HTML schedule table and JSON emergency data from POE into structured models.
 * Optimized with pre-compiled Regex instances, clean header extraction (stripping inline CSS/tables),
 * and single-pass Jsoup DOM traversal.
 */
class ScheduleParser {

    companion object {
        const val TARGET_QUEUE = "4.2"
        private val QUEUE_REGEX = Regex("""(\d\.\d)""")
        private val TIME_REGEX = Regex("""(\d{1,2}):(\d{2})""")
        private val UPDATED_REGEX = Regex("""Оновлено:\s*([^\n<]+)""", RegexOption.IGNORE_CASE)
        private val DISPATCH_LINE_REGEX = Regex(
            """з\s*(\d{1,2}):(\d{2})\s*по\s*(\d{1,2}):(\d{2})[^\d\n]*?(\d+(?:[.,]\d+)?)\s*(черг[аиу]?|підчерг[аиу]?)""",
            RegexOption.IGNORE_CASE
        )
        private val DATE_REGEX = Regex(
            """(\d{1,2}\s+[а-яіїєґ]+\s+\d{4}(?:\s*року)?)""",
            RegexOption.IGNORE_CASE
        )
    }

    private data class ExtractedBlockMeta(
        val dateText: String,
        val cleanSummary: String,
        val poeUpdatedAt: String,
        val dispatchSpans: List<DispatchSpan>
    )

    /**
     * Parses both Today (table 0) and Tomorrow (table 1, if published) for all 12 queues
     * with a single Jsoup.parse(html) DOM allocation.
     */
    fun parseFullGpvDocument(html: String): ParsedGpvBundle {
        if (html.isBlank()) {
            return ParsedGpvBundle(emptyMap(), emptyMap(), "", "")
        }
        return try {
            val doc = Jsoup.parse(html)
            val globalUpdatedAt = UPDATED_REGEX.find(html)?.groupValues?.get(1)?.trim()
                ?.let { shortenPoeTimestamp(it) } ?: ""

            val infoBlocks = doc.select("div.gpvinfodetail")
            val gpvTables = doc.select("table.gpv-table")

            val todayMeta = extractCleanBlockMeta(infoBlocks.getOrNull(0), globalUpdatedAt)
            val todayTable = gpvTables.firstOrNull() ?: doc.select("table").firstOrNull()
            val todayMap = if (todayTable != null) {
                parseTableAllQueues(
                    table = todayTable,
                    dateText = todayMeta.dateText,
                    summaryText = todayMeta.cleanSummary,
                    poeUpdatedAt = todayMeta.poeUpdatedAt,
                    dispatchSpans = todayMeta.dispatchSpans
                )
            } else {
                emptyMap()
            }

            val tomorrowMeta = if (gpvTables.size >= 2) {
                extractCleanBlockMeta(infoBlocks.getOrNull(1), globalUpdatedAt)
            } else {
                null
            }

            val tomorrowMap = if (gpvTables.size >= 2) {
                val tDate = tomorrowMeta?.dateText?.takeIf { it.isNotBlank() } ?: "Завтра"
                val tSummary = tomorrowMeta?.cleanSummary?.takeIf { it.isNotBlank() } ?: "Опубліковано графік на завтра"
                val tUpdated = tomorrowMeta?.poeUpdatedAt?.takeIf { it.isNotBlank() } ?: globalUpdatedAt
                val tSpans = tomorrowMeta?.dispatchSpans ?: emptyList()
                parseTableAllQueues(
                    table = gpvTables[1],
                    dateText = tDate,
                    summaryText = tSummary,
                    poeUpdatedAt = tUpdated,
                    dispatchSpans = tSpans
                )
            } else {
                emptyMap()
            }

            ParsedGpvBundle(
                todayQueues = todayMap,
                tomorrowQueues = tomorrowMap,
                dateText = todayMeta.dateText,
                summaryText = todayMeta.cleanSummary,
                poeUpdatedAt = todayMeta.poeUpdatedAt,
                todayDispatchSpans = todayMeta.dispatchSpans,
                tomorrowDateText = tomorrowMeta?.dateText ?: "",
                tomorrowSummaryText = tomorrowMeta?.cleanSummary ?: "",
                tomorrowDispatchSpans = tomorrowMeta?.dispatchSpans ?: emptyList()
            )
        } catch (_: Exception) {
            ParsedGpvBundle(emptyMap(), emptyMap(), "", "")
        }
    }

    /**
     * Extracts ONLY the clean human-readable dispatch announcement before `<p class="gpv-title">`,
     * `<style>`, `<div class="gpv-box">`, or `<table>` — preventing 130 KB of CSS/table cells
     * from polluting summaryText and SharedPreferences!
     */
    private fun extractCleanBlockMeta(block: Element?, fallbackUpdatedAt: String): ExtractedBlockMeta {
        if (block == null) {
            return ExtractedBlockMeta("", "", fallbackUpdatedAt, emptyList())
        }

        val blockHtml = block.html()
        val updatedAt = UPDATED_REGEX.find(blockHtml)?.groupValues?.get(1)?.trim()
            ?.let { shortenPoeTimestamp(it) }
            ?.takeIf { it.isNotBlank() }
            ?: fallbackUpdatedAt

        val sb = StringBuilder()
        for (node in block.childNodes()) {
            when (node) {
                is TextNode -> sb.append(node.text())
                is Element -> {
                    val tag = node.tagName().lowercase(Locale.ROOT)
                    if (tag == "style" || tag == "script" || tag == "table") break
                    if (node.hasClass("gpv-title") || node.hasClass("gpv-box") || node.hasClass("gpv-chart")) break
                    if (tag == "br") {
                        sb.append('\n')
                    } else {
                        sb.append(node.text())
                    }
                }
            }
        }

        val cleanHeader = sb.toString()
            .lines()
            .map { it.replace(Regex("""\s+"""), " ").trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")

        val firstBold = block.select("b").firstOrNull()?.text()?.trim() ?: ""
        val dateText = DATE_REGEX.find(cleanHeader)?.groupValues?.get(1)?.trim()
            ?: firstBold

        val spans = mutableListOf<DispatchSpan>()
        for (m in DISPATCH_LINE_REGEX.findAll(cleanHeader)) {
            val sh = m.groupValues[1].toIntOrNull() ?: continue
            val sm = m.groupValues[2].toIntOrNull() ?: continue
            val eh = m.groupValues[3].toIntOrNull() ?: continue
            val em = m.groupValues[4].toIntOrNull() ?: continue
            val volNum = m.groupValues[5].replace(',', '.')
            val unitWord = formatQueueWord(volNum)
            spans.add(
                DispatchSpan(
                    startHour = sh,
                    startMinute = sm,
                    endHour = eh,
                    endMinute = em,
                    volumeLabel = "$volNum $unitWord"
                )
            )
        }

        return ExtractedBlockMeta(
            dateText = dateText,
            cleanSummary = cleanHeader,
            poeUpdatedAt = updatedAt,
            dispatchSpans = spans
        )
    }

    private fun formatQueueWord(numStr: String): String {
        if (numStr.contains('.')) return "черги"
        val n = numStr.toIntOrNull() ?: return "черг"
        return when {
            n == 1 -> "черга"
            n in 2..4 -> "черги"
            else -> "черг"
        }
    }

    private fun shortenPoeTimestamp(raw: String): String {
        val cleaned = raw.replace(Regex("""\s+"""), " ").trim()
        val timeOnly = TIME_REGEX.find(cleaned)?.value
        val datePart = DATE_REGEX.find(cleaned)?.groupValues?.get(1)
            ?.replace(" року", "", ignoreCase = true)
            ?.trim()
        return when {
            datePart != null && timeOnly != null -> "$datePart · $timeOnly"
            else -> cleaned
        }
    }

    private fun parseTableAllQueues(
        table: Element,
        dateText: String,
        summaryText: String,
        poeUpdatedAt: String,
        dispatchSpans: List<DispatchSpan>
    ): Map<String, DailySchedule> {
        val resultMap = LinkedHashMap<String, DailySchedule>(12)
        val rows = table.select("tr")

        for (row in rows) {
            val firstCell = row.select("td.gpv-q, th.gpv-q").firstOrNull() ?: continue
            val rawQueueText = firstCell.text().trim()
            val match = QUEUE_REGEX.find(rawQueueText) ?: continue
            val queueNum = match.groupValues[1]

            val cells = row.select("td.gpv-c")
            if (cells.isEmpty()) continue

            val slots = ArrayList<TimeSlot>(cells.size)
            for (cell in cells) {
                val title = cell.attr("title")
                val classAttr = cell.attr("class")

                val status = when {
                    classAttr.contains("gpv-s1") -> SlotStatus.ON
                    classAttr.contains("gpv-s2") -> SlotStatus.OFF
                    classAttr.contains("gpv-s3") -> SlotStatus.SWITCHING
                    else -> SlotStatus.UNKNOWN
                }

                val timeMatch = TIME_REGEX.find(title)
                val startHour = timeMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val startMinute = timeMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0

                slots.add(
                    TimeSlot(
                        startHour = startHour,
                        startMinute = startMinute,
                        status = status
                    )
                )
            }

            slots.sortWith(compareBy({ it.startHour }, { it.startMinute }))

            resultMap[queueNum] = DailySchedule(
                date = dateText,
                slots = slots,
                summaryText = summaryText,
                rawHash = computeSlotsHash(slots),
                poeUpdatedAt = poeUpdatedAt,
                dispatchSpans = dispatchSpans
            )
        }
        return resultMap
    }

    fun parseAllQueuesFromHtml(html: String): Map<String, DailySchedule> {
        return parseFullGpvDocument(html).todayQueues
    }

    fun parseGpvHtml(html: String, targetQueue: String = TARGET_QUEUE): DailySchedule {
        val bundle = parseFullGpvDocument(html)
        return bundle.todayQueues[targetQueue]
            ?: DailySchedule(
                date = bundle.dateText,
                slots = emptyList(),
                summaryText = bundle.summaryText,
                poeUpdatedAt = bundle.poeUpdatedAt,
                dispatchSpans = bundle.todayDispatchSpans
            )
    }

    fun parseTomorrowGpvHtml(html: String, targetQueue: String = TARGET_QUEUE): DailySchedule? {
        return parseFullGpvDocument(html).tomorrowQueues[targetQueue]
    }

    private fun optCleanString(obj: JSONObject, key: String): String {
        if (obj.isNull(key)) return ""
        val value = obj.optString(key, "").trim()
        return if (value.equals("null", ignoreCase = true) || value.equals("undefined", ignoreCase = true)) {
            ""
        } else {
            value
        }
    }

    fun parseEmergencyJson(json: String): List<EmergencyEvent> {
        val events = mutableListOf<EmergencyEvent>()
        try {
            val trimmed = json.trim()
            if (trimmed.isEmpty() || trimmed == "[]") return events
            val arr = if (trimmed.startsWith("{")) {
                JSONObject(trimmed).optJSONArray("value") ?: JSONArray()
            } else {
                JSONArray(trimmed)
            }

            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                events.add(
                    EmergencyEvent(
                        date = optCleanString(obj, "unloaddata"),
                        beginHour = obj.optInt("beginhour", 0),
                        beginMinute = obj.optInt("beginminute", 0),
                        endHour = obj.optInt("endhour", 0),
                        endMinute = obj.optInt("endminute", 0),
                        typeName = optCleanString(obj, "unloadingtypename"),
                        typeId = obj.optInt("unloadingtypeid", 0),
                        reasonName = optCleanString(obj, "unloadingreasonname"),
                        note = optCleanString(obj, "note"),
                        createdDate = optCleanString(obj, "createddate"),
                        volume = obj.optInt("volume", 0)
                    )
                )
            }
        } catch (_: Exception) {
            // Return empty list on malformed JSON
        }
        return events
    }

    fun hasActiveEmergency(
        events: List<EmergencyEvent>,
        currentTotalMinutes: Int = -1,
        cal: Calendar = Calendar.getInstance()
    ): Boolean {
        val totalMins = if (currentTotalMinutes >= 0) {
            currentTotalMinutes
        } else {
            cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        }
        return events.any { it.isCurrentlyActive(totalMins, cal) }
    }
}
