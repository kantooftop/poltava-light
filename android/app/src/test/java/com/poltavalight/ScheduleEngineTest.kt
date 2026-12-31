package com.poltavalight

import com.poltavalight.data.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class ScheduleEngineTest {

    private fun buildSlots(offRanges: List<IntRange>, switchingSlots: Set<Int> = emptySet()): List<TimeSlot> {
        return (0 until 48).map { idx ->
            val st = when {
                idx in switchingSlots -> SlotStatus.SWITCHING
                offRanges.any { idx in it } -> SlotStatus.OFF
                else -> SlotStatus.ON
            }
            TimeSlot(startHour = idx / 2, startMinute = (idx % 2) * 30, status = st)
        }
    }

    @Test
    fun parserStripsInlineCssAndExtractsOfficialTimestampAndDispatchSpans() {
        val cells = (0 until 48).joinToString("") { i ->
            val h1 = "%02d".format(i / 2)
            val m1 = "%02d".format((i % 2) * 30)
            val cls = if (i in 14..17) "gpv-s2" else "gpv-s1"
            """<td class="gpv-c $cls" title="4.2: $h1:$m1–00:00 — статус"></td>"""
        }
        val sampleHtml = """
            <div class="gpvinfodetail">
                У зв'язку зі складною ситуацією в Полтавській області <b>19 грудня 2026 року</b><br>
                <b>з 07:00 по 11:00</b> застосовується ГПВ в обсязі <b>1</b> черга.<br>
                <b>з 11:00 по 12:00</b> застосовується ГПВ в обсязі <b>3.5</b> черги.<br>
                <p class="gpv-title">Порядок відключення черг</p>
                <style>.gpv-box{font-size:13px}</style>
                <div class="gpv-box"><table class="gpv-table"><tbody><tr><td class="gpv-q">4.2</td>$cells</tr></tbody></table></div>
                <div style="text-align: end;font-size: 10px;">Оновлено: 19 грудня 2026 12:25</div>
            </div>
        """.trimIndent()

        val parser = ScheduleParser()
        val bundle = parser.parseFullGpvDocument(sampleHtml)

        assertFalse("CSS must not leak into summaryText", bundle.summaryText.contains(".gpv-box"))
        assertEquals("19 грудня 2026 року", bundle.dateText)
        assertEquals("19 грудня 2026 · 12:25", bundle.poeUpdatedAt)
        assertEquals(2, bundle.todayDispatchSpans.size)
        assertEquals("1 черга", bundle.todayDispatchSpans[0].volumeLabel)
        assertEquals("3.5 черги", bundle.todayDispatchSpans[1].volumeLabel)

        val q42 = bundle.todayQueues["4.2"]
        assertNotNull(q42)
        assertEquals(48, q42!!.slots.size)
        assertTrue(q42.rawHash.isNotBlank())
        assertEquals(2.0, q42.calculateStats().hoursOff, 0.001)
    }

    @Test
    fun crossMidnightPhaseMergesTodayIntoTomorrowContinuously() {
        // Today: ON from 21:00 (idx 42) to 24:00 (idx 47)
        val today = DailySchedule("19 грудня", buildSlots(offRanges = listOf(10..15)))
        // Tomorrow: ON from 00:00 (idx 0) to 03:00 (idx 5), then OFF at 03:00 (idx 6..11)
        val tomorrow = DailySchedule("20 грудня", buildSlots(offRanges = listOf(6..11)))

        // At 22:30 (1350 min), true end of ON phase should be 03:00 tomorrow (1440 + 180 = 1620)
        val phase = analyzeCrossMidnightPhase(today, tomorrow, nowMin = 22 * 60 + 30)
        assertNotNull(phase)
        assertEquals(SlotStatus.ON, phase!!.status)
        assertTrue(phase.wrapsIntoTomorrow)
        assertEquals(1620, phase.trueEndAbsMin)
        assertEquals("03:00", phase.endClockFormatted())
        assertEquals(SlotStatus.OFF, phase.nextStatus)
        assertEquals(270, phase.remainingMinutes(22 * 60 + 30))
    }

    @Test
    fun overlapPlannerFindsCommonLightAcrossQueuesAndMidnight() {
        val homeToday = DailySchedule("19 грудня", buildSlots(offRanges = listOf(0..39)))     // ON 20:00..24:00
        val homeTomorrow = DailySchedule("20 грудня", buildSlots(offRanges = listOf(6..47)))  // ON 00:00..03:00
        val workToday = DailySchedule("19 грудня", buildSlots(offRanges = listOf(0..41)))     // ON 21:00..24:00
        val workTomorrow = DailySchedule("20 грудня", buildSlots(offRanges = listOf(4..47)))  // ON 00:00..02:00

        val overlap = findContinuousLightWindows(
            primaryToday = homeToday,
            primaryTomorrow = homeTomorrow,
            refMin = 20 * 60,
            minDurationMinutes = 180, // 3 hours
            secondaryToday = workToday,
            secondaryTomorrow = workTomorrow
        )
        assertEquals(1, overlap.size)
        // Common ON is 21:00 today (1260) -> 02:00 tomorrow (1560) = 300 mins (5 hours)
        assertEquals(1260, overlap[0].startAbsMin)
        assertEquals(1560, overlap[0].endAbsMin)
        assertEquals(300, overlap[0].durationMinutes)
        assertTrue(overlap[0].crossesMidnight)
    }

    @Test
    fun scheduleDiffComputesExactGainAndChangedIntervals() {
        val oldSlots = buildSlots(offRanges = listOf(20..25)) // 10:00-13:00 OFF (3h off)
        val newSlots = buildSlots(offRanges = listOf(20..22)) // 10:00-11:30 OFF (1.5h off -> +1.5h light)

        val diff = computeScheduleDiff("4.2", "19 грудня", oldSlots, newSlots, "13:15")
        assertNotNull(diff)
        assertEquals(90, diff!!.deltaLightMinutes)
        assertEquals(1, diff.changedRanges.size)
        assertTrue(diff.changedRanges[0].startsWith("11:30–13:00"))
    }

    @Test
    fun emergencyActiveFilterRejectsCancelledOrGopEvents() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 19, 14, 0, 0)
        }
        val cancelledGav = EmergencyEvent(
            date = "19-12-2026", beginHour = 10, beginMinute = 0, endHour = 23, endMinute = 59,
            typeName = "ГАВ", typeId = 1, reasonName = "НЕК", note = "Скасовано о 13:20",
            createdDate = "", volume = 2
        )
        val gopOnly = cancelledGav.copy(typeId = 5, typeName = "ГОП", note = "Діє")
        val realGav = cancelledGav.copy(note = "Введено в дію")

        assertFalse(cancelledGav.isCurrentlyActive(14 * 60, cal))
        assertFalse(gopOnly.isCurrentlyActive(14 * 60, cal))
        assertTrue(realGav.isCurrentlyActive(14 * 60, cal))
    }
}
