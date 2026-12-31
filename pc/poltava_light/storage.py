from __future__ import annotations

import json
import os
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta
from pathlib import Path
from typing import Optional

from .api import PoeApiService
from .models import (
    CheckResult,
    DailySchedule,
    DispatchSpan,
    EmergencyEvent,
    HardwareThemeMode,
    HeroVisualizerMode,
    NotificationSettings,
    SavedQueue,
    ScheduleDiff,
    SlotStatus,
    TimeSlot,
    compute_schedule_diff,
)
from .parser import ScheduleParser

ALL_POLTAVA_QUEUES = [
    "1.1", "1.2",
    "2.1", "2.2",
    "3.1", "3.2",
    "4.1", "4.2",
    "5.1", "5.2",
    "6.1", "6.2",
]

LOCATION_NAME_PRESETS = ["Дім", "Робота", "Батьки", "Дача", "Офіс"]


def _default_state_path() -> Path:
    base = Path(os.environ.get("LOCALAPPDATA") or (Path.home() / "AppData" / "Local"))
    d = base / "PoltavaLight"
    d.mkdir(parents=True, exist_ok=True)
    return d / "state.json"


def _serialize_schedule(sched: DailySchedule) -> dict:
    return {
        "date": sched.date,
        "summary_text": sched.summary_text,
        "raw_hash": sched.raw_hash,
        "poe_updated_at": sched.poe_updated_at,
        "slots": [
            {
                "h": s.start_hour,
                "m": s.start_minute,
                "s": s.status.value,
                "t": s.title,
            }
            for s in sched.slots
        ],
        "dispatch_spans": [
            {
                "sh": sp.start_hour,
                "sm": sp.start_minute,
                "eh": sp.end_hour,
                "em": sp.end_minute,
                "v": sp.volume_label,
            }
            for sp in sched.dispatch_spans
        ],
    }


def _deserialize_schedule(data: Optional[dict]) -> Optional[DailySchedule]:
    if not data or not isinstance(data, dict):
        return None
    slots = [
        TimeSlot(
            start_hour=int(it["h"]),
            start_minute=int(it["m"]),
            status=SlotStatus(it["s"]),
            title=str(it.get("t", "")),
        )
        for it in data.get("slots", [])
    ]
    spans = [
        DispatchSpan(
            start_hour=int(sp["sh"]),
            start_minute=int(sp["sm"]),
            end_hour=int(sp["eh"]),
            end_minute=int(sp["em"]),
            volume_label=str(sp["v"]),
        )
        for sp in data.get("dispatch_spans", [])
    ]
    return DailySchedule(
        date=str(data.get("date", "")),
        slots=slots,
        summary_text=str(data.get("summary_text", "")),
        raw_hash=str(data.get("raw_hash", "")),
        poe_updated_at=str(data.get("poe_updated_at", "")),
        dispatch_spans=spans,
    )


class ScheduleRepository:
    def __init__(self, state_path: Optional[Path] = None) -> None:
        self.state_path = state_path or _default_state_path()
        self.api = PoeApiService()
        self.parser = ScheduleParser()
        self._state: dict = self._load_state()
        self._rollover_if_new_day()

    def _load_state(self) -> dict:
        if self.state_path.exists():
            try:
                return json.loads(self.state_path.read_text(encoding="utf-8"))
            except Exception:
                pass
        return {}

    def _save_state(self) -> None:
        try:
            self.state_path.parent.mkdir(parents=True, exist_ok=True)
            self.state_path.write_text(
                json.dumps(self._state, ensure_ascii=False, indent=2),
                encoding="utf-8",
            )
        except Exception:
            pass

    def _rollover_if_new_day(self) -> None:
        today_ymd = datetime.now().strftime("%Y-%m-%d")
        cached_ymd = self._state.get("cached_today_ymd")
        if cached_ymd and cached_ymd != today_ymd:
            yesterday_ymd = (datetime.now() - timedelta(days=1)).strftime("%Y-%m-%d")
            if cached_ymd == yesterday_ymd and self._state.get("tomorrow_queues"):
                self._state["today_queues"] = self._state.get("tomorrow_queues", {})
                self._state["tomorrow_queues"] = {}
                self._state["cached_today_ymd"] = today_ymd
                self._state["last_diff"] = None
            else:
                self._state["today_queues"] = {}
                self._state["tomorrow_queues"] = {}
                self._state["cached_today_ymd"] = today_ymd
                self._state["last_diff"] = None
            self._save_state()

    # ---- Theme & Visualizer ----

    def get_theme_mode(self) -> HardwareThemeMode:
        raw = self._state.get("theme_mode", HardwareThemeMode.TE01_FIELD.value)
        try:
            return HardwareThemeMode(raw)
        except Exception:
            return HardwareThemeMode.TE01_FIELD

    def set_theme_mode(self, mode: HardwareThemeMode) -> None:
        self._state["theme_mode"] = mode.value
        self._save_state()

    def get_visualizer_mode(self) -> HeroVisualizerMode:
        raw = self._state.get("visualizer_mode", HeroVisualizerMode.LED_MATRIX.value)
        try:
            return HeroVisualizerMode(raw)
        except Exception:
            return HeroVisualizerMode.LED_MATRIX

    def set_visualizer_mode(self, mode: HeroVisualizerMode) -> None:
        self._state["visualizer_mode"] = mode.value
        self._save_state()

    # ---- Queues & Locations ----

    def get_selected_queue(self) -> str:
        q = self._state.get("selected_queue", "4.2")
        return q if q in ALL_POLTAVA_QUEUES else "4.2"

    def set_selected_queue(self, queue_number: str) -> None:
        if queue_number in ALL_POLTAVA_QUEUES:
            self._state["selected_queue"] = queue_number
            self._save_state()

    def get_custom_names(self) -> dict[str, str]:
        raw = self._state.get("custom_names", {})
        return {k: str(v) for k, v in raw.items() if k in ALL_POLTAVA_QUEUES and str(v).strip()}

    def get_queue_custom_name(self, queue_number: str) -> str:
        return self.get_custom_names().get(queue_number, "").strip()

    def get_selected_queue_label(self) -> str:
        q = self.get_selected_queue()
        custom = self.get_queue_custom_name(q)
        return f"{custom} · {q}" if custom else f"Черга {q}"

    def set_queue_custom_name(self, queue_number: str, name: str) -> None:
        names = self.get_custom_names()
        cleaned = name.strip()[:18]
        if not cleaned:
            names.pop(queue_number, None)
        else:
            names[queue_number] = cleaned
            pins = self._load_pinned_list()
            if queue_number not in pins and len(pins) < 4:
                pins.append(queue_number)
                self._state["pinned_queues"] = pins
        self._state["custom_names"] = names
        self._save_state()

    def _load_pinned_list(self) -> list[str]:
        raw = self._state.get("pinned_queues", [])
        pins = [q for q in raw if q in ALL_POLTAVA_QUEUES]
        if not pins:
            pins = [self.get_selected_queue()]
        return pins

    def toggle_pin_queue(self, queue_number: str) -> list[SavedQueue]:
        pins = self._load_pinned_list()
        if queue_number in pins:
            if len(pins) > 1:
                pins.remove(queue_number)
        else:
            if len(pins) >= 4:
                pins.pop(0)
            pins.append(queue_number)
        self._state["pinned_queues"] = pins
        self._save_state()
        return self.get_saved_queues()

    def get_saved_queues(self) -> list[SavedQueue]:
        names = self.get_custom_names()
        pins = set(self._load_pinned_list())
        return [
            SavedQueue(
                id=q,
                label=names.get(q, f"Черга {q}"),
                queue_number=q,
                custom_name=names.get(q, ""),
                is_pinned=q in pins,
            )
            for q in ALL_POLTAVA_QUEUES
        ]

    # ---- Notification Settings ----

    def get_notification_settings(self) -> NotificationSettings:
        raw = self._state.get("notification_settings", {})
        return NotificationSettings(
            enabled=bool(raw.get("enabled", True)),
            emergency_enabled=bool(raw.get("emergency_enabled", True)),
            schedule_change_enabled=bool(raw.get("schedule_change_enabled", True)),
            tomorrow_published_enabled=bool(raw.get("tomorrow_published_enabled", True)),
            reminder_enabled=bool(raw.get("reminder_enabled", True)),
            power_restored_reminder_enabled=bool(raw.get("power_restored_reminder_enabled", True)),
            reminder_lead_minutes=int(raw.get("reminder_lead_minutes", 15)),
            quiet_hours_enabled=bool(raw.get("quiet_hours_enabled", False)),
            auto_refresh_minutes=int(raw.get("auto_refresh_minutes", 5)),
            minimize_to_tray_on_close=bool(raw.get("minimize_to_tray_on_close", True)),
            animations_enabled=bool(raw.get("animations_enabled", True)),
        )

    def save_notification_settings(self, s: NotificationSettings) -> None:
        self._state["notification_settings"] = {
            "enabled": s.enabled,
            "emergency_enabled": s.emergency_enabled,
            "schedule_change_enabled": s.schedule_change_enabled,
            "tomorrow_published_enabled": s.tomorrow_published_enabled,
            "reminder_enabled": s.reminder_enabled,
            "power_restored_reminder_enabled": s.power_restored_reminder_enabled,
            "reminder_lead_minutes": s.reminder_lead_minutes,
            "quiet_hours_enabled": s.quiet_hours_enabled,
            "auto_refresh_minutes": s.auto_refresh_minutes,
            "minimize_to_tray_on_close": s.minimize_to_tray_on_close,
            "animations_enabled": s.animations_enabled,
        }
        self._save_state()

    # ---- Cached Data & Network Refresh ----

    def get_last_check_time(self) -> str:
        return str(self._state.get("last_check_time", ""))

    def get_all_cached_today(self) -> dict[str, DailySchedule]:
        self._rollover_if_new_day()
        raw = self._state.get("today_queues", {})
        res: dict[str, DailySchedule] = {}
        for q, d in raw.items():
            sched = _deserialize_schedule(d)
            if sched:
                res[q] = sched
        return res

    def get_all_cached_tomorrow(self) -> dict[str, DailySchedule]:
        self._rollover_if_new_day()
        raw = self._state.get("tomorrow_queues", {})
        res: dict[str, DailySchedule] = {}
        for q, d in raw.items():
            sched = _deserialize_schedule(d)
            if sched:
                res[q] = sched
        return res

    def get_cached_result(self, queue: Optional[str] = None) -> CheckResult:
        q = queue or self.get_selected_queue()
        today_all = self.get_all_cached_today()
        tomorrow_all = self.get_all_cached_tomorrow()
        emergencies = self.parser.parse_emergency_json(self._state.get("cached_emergencies_json", "[]"))
        return CheckResult(
            schedule=today_all.get(q),
            emergencies=emergencies,
            tomorrow_schedule=tomorrow_all.get(q),
        )

    def get_last_diff(self) -> Optional[ScheduleDiff]:
        raw = self._state.get("last_diff")
        if not raw or not isinstance(raw, dict):
            return None
        return ScheduleDiff(
            queue_number=str(raw.get("queue_number", "")),
            date=str(raw.get("date", "")),
            delta_light_minutes=int(raw.get("delta_light_minutes", 0)),
            changed_ranges=list(raw.get("changed_ranges", [])),
            detected_at=str(raw.get("detected_at", "")),
        )

    def clear_last_diff(self) -> None:
        self._state["last_diff"] = None
        self._save_state()

    def refresh_from_network(self) -> tuple[CheckResult, Optional[ScheduleDiff], bool]:
        """
        Fetches GPV HTML + Emergency JSON concurrently.
        Returns (CheckResult for selected queue, new ScheduleDiff if any, tomorrow_newly_published).
        """
        selected_q = self.get_selected_queue()
        prev_today_all = self.get_all_cached_today()
        prev_tomorrow_all = self.get_all_cached_tomorrow()
        prev_selected = prev_today_all.get(selected_q)
        had_tomorrow = bool(prev_tomorrow_all)

        with ThreadPoolExecutor(max_workers=2) as pool:
            f_html = pool.submit(self.api.fetch_gpv_html)
            f_emg = pool.submit(self.api.fetch_emergency_json)
            html_text = f_html.result()
            emg_json = f_emg.result()

        bundle = self.parser.parse_full_gpv_document(html_text)
        emergencies = self.parser.parse_emergency_json(emg_json)

        now = datetime.now()
        now_hms = now.strftime("%H:%M:%S")
        today_ymd = now.strftime("%Y-%m-%d")

        new_diff: Optional[ScheduleDiff] = None
        new_selected = bundle.today_queues.get(selected_q)
        if prev_selected and new_selected and prev_selected.raw_hash != new_selected.raw_hash:
            new_diff = compute_schedule_diff(
                queue_number=selected_q,
                date=new_selected.date,
                old_slots=prev_selected.slots,
                new_slots=new_selected.slots,
                detected_at=now.strftime("%H:%M"),
            )
            if new_diff:
                self._state["last_diff"] = {
                    "queue_number": new_diff.queue_number,
                    "date": new_diff.date,
                    "delta_light_minutes": new_diff.delta_light_minutes,
                    "changed_ranges": new_diff.changed_ranges,
                    "detected_at": new_diff.detected_at,
                }

        tomorrow_newly_published = (not had_tomorrow) and bool(bundle.tomorrow_queues)

        if bundle.today_queues:
            self._state["today_queues"] = {q: _serialize_schedule(s) for q, s in bundle.today_queues.items()}
            self._state["cached_today_ymd"] = today_ymd
        self._state["tomorrow_queues"] = {q: _serialize_schedule(s) for q, s in bundle.tomorrow_queues.items()}
        self._state["cached_emergencies_json"] = emg_json
        self._state["last_check_time"] = now_hms
        self._save_state()

        return (
            CheckResult(
                schedule=new_selected,
                emergencies=emergencies,
                tomorrow_schedule=bundle.tomorrow_queues.get(selected_q),
            ),
            new_diff,
            tomorrow_newly_published,
        )
