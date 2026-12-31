from __future__ import annotations

import os
import sys
import unittest
from datetime import datetime
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from poltava_light.models import (
    DailySchedule,
    EmergencyEvent,
    SlotStatus,
    TimeSlot,
    analyze_cross_midnight_phase,
    compute_schedule_diff,
    find_continuous_light_windows,
    group_slots_into_blocks,
)
from poltava_light.parser import ScheduleParser


def _make_day(statuses: list[SlotStatus], date: str = "19 грудня 2026 року") -> DailySchedule:
    slots = [
        TimeSlot(start_hour=i // 2, start_minute=30 if i % 2 else 0, status=st)
        for i, st in enumerate(statuses)
    ]
    return DailySchedule(date=date, slots=slots)


class PoltavaLightTests(unittest.TestCase):
    def test_cross_midnight_phase_merges_tomorrow(self) -> None:
        today = [SlotStatus.OFF] * 44 + [SlotStatus.ON] * 4      # 22:00-24:00 ON
        tomorrow = [SlotStatus.ON] * 6 + [SlotStatus.OFF] * 42   # 00:00-03:00 ON
        phase = analyze_cross_midnight_phase(_make_day(today), _make_day(tomorrow), now_min=22 * 60 + 30)
        self.assertIsNotNone(phase)
        assert phase is not None
        self.assertEqual(phase.status, SlotStatus.ON)
        self.assertEqual(phase.true_end_abs_min, 27 * 60)  # 03:00 tomorrow
        self.assertTrue(phase.wraps_into_tomorrow)
        self.assertEqual(phase.next_status, SlotStatus.OFF)
        self.assertEqual(phase.end_clock_formatted(), "03:00")

    def test_compute_schedule_diff(self) -> None:
        old = [SlotStatus.ON] * 48
        new = list(old)
        new[10] = SlotStatus.OFF
        new[11] = SlotStatus.OFF
        diff = compute_schedule_diff(
            "4.2",
            "19 грудня",
            _make_day(old).slots,
            _make_day(new).slots,
            "21:00",
        )
        self.assertIsNotNone(diff)
        assert diff is not None
        self.assertEqual(diff.delta_light_minutes, -60)
        self.assertEqual(diff.changed_ranges, ["05:00–06:00: Світло → Вимкн."])

    def test_continuous_windows_dual_queue_overlap(self) -> None:
        q1 = [SlotStatus.OFF] * 16 + [SlotStatus.ON] * 8 + [SlotStatus.OFF] * 24   # 08:00-12:00 ON
        q2 = [SlotStatus.OFF] * 18 + [SlotStatus.ON] * 6 + [SlotStatus.OFF] * 24   # 09:00-12:00 ON
        wins = find_continuous_light_windows(
            primary_today=_make_day(q1),
            primary_tomorrow=None,
            ref_min=0,
            min_duration_minutes=120,
            secondary_today=_make_day(q2),
        )
        self.assertEqual(len(wins), 1)
        self.assertEqual(wins[0].start_abs_min, 9 * 60)
        self.assertEqual(wins[0].end_abs_min, 12 * 60)
        self.assertEqual(wins[0].duration_minutes, 180)

    def test_parser_html_and_emergency(self) -> None:
        html_doc = """
        <div class="gpvinfodetail">
            Оновлено: 19 грудня 2026 20:00<br>
            <b>19 грудня 2026 року</b><br>
            з 12:30 по 20:00 — 2.5 черги
            <p class="gpv-title">Графік</p>
        </div>
        <table class="gpv-table">
            <tr>
                <td class="gpv-q">4.2</td>
                <td class="gpv-c gpv-s1" title="4.2: 00:00–00:30 — Увімкнено"></td>
                <td class="gpv-c gpv-s2" title="4.2: 00:30–01:00 — Вимкнено"></td>
                <td class="gpv-c gpv-s3" title="4.2: 01:00–01:30 — Перемикання"></td>
            </tr>
        </table>
        """
        parser = ScheduleParser()
        bundle = parser.parse_full_gpv_document(html_doc)
        self.assertIn("4.2", bundle.today_queues)
        sched = bundle.today_queues["4.2"]
        self.assertEqual(len(sched.slots), 3)
        self.assertEqual(sched.slots[0].status, SlotStatus.ON)
        self.assertEqual(sched.slots[1].status, SlotStatus.OFF)
        self.assertEqual(sched.slots[2].status, SlotStatus.SWITCHING)
        self.assertEqual(len(sched.dispatch_spans), 1)
        self.assertEqual(sched.dispatch_spans[0].volume_label, "2.5 черги")

        blocks = group_slots_into_blocks(sched.slots)
        self.assertEqual(len(blocks), 3)

        emg = parser.parse_emergency_json(
            '[{"unloaddata":"19-12-2026","beginhour":10,"beginminute":0,"endhour":23,"endminute":59,"unloadingtypeid":1,"unloadingtypename":"ГАВ","unloadingreasonname":"Дефіцит","note":""}]'
        )
        self.assertEqual(len(emg), 1)
        self.assertTrue(emg[0].is_currently_active(12 * 60, datetime(2026, 12, 19, 12, 0)))
        self.assertFalse(emg[0].is_currently_active(9 * 60, datetime(2026, 12, 19, 9, 0)))


if __name__ == "__main__":
    unittest.main()
