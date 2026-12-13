package com.poltavalight.data

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.security.MessageDigest
import java.util.Calendar

/**
 * Single-pass parsed bundle containing both Today's and Tomorrow's schedules across all 12 queues.
 */
data class ParsedGpvBundle(
    val todayQueues: Map<String, DailySchedule>,
    val tomorrowQueues: Map<String, DailySchedule>,
    val dateText: String,
    val summaryText: String
)

/**
 * Parses the HTML schedule table and JSON emergency data from POE into structured models.
 * Optimized with pre-compiled Regex instances and single-pass Jsoup DOM traversal.
 */
class ScheduleParser {

    companion object {
        const val TARGET_QUEUE = "4.2"
        private val QUEUE_REGEX = Regex("""(\d\.\d)""")
        private val TIME_REGEX = Regex("""(\d{1,2}):(\d{2})""")
    }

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
            val infoBlocks = doc.select("div.gpvinfodetail")
            val summaryText = infoBlocks.firstOrNull()?.text() ?: ""
            val dateText = infoBlocks.firstOrNull()?.select("b")?.firstOrNull()?.text() ?: ""

            val gpvTables = doc.select("table.gpv-table")
            val todayTable = gpvTables.firstOrNull() ?: doc.select("table").firstOrNull()
            val todayMap = if (todayTable != null) {
                parseTableAllQueues(todayTable, dateText, summaryText)
            } else {
                emptyMap()
            }

            val tomorrowMap = if (gpvTables.size >= 2) {
                val tomorrowDate = infoBlocks.getOrNull(1)?.select("b")?.firstOrNull()?.text()
                    ?.takeIf { it.isNotBlank() } ?: "Завтра"
                parseTableAllQueues(gpvTables[1], tomorrowDate, "Опубліковано графік на завтра")
            } else {
                emptyMap()
            }

            ParsedGpvBundle(
                todayQueues = todayMap,
                tomorrowQueues = tomorrowMap,
                dateText = dateText,
                summaryText = summaryText
            )
        } catch (_: Exception) {
            ParsedGpvBundle(emptyMap(), emptyMap(), "", "")
        }
    }

    private fun parseTableAllQueues(
        table: Element,
        dateText: String,
        summaryText: String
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
            val hashInput = buildString(slots.size * 10) {
                for (s in slots) {
                    append(s.startHour).append(':').append(s.startMinute).append('=').append(s.status.ordinal).append(',')
                }
            }

            resultMap[queueNum] = DailySchedule(
                date = dateText,
                slots = slots,
                summaryText = summaryText,
                rawHash = md5(hashInput)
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
            ?: DailySchedule(date = bundle.dateText, slots = emptyList(), summaryText = bundle.summaryText)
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

    private fun md5(input: String): String {
        val digest = MessageDigest.getInstance("MD5")
        val bytes = digest.digest(input.toByteArray())
        val hexChars = "0123456789abcdef"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(hexChars[v ushr 4]).append(hexChars[v and 0x0F])
        }
        return sb.toString()
    }
}
