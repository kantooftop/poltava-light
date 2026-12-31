from __future__ import annotations

import hashlib
from dataclasses import dataclass, field
from datetime import datetime
from enum import Enum
from typing import Optional


class HardwareThemeMode(str, Enum):
    TE01_FIELD = "TE01_FIELD"   # Teenage Engineering x Braun matte graphite
    NTH24_OLED = "NTH24_OLED"   # Nothing OS x True #000000 AMOLED stealth


class HeroVisualizerMode(str, Enum):
    LED_MATRIX = "LED_MATRIX"       # 48-segment dual-row linear LED matrix
    RADIAL_CHRONO = "RADIAL_CHRONO" # 48-capsule 24h tactical chronograph radar


class SlotStatus(str, Enum):
    ON = "ON"
    OFF = "OFF"
    SWITCHING = "SWITCHING"
    UNKNOWN = "UNKNOWN"


@dataclass(frozen=True)
class TimeSlot:
    start_hour: int
    start_minute: int  # 0 or 30
    status: SlotStatus
    title: str = ""

    @property
    def slot_index(self) -> int:
        return max(0, min(47, (self.start_hour * 60 + self.start_minute) // 30))

    @property
    def time_range_str(self) -> str:
        start_m = self.start_hour * 60 + self.start_minute
        end_m = start_m + 30
        return f"{start_m // 60:02d}:{start_m % 60:02d}–{end_m // 60:02d}:{end_m % 60:02d}"


@dataclass(frozen=True)
class DispatchSpan:
    start_hour: int
    start_minute: int
    end_hour: int
    end_minute: int
    volume_label: str

    def start_min(self) -> int:
        return self.start_hour * 60 + self.start_minute

    def end_min(self) -> int:
        if self.end_hour == 23 and self.end_minute == 59:
            return 1440
        return self.end_hour * 60 + self.end_minute

    def is_active_at(self, now_min: int) -> bool:
        return self.start_min() <= now_min < self.end_min()

    @property
    def formatted_range(self) -> str:
        return f"{self.start_hour:02d}:{self.start_minute:02d}–{self.end_hour:02d}:{self.end_minute:02d}"


@dataclass(frozen=True)
class ScheduleDiff:
    queue_number: str
    date: str
    delta_light_minutes: int
    changed_ranges: list[str]
    detected_at: str


@dataclass(frozen=True)
class CrossMidnightPhase:
    status: SlotStatus
    phase_start_min: int
    true_end_abs_min: int
    next_status: Optional[SlotStatus]
    wraps_into_tomorrow: bool

    @property
    def total_duration_minutes(self) -> int:
        return max(30, self.true_end_abs_min - self.phase_start_min)

    def elapsed_minutes(self, now_min: int) -> int:
        return max(0, min(self.total_duration_minutes, now_min - self.phase_start_min))

    def remaining_minutes(self, now_min: int) -> int:
        return max(0, self.true_end_abs_min - now_min)

    def remaining_seconds(self, now_min: int, now_sec: int) -> int:
        total_now_sec = now_min * 60 + now_sec
        end_sec = self.true_end_abs_min * 60
        return max(0, end_sec - total_now_sec)

    def progress_fraction(self, now_min: int) -> float:
        return max(0.0, min(1.0, self.elapsed_minutes(now_min) / float(self.total_duration_minutes)))

    def end_clock_formatted(self) -> str:
        return format_abs_clock(self.true_end_abs_min)


@dataclass(frozen=True)
class PlannedLightWindow:
    start_abs_min: int
    end_abs_min: int
    duration_minutes: int
    crosses_midnight: bool


@dataclass(frozen=True)
class ScheduleStats:
    hours_on: float
    hours_off: float
    hours_switching: float


@dataclass(frozen=True)
class LightWindow:
    start_hour: int
    start_minute: int
    end_hour: int
    end_minute: int
    duration_minutes: int


@dataclass(frozen=True)
class ScheduleBlock:
    start_hour: int
    start_minute: int
    end_hour: int
    end_minute: int
    status: SlotStatus
    duration_minutes: int


@dataclass(frozen=True)
class SavedQueue:
    id: str
    label: str
    queue_number: str
    custom_name: str = ""
    is_pinned: bool = False

    @property
    def display_title(self) -> str:
        return f"{self.custom_name} · {self.queue_number}" if self.custom_name else f"Черга {self.queue_number}"

    @property
    def short_pill_title(self) -> str:
        return f"{self.custom_name} {self.queue_number}" if self.custom_name else self.queue_number


@dataclass(frozen=True)
class EmergencyEvent:
    date: str
    begin_hour: int
    begin_minute: int
    end_hour: int
    end_minute: int
    type_name: str
    type_id: int
    reason_name: str
    note: str
    created_date: str
    volume: int

    def is_currently_active(self, current_total_minutes: int, now: Optional[datetime] = None) -> bool:
        if self.type_id not in (1, 2):
            return False

        combined = f"{self.note} {self.reason_name} {self.type_name}".lower()
        if any(w in combined for w in ("скасован", "відбій", "відмін", "припинен")):
            return False

        if self.date and self.date.lower() != "null":
            dt = now or datetime.now()
            f1 = dt.strftime("%d-%m-%Y")
            f2 = dt.strftime("%d.%m.%Y")
            if f1 not in self.date and f2 not in self.date:
                return False

        if (self.end_hour > 0 or self.end_minute > 0) and not (self.end_hour == 23 and self.end_minute == 59):
            end_mins = self.end_hour * 60 + self.end_minute
            if current_total_minutes >= end_mins:
                return False

        start_mins = self.begin_hour * 60 + self.begin_minute
        if current_total_minutes < start_mins:
            return False

        return True


@dataclass(frozen=True)
class NotificationSettings:
    enabled: bool = True
    emergency_enabled: bool = True
    schedule_change_enabled: bool = True
    tomorrow_published_enabled: bool = True
    reminder_enabled: bool = True
    power_restored_reminder_enabled: bool = True
    reminder_lead_minutes: int = 15
    quiet_hours_enabled: bool = False
    auto_refresh_minutes: int = 5
    minimize_to_tray_on_close: bool = True
    animations_enabled: bool = True


@dataclass(frozen=True)
class DailySchedule:
    date: str
    slots: list[TimeSlot]
    summary_text: str = ""
    raw_hash: str = ""
    poe_updated_at: str = ""
    dispatch_spans: list[DispatchSpan] = field(default_factory=list)

    def __post_init__(self) -> None:
        if not self.raw_hash and self.slots:
            object.__setattr__(self, "raw_hash", compute_slots_hash(self.slots))

    def calculate_stats(self) -> ScheduleStats:
        on_slots = sum(1 for s in self.slots if s.status == SlotStatus.ON)
        off_slots = sum(1 for s in self.slots if s.status == SlotStatus.OFF)
        sw_slots = sum(1 for s in self.slots if s.status == SlotStatus.SWITCHING)
        return ScheduleStats(
            hours_on=on_slots * 0.5,
            hours_off=off_slots * 0.5,
            hours_switching=sw_slots * 0.5,
        )

    def find_longest_light_window(self) -> Optional[LightWindow]:
        if not self.slots:
            return None
        ordered = sorted(self.slots, key=lambda s: (s.start_hour, s.start_minute))
        best_start = -1
        best_count = 0
        cur_start = -1
        cur_count = 0
        for i, slot in enumerate(ordered):
            if slot.status == SlotStatus.ON:
                if cur_count == 0:
                    cur_start = i
                cur_count += 1
                if cur_count > best_count:
                    best_count = cur_count
                    best_start = cur_start
            else:
                cur_count = 0
                cur_start = -1

        if best_count == 0 or best_start == -1:
            return None

        start_slot = ordered[best_start]
        last_slot = ordered[best_start + best_count - 1]
        end_h = last_slot.start_hour
        end_m = last_slot.start_minute + 30
        if end_m >= 60:
            end_h += 1
            end_m = 0

        return LightWindow(
            start_hour=start_slot.start_hour,
            start_minute=start_slot.start_minute,
            end_hour=end_h,
            end_minute=end_m,
            duration_minutes=best_count * 30,
        )

    def to_share_text(self, queue_title: str, day_prefix: str = "") -> str:
        stats = self.calculate_stats()
        lines: list[str] = []
        tag = f" ({day_prefix})" if day_prefix else ""
        lines.append(f"⚡ Полтава Світло — {queue_title}{tag}")
        if self.date:
            lines.append(f"📅 {self.date}")
        if self.poe_updated_at:
            lines.append(f"🕒 Дані ПОЕ: {self.poe_updated_at}")
        lines.append("───────────────────")

        for b in group_slots_into_blocks(self.slots):
            emoji = {
                SlotStatus.ON: "✅",
                SlotStatus.OFF: "⛔",
                SlotStatus.SWITCHING: "⚠️",
                SlotStatus.UNKNOWN: "❓",
            }[b.status]
            label = {
                SlotStatus.ON: "Світло є",
                SlotStatus.OFF: "Світла немає",
                SlotStatus.SWITCHING: "Перемикання",
                SlotStatus.UNKNOWN: "Невідомо",
            }[b.status]
            lines.append(
                f"{emoji} {b.start_hour:02d}:{b.start_minute:02d} – {b.end_hour:02d}:{b.end_minute:02d}: "
                f"{label} ({format_duration(b.duration_minutes)})"
            )

        lines.append("───────────────────")
        lines.append(f"🟢 Зі світлом: {stats.hours_on:.1f} год")
        lines.append(f"🔴 Без світла: {stats.hours_off:.1f} год")
        if stats.hours_switching > 0:
            lines.append(f"🟡 Перемикання: {stats.hours_switching:.1f} год")
        window = self.find_longest_light_window()
        if window:
            lines.append(
                f"💡 Найдовше вікно: {window.start_hour:02d}:{window.start_minute:02d} – "
                f"{window.end_hour:02d}:{window.end_minute:02d} ({format_duration(window.duration_minutes)})"
            )
        return "\n".join(lines)


@dataclass(frozen=True)
class CheckResult:
    schedule: Optional[DailySchedule]
    emergencies: list[EmergencyEvent]
    error: Optional[str] = None
    tomorrow_schedule: Optional[DailySchedule] = None


def compute_slots_hash(slots: list[TimeSlot]) -> str:
    if not slots:
        return ""
    ordered = sorted(slots, key=lambda s: (s.start_hour, s.start_minute))
    raw = "".join(f"{s.start_hour}:{s.start_minute}={s.status.value}," for s in ordered)
    return hashlib.md5(raw.encode("utf-8")).hexdigest()


def _short_status_word(status: SlotStatus) -> str:
    return {
        SlotStatus.ON: "Світло",
        SlotStatus.OFF: "Вимкн.",
        SlotStatus.SWITCHING: "Перемик.",
        SlotStatus.UNKNOWN: "—",
    }[status]


def compute_schedule_diff(
    queue_number: str,
    date: str,
    old_slots: list[TimeSlot],
    new_slots: list[TimeSlot],
    detected_at: str,
) -> Optional[ScheduleDiff]:
    if len(old_slots) < 48 or len(new_slots) < 48:
        return None
    old_arr = [SlotStatus.UNKNOWN] * 48
    new_arr = [SlotStatus.UNKNOWN] * 48
    for s in old_slots:
        old_arr[s.slot_index] = s.status
    for s in new_slots:
        new_arr[s.slot_index] = s.status

    old_on = sum(1 for s in old_arr if s == SlotStatus.ON)
    new_on = sum(1 for s in new_arr if s == SlotStatus.ON)
    ranges: list[str] = []

    idx = 0
    while idx < 48:
        if old_arr[idx] != new_arr[idx]:
            from_st = old_arr[idx]
            to_st = new_arr[idx]
            start_idx = idx
            while idx + 1 < 48 and old_arr[idx + 1] == from_st and new_arr[idx + 1] == to_st:
                idx += 1
            start_m = start_idx * 30
            end_m = (idx + 1) * 30
            ranges.append(
                f"{start_m // 60:02d}:{start_m % 60:02d}–{end_m // 60:02d}:{end_m % 60:02d}: "
                f"{_short_status_word(from_st)} → {_short_status_word(to_st)}"
            )
        idx += 1

    if not ranges:
        return None

    return ScheduleDiff(
        queue_number=queue_number,
        date=date,
        delta_light_minutes=(new_on - old_on) * 30,
        changed_ranges=ranges,
        detected_at=detected_at,
    )


def analyze_cross_midnight_phase(
    today: Optional[DailySchedule],
    tomorrow: Optional[DailySchedule],
    now_min: int,
) -> Optional[CrossMidnightPhase]:
    if not today or not today.slots:
        return None
    has_tomorrow = tomorrow is not None and len(tomorrow.slots) >= 48
    total_slots = 96 if has_tomorrow else 48
    timeline = [SlotStatus.UNKNOWN] * total_slots

    for s in today.slots:
        timeline[s.slot_index] = s.status
    if has_tomorrow and tomorrow is not None:
        for s in tomorrow.slots:
            timeline[48 + s.slot_index] = s.status

    cur_idx = max(0, min(47, now_min // 30))
    cur_status = timeline[cur_idx]
    if cur_status == SlotStatus.UNKNOWN:
        return None

    start_idx = cur_idx
    while start_idx > 0 and timeline[start_idx - 1] == cur_status:
        start_idx -= 1

    end_idx = cur_idx + 1
    while end_idx < total_slots and timeline[end_idx] == cur_status:
        end_idx += 1

    next_status = None
    if end_idx < total_slots and timeline[end_idx] != SlotStatus.UNKNOWN:
        next_status = timeline[end_idx]

    true_end_abs_min = end_idx * 30
    return CrossMidnightPhase(
        status=cur_status,
        phase_start_min=start_idx * 30,
        true_end_abs_min=true_end_abs_min,
        next_status=next_status,
        wraps_into_tomorrow=true_end_abs_min > 1440,
    )


def find_continuous_light_windows(
    primary_today: Optional[DailySchedule],
    primary_tomorrow: Optional[DailySchedule],
    ref_min: int,
    min_duration_minutes: int,
    secondary_today: Optional[DailySchedule] = None,
    secondary_tomorrow: Optional[DailySchedule] = None,
) -> list[PlannedLightWindow]:
    if not primary_today or not primary_today.slots:
        return []

    include_tomorrow = (
        ref_min >= 0
        and primary_tomorrow is not None
        and len(primary_tomorrow.slots) >= 48
        and (
            secondary_today is None
            or (secondary_tomorrow is not None and len(secondary_tomorrow.slots) >= 48)
        )
    )

    total_slots = 96 if include_tomorrow else 48
    p_arr = [SlotStatus.UNKNOWN] * total_slots
    for s in primary_today.slots:
        p_arr[s.slot_index] = s.status
    if include_tomorrow and primary_tomorrow is not None:
        for s in primary_tomorrow.slots:
            p_arr[48 + s.slot_index] = s.status

    if secondary_today is not None and secondary_today.slots:
        s_arr = [SlotStatus.UNKNOWN] * total_slots
        for s in secondary_today.slots:
            s_arr[s.slot_index] = s.status
        if include_tomorrow and secondary_tomorrow is not None:
            for s in secondary_tomorrow.slots:
                s_arr[48 + s.slot_index] = s.status
        is_lit = [p_arr[i] == SlotStatus.ON and s_arr[i] == SlotStatus.ON for i in range(total_slots)]
    else:
        is_lit = [p_arr[i] == SlotStatus.ON for i in range(total_slots)]

    results: list[PlannedLightWindow] = []
    i = 0
    while i < total_slots:
        if is_lit[i]:
            start_slot = i
            while i + 1 < total_slots and is_lit[i + 1]:
                i += 1
            raw_start_min = start_slot * 30
            raw_end_min = (i + 1) * 30
            if raw_start_min < 1440:
                eff_start = max(raw_start_min, ref_min) if ref_min >= 0 else raw_start_min
                dur = raw_end_min - eff_start
                if dur >= min_duration_minutes:
                    results.append(
                        PlannedLightWindow(
                            start_abs_min=eff_start,
                            end_abs_min=raw_end_min,
                            duration_minutes=dur,
                            crosses_midnight=raw_end_min > 1440,
                        )
                    )
        i += 1
    return results


def format_abs_clock(abs_min: int) -> str:
    norm = 1440 if abs_min == 1440 else (abs_min % 1440)
    return f"{norm // 60:02d}:{norm % 60:02d}"


def group_slots_into_blocks(slots: list[TimeSlot]) -> list[ScheduleBlock]:
    if not slots:
        return []
    ordered = sorted(slots, key=lambda s: (s.start_hour, s.start_minute))
    blocks: list[ScheduleBlock] = []

    cur_status = ordered[0].status
    block_start_h = ordered[0].start_hour
    block_start_m = ordered[0].start_minute
    count = 1

    for i in range(1, len(ordered)):
        slot = ordered[i]
        if slot.status == cur_status:
            count += 1
        else:
            prev = ordered[i - 1]
            end_h = prev.start_hour
            end_m = prev.start_minute + 30
            if end_m >= 60:
                end_h += 1
                end_m = 0
            blocks.append(
                ScheduleBlock(
                    start_hour=block_start_h,
                    start_minute=block_start_m,
                    end_hour=end_h,
                    end_minute=end_m,
                    status=cur_status,
                    duration_minutes=count * 30,
                )
            )
            cur_status = slot.status
            block_start_h = slot.start_hour
            block_start_m = slot.start_minute
            count = 1

    last = ordered[-1]
    end_h = last.start_hour
    end_m = last.start_minute + 30
    if end_m >= 60:
        end_h += 1
        end_m = 0
    blocks.append(
        ScheduleBlock(
            start_hour=block_start_h,
            start_minute=block_start_m,
            end_hour=end_h,
            end_minute=end_m,
            status=cur_status,
            duration_minutes=count * 30,
        )
    )
    return blocks


def format_duration(minutes: int) -> str:
    h = minutes // 60
    m = minutes % 60
    if h > 0 and m > 0:
        return f"{h} год {m} хв"
    if h > 0:
        return f"{h} год"
    return f"{m} хв"
