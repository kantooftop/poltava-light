from __future__ import annotations

import json
import re
from dataclasses import dataclass
from datetime import datetime
from typing import Optional

from lxml import html as lhtml

from .models import (
    DailySchedule,
    DispatchSpan,
    EmergencyEvent,
    SlotStatus,
    TimeSlot,
    compute_slots_hash,
)

QUEUE_RE = re.compile(r"(\d\.\d)")
TIME_RE = re.compile(r"(\d{1,2}):(\d{2})")
UPDATED_RE = re.compile(r"Оновлено:\s*([^\n<]+)", re.IGNORECASE)
DISPATCH_LINE_RE = re.compile(
    r"з\s*(\d{1,2}):(\d{2})\s*по\s*(\d{1,2}):(\d{2})[^\d\n]*?(\d+(?:[.,]\d+)?)\s*(черг[аиу]?|підчерг[аиу]?)",
    re.IGNORECASE,
)
DATE_RE = re.compile(r"(\d{1,2}\s+[а-яіїєґ]+\s+\d{4}(?:\s*року)?)", re.IGNORECASE)


@dataclass(frozen=True)
class ParsedGpvBundle:
    today_queues: dict[str, DailySchedule]
    tomorrow_queues: dict[str, DailySchedule]
    date_text: str
    summary_text: str
    poe_updated_at: str = ""
    today_dispatch_spans: list[DispatchSpan] = None  # type: ignore[assignment]
    tomorrow_date_text: str = ""
    tomorrow_summary_text: str = ""
    tomorrow_dispatch_spans: list[DispatchSpan] = None  # type: ignore[assignment]

    def __post_init__(self) -> None:
        if self.today_dispatch_spans is None:
            object.__setattr__(self, "today_dispatch_spans", [])
        if self.tomorrow_dispatch_spans is None:
            object.__setattr__(self, "tomorrow_dispatch_spans", [])


@dataclass(frozen=True)
class _BlockMeta:
    date_text: str
    clean_summary: str
    poe_updated_at: str
    dispatch_spans: list[DispatchSpan]


def _format_queue_word(num_str: str) -> str:
    if "." in num_str:
        return "черги"
    try:
        n = int(num_str)
    except ValueError:
        return "черг"
    if n == 1:
        return "черга"
    if 2 <= n <= 4:
        return "черги"
    return "черг"


def _shorten_poe_timestamp(raw: str) -> str:
    cleaned = re.sub(r"\s+", " ", raw).strip()
    t_m = TIME_RE.search(cleaned)
    d_m = DATE_RE.search(cleaned)
    if d_m and t_m:
        date_part = re.sub(r"\s*року", "", d_m.group(1), flags=re.IGNORECASE).strip()
        return f"{date_part} · {t_m.group(0)}"
    return cleaned


class ScheduleParser:
    TARGET_QUEUE = "4.2"

    def parse_full_gpv_document(self, html_text: str) -> ParsedGpvBundle:
        if not html_text or not html_text.strip():
            return ParsedGpvBundle({}, {}, "", "")
        try:
            doc = lhtml.fromstring(html_text)
            m_global = UPDATED_RE.search(html_text)
            global_updated_at = _shorten_poe_timestamp(m_global.group(1).strip()) if m_global else ""

            info_blocks = doc.xpath("//div[contains(concat(' ', normalize-space(@class), ' '), ' gpvinfodetail ')]")
            gpv_tables = doc.xpath("//table[contains(concat(' ', normalize-space(@class), ' '), ' gpv-table ')]")
            if not gpv_tables:
                gpv_tables = doc.xpath("//table")

            today_meta = self._extract_clean_block_meta(
                info_blocks[0] if len(info_blocks) > 0 else None,
                global_updated_at,
            )
            today_map = (
                self._parse_table_all_queues(
                    gpv_tables[0],
                    today_meta.date_text,
                    today_meta.clean_summary,
                    today_meta.poe_updated_at,
                    today_meta.dispatch_spans,
                )
                if len(gpv_tables) >= 1
                else {}
            )

            tomorrow_meta = (
                self._extract_clean_block_meta(
                    info_blocks[1] if len(info_blocks) > 1 else None,
                    global_updated_at,
                )
                if len(gpv_tables) >= 2
                else None
            )

            tomorrow_map: dict[str, DailySchedule] = {}
            if len(gpv_tables) >= 2:
                t_date = (tomorrow_meta.date_text if tomorrow_meta and tomorrow_meta.date_text else "Завтра")
                t_summary = (
                    tomorrow_meta.clean_summary
                    if tomorrow_meta and tomorrow_meta.clean_summary
                    else "Опубліковано графік на завтра"
                )
                t_updated = (
                    tomorrow_meta.poe_updated_at
                    if tomorrow_meta and tomorrow_meta.poe_updated_at
                    else global_updated_at
                )
                t_spans = tomorrow_meta.dispatch_spans if tomorrow_meta else []
                tomorrow_map = self._parse_table_all_queues(
                    gpv_tables[1], t_date, t_summary, t_updated, t_spans
                )

            return ParsedGpvBundle(
                today_queues=today_map,
                tomorrow_queues=tomorrow_map,
                date_text=today_meta.date_text,
                summary_text=today_meta.clean_summary,
                poe_updated_at=today_meta.poe_updated_at,
                today_dispatch_spans=today_meta.dispatch_spans,
                tomorrow_date_text=tomorrow_meta.date_text if tomorrow_meta else "",
                tomorrow_summary_text=tomorrow_meta.clean_summary if tomorrow_meta else "",
                tomorrow_dispatch_spans=tomorrow_meta.dispatch_spans if tomorrow_meta else [],
            )
        except Exception:
            return ParsedGpvBundle({}, {}, "", "")

    def _extract_clean_block_meta(self, block: Optional[lhtml.HtmlElement], fallback_updated_at: str) -> _BlockMeta:
        if block is None:
            return _BlockMeta("", "", fallback_updated_at, [])

        block_html = lhtml.tostring(block, encoding="unicode")
        m_upd = UPDATED_RE.search(block_html)
        updated_at = _shorten_poe_timestamp(m_upd.group(1).strip()) if m_upd else ""
        if not updated_at:
            updated_at = fallback_updated_at

        parts: list[str] = []
        if block.text:
            parts.append(block.text)
        for child in block:
            tag = (child.tag or "").lower() if isinstance(child.tag, str) else ""
            if tag in ("style", "script", "table"):
                break
            cls = child.get("class") or ""
            if any(c in cls for c in ("gpv-title", "gpv-box", "gpv-chart")):
                break
            if tag == "br":
                parts.append("\n")
            else:
                parts.append(child.text_content())
            if child.tail:
                parts.append(child.tail)

        raw_lines = "".join(parts).splitlines()
        clean_lines = [re.sub(r"\s+", " ", ln).strip() for ln in raw_lines]
        clean_header = "\n".join(ln for ln in clean_lines if ln)

        bolds = block.xpath(".//b")
        first_bold = bolds[0].text_content().strip() if bolds else ""
        d_m = DATE_RE.search(clean_header)
        date_text = d_m.group(1).strip() if d_m else first_bold

        spans: list[DispatchSpan] = []
        for m in DISPATCH_LINE_RE.findAll(clean_header) if hasattr(DISPATCH_LINE_RE, "findAll") else DISPATCH_LINE_RE.finditer(clean_header):
            sh, sm, eh, em = int(m.group(1)), int(m.group(2)), int(m.group(3)), int(m.group(4))
            vol_num = m.group(5).replace(",", ".")
            spans.append(
                DispatchSpan(
                    start_hour=sh,
                    start_minute=sm,
                    end_hour=eh,
                    end_minute=em,
                    volume_label=f"{vol_num} {_format_queue_word(vol_num)}",
                )
            )

        return _BlockMeta(
            date_text=date_text,
            clean_summary=clean_header,
            poe_updated_at=updated_at,
            dispatch_spans=spans,
        )

    def _parse_table_all_queues(
        self,
        table: lhtml.HtmlElement,
        date_text: str,
        summary_text: str,
        poe_updated_at: str,
        dispatch_spans: list[DispatchSpan],
    ) -> dict[str, DailySchedule]:
        result: dict[str, DailySchedule] = {}
        rows = table.xpath(".//tr")
        for row in rows:
            q_cells = row.xpath(".//*[self::td or self::th][contains(concat(' ', normalize-space(@class), ' '), ' gpv-q ')]")
            if not q_cells:
                continue
            q_m = QUEUE_RE.search(q_cells[0].text_content().strip())
            if not q_m:
                continue
            queue_num = q_m.group(1)

            cells = row.xpath(".//td[contains(concat(' ', normalize-space(@class), ' '), ' gpv-c ')]")
            if not cells:
                continue

            slots: list[TimeSlot] = []
            for cell in cells:
                title = cell.get("title") or ""
                cls = cell.get("class") or ""
                if "gpv-s1" in cls:
                    status = SlotStatus.ON
                elif "gpv-s2" in cls:
                    status = SlotStatus.OFF
                elif "gpv-s3" in cls:
                    status = SlotStatus.SWITCHING
                else:
                    status = SlotStatus.UNKNOWN

                tm = TIME_RE.search(title)
                sh = int(tm.group(1)) if tm else 0
                sm = int(tm.group(2)) if tm else 0
                slots.append(TimeSlot(start_hour=sh, start_minute=sm, status=status, title=title))

            slots.sort(key=lambda s: (s.start_hour, s.start_minute))
            result[queue_num] = DailySchedule(
                date=date_text,
                slots=slots,
                summary_text=summary_text,
                raw_hash=compute_slots_hash(slots),
                poe_updated_at=poe_updated_at,
                dispatch_spans=dispatch_spans,
            )
        return result

    @staticmethod
    def _opt_clean_str(obj: dict, key: str) -> str:
        val = obj.get(key)
        if val is None:
            return ""
        s = str(val).strip()
        if s.lower() in ("null", "undefined", "none"):
            return ""
        return s

    def parse_emergency_json(self, json_text: str) -> list[EmergencyEvent]:
        events: list[EmergencyEvent] = []
        try:
            trimmed = (json_text or "").strip()
            if not trimmed or trimmed == "[]":
                return events
            parsed = json.loads(trimmed)
            arr = parsed.get("value", []) if isinstance(parsed, dict) else parsed
            if not isinstance(arr, list):
                return events
            for obj in arr:
                if not isinstance(obj, dict):
                    continue
                events.append(
                    EmergencyEvent(
                        date=self._opt_clean_str(obj, "unloaddata"),
                        begin_hour=int(obj.get("beginhour") or 0),
                        begin_minute=int(obj.get("beginminute") or 0),
                        end_hour=int(obj.get("endhour") or 0),
                        end_minute=int(obj.get("endminute") or 0),
                        type_name=self._opt_clean_str(obj, "unloadingtypename"),
                        type_id=int(obj.get("unloadingtypeid") or 0),
                        reason_name=self._opt_clean_str(obj, "unloadingreasonname"),
                        note=self._opt_clean_str(obj, "note"),
                        created_date=self._opt_clean_str(obj, "createddate"),
                        volume=int(obj.get("volume") or 0),
                    )
                )
        except Exception:
            pass
        return events

    def has_active_emergency(
        self,
        events: list[EmergencyEvent],
        current_total_minutes: int = -1,
        now: Optional[datetime] = None,
    ) -> bool:
        dt = now or datetime.now()
        mins = current_total_minutes if current_total_minutes >= 0 else (dt.hour * 60 + dt.minute)
        return any(e.is_currently_active(mins, dt) for e in events)
