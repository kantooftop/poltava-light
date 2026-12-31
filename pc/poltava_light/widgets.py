from __future__ import annotations

import math
from typing import Optional

from PySide6.QtCore import QPointF, QRectF, Qt, Signal
from PySide6.QtGui import (
    QColor,
    QConicalGradient,
    QFont,
    QLinearGradient,
    QPainter,
    QPen,
    QRadialGradient,
)
from PySide6.QtWidgets import QToolTip, QWidget

from .models import DailySchedule, SlotStatus
from .theme import HardwarePalette, TE01_PALETTE, status_color


def _slot_label_uk(status: SlotStatus) -> str:
    return {
        SlotStatus.ON: "Світло є",
        SlotStatus.OFF: "Світла немає",
        SlotStatus.SWITCHING: "Перемикання",
        SlotStatus.UNKNOWN: "Невідомо",
    }[status]


def _blend(c1: QColor, c2: QColor, t: float) -> QColor:
    t = max(0.0, min(1.0, t))
    return QColor(
        int(c1.red() + (c2.red() - c1.red()) * t),
        int(c1.green() + (c2.green() - c1.green()) * t),
        int(c1.blue() + (c2.blue() - c1.blue()) * t),
        int(c1.alpha() + (c2.alpha() - c1.alpha()) * t),
    )


def _iridescent_colors(palette: HardwarePalette, status: SlotStatus) -> tuple[QColor, QColor, QColor]:
    if status == SlotStatus.ON:
        return (
            QColor(palette.power_on),
            QColor("#3BF5E0"),
            QColor("#7CFF6B"),
        )
    if status == SlotStatus.OFF:
        return (
            QColor(palette.power_off),
            QColor("#FF9929"),
            QColor("#FF2E63"),
        )
    if status == SlotStatus.SWITCHING:
        return (
            QColor(palette.power_switching),
            QColor("#FFE066"),
            QColor("#FF7B00"),
        )
    return (
        QColor(palette.power_unknown),
        QColor(palette.text_muted),
        QColor(palette.border),
    )


class AmbientGradientStrip(QWidget):
    """Sleek 3px flowing iridescent accent strip along the top edge of the header."""

    def __init__(self, parent: Optional[QWidget] = None) -> None:
        super().__init__(parent)
        self.setFixedHeight(4)
        self._phase = 0.0
        self._status = SlotStatus.UNKNOWN
        self._palette = TE01_PALETTE
        self._anim_enabled = True

    def set_state(self, status: SlotStatus, palette: HardwarePalette) -> None:
        self._status = status
        self._palette = palette
        self.update()

    def set_phase(self, phase: float, enabled: bool) -> None:
        self._phase = phase
        self._anim_enabled = enabled
        self.update()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing, True)
        w = max(1.0, float(self.width()))
        h = float(self.height())
        c1, c2, c3 = _iridescent_colors(self._palette, self._status)

        grad = QLinearGradient(0, 0, w, 0)
        shift = (self._phase * 0.22) % 1.0 if self._anim_enabled else 0.0
        for i in range(6):
            pos = i / 5.0
            wave = (math.sin((pos + shift) * math.tau) + 1.0) * 0.5
            if wave < 0.5:
                col = _blend(c1, c2, wave * 2.0)
            else:
                col = _blend(c2, c3, (wave - 0.5) * 2.0)
            grad.setColorAt(pos, col)

        p.setBrush(grad)
        p.setPen(Qt.NoPen)
        p.drawRoundedRect(QRectF(0, 0, w, h), 2.0, 2.0)


class LivingStatusBadge(QWidget):
    """Breathing LED beacon pill with subtle iridescent sheen."""

    def __init__(self, parent: Optional[QWidget] = None) -> None:
        super().__init__(parent)
        self.setFixedHeight(30)
        self.setMinimumWidth(165)
        self._text = "СВІТЛО Є"
        self._status = SlotStatus.UNKNOWN
        self._palette = TE01_PALETTE
        self._phase = 0.0
        self._anim_enabled = True

    def set_state(self, text: str, status: SlotStatus, palette: HardwarePalette) -> None:
        self._text = text
        self._status = status
        self._palette = palette
        fm = self.fontMetrics()
        self.setMinimumWidth(max(150, fm.horizontalAdvance(text) + 56))
        self.update()

    def set_phase(self, phase: float, enabled: bool) -> None:
        self._phase = phase
        self._anim_enabled = enabled
        self.update()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing, True)
        pal = self._palette
        c_main, c_alt, _ = _iridescent_colors(pal, self._status)
        pulse = (math.sin(self._phase * 3.0) + 1.0) * 0.5 if self._anim_enabled else 0.7

        rect = QRectF(1, 1, self.width() - 2, self.height() - 2)
        bg = QColor(c_main)
        bg.setAlpha(28 + int(18 * pulse))
        p.setBrush(bg)

        border = _blend(c_main, c_alt, pulse * 0.5)
        border.setAlpha(150 + int(85 * pulse))
        p.setPen(QPen(border, 1.2))
        p.drawRoundedRect(rect, 14, 14)

        # Moving specular sheen across badge
        if self._anim_enabled:
            sheen_x = ((self._phase * 0.35) % 1.8 - 0.4) * rect.width()
            sheen = QLinearGradient(sheen_x - 36, 0, sheen_x + 36, 0)
            s_col = QColor(255, 255, 255, 0)
            s_mid = QColor(255, 255, 255, 42)
            sheen.setColorAt(0.0, s_col)
            sheen.setColorAt(0.5, s_mid)
            sheen.setColorAt(1.0, s_col)
            p.setBrush(sheen)
            p.setPen(Qt.NoPen)
            p.drawRoundedRect(rect, 14, 14)

        # Breathing LED dot with halo
        cx = 16.0
        cy = rect.center().y()
        halo_r = 7.0 + pulse * 4.5
        halo = QRadialGradient(QPointF(cx, cy), halo_r)
        hc = QColor(c_main)
        hc.setAlpha(140)
        halo.setColorAt(0.0, hc)
        hc_zero = QColor(c_main)
        hc_zero.setAlpha(0)
        halo.setColorAt(1.0, hc_zero)
        p.setBrush(halo)
        p.setPen(Qt.NoPen)
        p.drawEllipse(QPointF(cx, cy), halo_r, halo_r)

        p.setBrush(c_main)
        p.drawEllipse(QPointF(cx, cy), 4.2, 4.2)

        # Label text
        p.setFont(QFont("Consolas", 11, QFont.Bold))
        p.setPen(c_main)
        text_rect = QRectF(28, 0, rect.width() - 36, self.height())
        p.drawText(text_rect, Qt.AlignLeft | Qt.AlignVCenter, self._text)


class ShimmerProgressBar(QWidget):
    """Animated iridescent progress bar with flowing sheen and glowing leading tip."""

    def __init__(self, parent: Optional[QWidget] = None) -> None:
        super().__init__(parent)
        self.setFixedHeight(10)
        self._value = 0.0  # 0.0 .. 1.0
        self._status = SlotStatus.UNKNOWN
        self._palette = TE01_PALETTE
        self._phase = 0.0
        self._anim_enabled = True

    def set_state(self, fraction: float, status: SlotStatus, palette: HardwarePalette) -> None:
        self._value = max(0.0, min(1.0, fraction))
        self._status = status
        self._palette = palette
        self.update()

    def set_phase(self, phase: float, enabled: bool) -> None:
        self._phase = phase
        self._anim_enabled = enabled
        self.update()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing, True)
        pal = self._palette
        w = max(1.0, float(self.width()))
        h = float(self.height())
        outer = QRectF(0.5, 0.5, w - 1.0, h - 1.0)

        p.setBrush(QColor(pal.recessed_bg))
        p.setPen(QPen(QColor(pal.border), 1))
        p.drawRoundedRect(outer, 4.5, 4.5)

        fill_w = max(0.0, (w - 2.0) * self._value)
        if fill_w <= 1.0:
            return

        c1, c2, c3 = _iridescent_colors(pal, self._status)
        fill_rect = QRectF(1.0, 1.0, fill_w, h - 2.0)
        grad = QLinearGradient(0, 0, max(fill_w, 40.0), 0)
        shift = (self._phase * 0.25) % 1.0 if self._anim_enabled else 0.0
        grad.setColorAt(0.0, _blend(c1, c3, (math.sin(shift * math.tau) + 1.0) * 0.25))
        grad.setColorAt(0.55, _blend(c1, c2, 0.55))
        grad.setColorAt(1.0, c1.lighter(115))
        p.setBrush(grad)
        p.setPen(Qt.NoPen)
        p.drawRoundedRect(fill_rect, 4.0, 4.0)

        # Travelling shimmer highlight inside filled bar
        if self._anim_enabled and fill_w > 18:
            sh_x = ((self._phase * 0.55) % 1.5 - 0.25) * fill_w
            sheen = QLinearGradient(sh_x - 28, 0, sh_x + 28, 0)
            sheen.setColorAt(0.0, QColor(255, 255, 255, 0))
            sheen.setColorAt(0.5, QColor(255, 255, 255, 115))
            sheen.setColorAt(1.0, QColor(255, 255, 255, 0))
            p.setClipRect(fill_rect)
            p.setBrush(sheen)
            p.drawRoundedRect(fill_rect, 4.0, 4.0)
            p.setClipping(False)

        # Bright leading-edge spark
        pulse = (math.sin(self._phase * 4.5) + 1.0) * 0.5 if self._anim_enabled else 0.6
        spark_x = 1.0 + fill_w
        spark_r = 5.0 + pulse * 3.0
        sg = QRadialGradient(QPointF(spark_x, h * 0.5), spark_r)
        sg.setColorAt(0.0, QColor(255, 255, 255, 210))
        c_edge = QColor(c1)
        c_edge.setAlpha(0)
        sg.setColorAt(1.0, c_edge)
        p.setBrush(sg)
        p.drawEllipse(QPointF(spark_x, h * 0.5), spark_r, spark_r)


class LedMatrixWidget(QWidget):
    """48-segment dual-row linear LED matrix with shimmer wave, glow & ripple refresh."""

    slot_hovered = Signal(int)

    def __init__(self, parent: Optional[QWidget] = None) -> None:
        super().__init__(parent)
        self.setMinimumSize(420, 154)
        self.setMouseTracking(True)
        self._slots: list[SlotStatus] = [SlotStatus.UNKNOWN] * 48
        self._current_slot: int = -1
        self._hover_slot: int = -1
        self._palette: HardwarePalette = TE01_PALETTE
        self._cell_rects: list[QRectF] = []
        self._phase = 0.0
        self._anim_enabled = True
        self._wave_progress = -1.0  # 0..1 when ripple wave is active

    def set_data(
        self,
        schedule: Optional[DailySchedule],
        current_slot: int,
        palette: HardwarePalette,
    ) -> None:
        arr = [SlotStatus.UNKNOWN] * 48
        if schedule:
            for s in schedule.slots:
                arr[s.slot_index] = s.status
        self._slots = arr
        self._current_slot = current_slot
        self._palette = palette
        self.update()

    def set_phase(self, phase: float, enabled: bool) -> None:
        self._phase = phase
        self._anim_enabled = enabled
        if self._wave_progress >= 0.0:
            self._wave_progress += 0.045
            if self._wave_progress > 1.35:
                self._wave_progress = -1.0
        self.update()

    def trigger_wave(self) -> None:
        self._wave_progress = 0.0

    def mouseMoveEvent(self, event) -> None:
        pos = event.position()
        found = -1
        for i, r in enumerate(self._cell_rects):
            if r.contains(pos):
                found = i
                break
        if found != self._hover_slot:
            self._hover_slot = found
            self.slot_hovered.emit(found)
            self.update()
        if found >= 0:
            sm = found * 30
            em = sm + 30
            txt = f"{sm // 60:02d}:{sm % 60:02d}–{em // 60:02d}:{em % 60:02d}  ·  {_slot_label_uk(self._slots[found])}"
            QToolTip.showText(event.globalPosition().toPoint(), txt, self)
        else:
            QToolTip.hideText()
        super().mouseMoveEvent(event)

    def leaveEvent(self, event) -> None:
        self._hover_slot = -1
        self.update()
        super().leaveEvent(event)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing, True)
        pal = self._palette

        outer = QRectF(1, 1, self.width() - 2, self.height() - 2)
        p.setBrush(QColor(pal.recessed_bg))
        p.setPen(QPen(QColor(pal.border), 1))
        p.drawRoundedRect(outer, 8, 8)

        pad_x = 14.0
        pad_top = 24.0
        row_h = 40.0
        row_gap = 26.0
        usable_w = max(100.0, self.width() - 2 * pad_x)
        gap = 3.0
        cell_w = (usable_w - 23 * gap) / 24.0

        self._cell_rects = [QRectF() for _ in range(48)]
        pulse = (math.sin(self._phase * 3.4) + 1.0) * 0.5 if self._anim_enabled else 0.5
        shimmer_pos = ((self._phase * 0.36) % 1.45 - 0.22) if self._anim_enabled else -10.0

        p.setFont(QFont("Consolas", 8))

        for row in range(2):
            y = pad_top + row * (row_h + row_gap)
            for h_idx in range(0, 13, 2):
                hour = row * 12 + h_idx
                tx = pad_x + min(23, h_idx * 2) * (cell_w + gap)
                if h_idx == 12:
                    tx = pad_x + usable_w - 18
                p.setPen(QColor(pal.text_muted))
                p.drawText(QRectF(tx, y - 16, 26, 14), Qt.AlignLeft | Qt.AlignVCenter, f"{hour:02d}")

            for col in range(24):
                idx = row * 24 + col
                x = pad_x + col * (cell_w + gap)
                base_rect = QRectF(x, y, cell_w, row_h)
                self._cell_rects[idx] = base_rect

                # Hover lift effect
                draw_rect = base_rect.adjusted(-0.8, -2.2, 0.8, 1.2) if idx == self._hover_slot else base_rect

                st = self._slots[idx]
                c = QColor(status_color(pal, st))

                # Subtle diagonal shimmer across ON slots
                sh_boost = 0.0
                if self._anim_enabled and st == SlotStatus.ON:
                    norm_x = (col / 23.0) * 0.85 + row * 0.15
                    dist = abs(norm_x - shimmer_pos)
                    if dist < 0.16:
                        sh_boost = (1.0 - dist / 0.16) * 0.72
                        c = _blend(c, QColor("#E8FFE0"), sh_boost * 0.55)

                # Refresh ripple wave boost (left-to-right across all 48 slots)
                wave_boost = 0.0
                if self._anim_enabled and self._wave_progress >= 0.0:
                    w_dist = abs((idx / 47.0) - self._wave_progress)
                    if w_dist < 0.14:
                        wave_boost = 1.0 - w_dist / 0.14
                        c = _blend(c, QColor("#FFFFFF"), wave_boost * 0.65)
                        draw_rect = draw_rect.adjusted(0, -wave_boost * 3.0, 0, wave_boost * 1.5)

                if st == SlotStatus.UNKNOWN:
                    c.setAlpha(60)
                elif idx == self._hover_slot:
                    c = c.lighter(118)
                else:
                    c.setAlpha(218 + int(sh_boost * 35))

                # Glowing halo behind current active slot
                if idx == self._current_slot:
                    glow_r = max(draw_rect.width(), draw_rect.height()) * (0.72 + pulse * 0.28)
                    glow = QRadialGradient(draw_rect.center(), glow_r)
                    gc = QColor(status_color(pal, st))
                    gc.setAlpha(125 + int(pulse * 75))
                    glow.setColorAt(0.0, gc)
                    gc_end = QColor(gc)
                    gc_end.setAlpha(0)
                    glow.setColorAt(1.0, gc_end)
                    p.setBrush(glow)
                    p.setPen(Qt.NoPen)
                    p.drawEllipse(draw_rect.center(), glow_r, glow_r)

                p.setBrush(c)
                if idx == self._current_slot:
                    p.setPen(QPen(QColor(pal.text_primary), 1.8 + pulse * 0.6))
                elif idx == self._hover_slot:
                    p.setPen(QPen(QColor(pal.text_primary), 1.2))
                else:
                    p.setPen(Qt.NoPen)
                p.drawRoundedRect(draw_rect, 3.2, 3.2)

                # Glossy top highlight for tactile LED look
                if st != SlotStatus.UNKNOWN:
                    cap = QRectF(draw_rect.left() + 1.0, draw_rect.top() + 1.0, max(1.0, draw_rect.width() - 2.0), draw_rect.height() * 0.28)
                    p.setBrush(QColor(255, 255, 255, 32 + int(sh_boost * 65)))
                    p.setPen(Qt.NoPen)
                    p.drawRoundedRect(cap, 2.0, 2.0)

                if idx == self._current_slot:
                    pip_s = 4.6 + pulse * 1.4
                    pip = QRectF(draw_rect.center().x() - pip_s / 2, draw_rect.top() + 3.5, pip_s, pip_s)
                    p.setBrush(QColor(pal.recessed_bg))
                    p.setPen(Qt.NoPen)
                    p.drawEllipse(pip)


class RadialChronoWidget(QWidget):
    """48-capsule 24-hour tactical chronograph radar with rotating sweep & ping beacon."""

    def __init__(self, parent: Optional[QWidget] = None) -> None:
        super().__init__(parent)
        self.setMinimumSize(240, 206)
        self.setMouseTracking(True)
        self._slots: list[SlotStatus] = [SlotStatus.UNKNOWN] * 48
        self._current_slot: int = -1
        self._now_min: int = 0
        self._palette: HardwarePalette = TE01_PALETTE
        self._center_title: str = "24H"
        self._center_sub: str = ""
        self._phase = 0.0
        self._anim_enabled = True

    def set_data(
        self,
        schedule: Optional[DailySchedule],
        current_slot: int,
        now_min: int,
        palette: HardwarePalette,
        center_title: str = "24H",
        center_sub: str = "",
    ) -> None:
        arr = [SlotStatus.UNKNOWN] * 48
        if schedule:
            for s in schedule.slots:
                arr[s.slot_index] = s.status
        self._slots = arr
        self._current_slot = current_slot
        self._now_min = now_min
        self._palette = palette
        self._center_title = center_title
        self._center_sub = center_sub
        self.update()

    def set_phase(self, phase: float, enabled: bool) -> None:
        self._phase = phase
        self._anim_enabled = enabled
        self.update()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing, True)
        pal = self._palette

        outer = QRectF(1, 1, self.width() - 2, self.height() - 2)
        p.setBrush(QColor(pal.recessed_bg))
        p.setPen(QPen(QColor(pal.border), 1))
        p.drawRoundedRect(outer, 8, 8)

        cx = self.width() / 2.0
        cy = self.height() / 2.0
        radius = min(self.width(), self.height()) * 0.37

        active_st = self._slots[self._current_slot] if 0 <= self._current_slot < 48 else SlotStatus.UNKNOWN
        c1, c2, c3 = _iridescent_colors(pal, active_st)

        # Rotating radar sweep beam (QConicalGradient)
        if self._anim_enabled:
            sweep_angle = (self._phase * 58.0) % 360.0
            con = QConicalGradient(QPointF(cx, cy), -sweep_angle)
            beam = QColor(c1)
            beam.setAlpha(68)
            fade = QColor(c1)
            fade.setAlpha(0)
            con.setColorAt(0.0, beam)
            con.setColorAt(0.18, fade)
            con.setColorAt(1.0, fade)
            p.setBrush(con)
            p.setPen(Qt.NoPen)
            p.drawEllipse(QPointF(cx, cy), radius * 1.02, radius * 1.02)

        # Subtle iridescent inner halo ring
        ring_r = radius * 0.70
        ring_grad = QConicalGradient(QPointF(cx, cy), (self._phase * 42.0) if self._anim_enabled else 0.0)
        rc1, rc2, rc3 = QColor(c1), QColor(c2), QColor(c3)
        rc1.setAlpha(155)
        rc2.setAlpha(115)
        rc3.setAlpha(140)
        ring_grad.setColorAt(0.0, rc1)
        ring_grad.setColorAt(0.5, rc2)
        ring_grad.setColorAt(1.0, rc1)
        p.setBrush(Qt.NoBrush)
        p.setPen(QPen(ring_grad, 1.8))
        p.drawEllipse(QPointF(cx, cy), ring_r, ring_r)

        # 48 radial capsules (slot 0 at top 12 o'clock = -90 deg)
        pulse = (math.sin(self._phase * 3.5) + 1.0) * 0.5 if self._anim_enabled else 0.6
        for i in range(48):
            angle_deg = -90.0 + (i / 48.0) * 360.0
            rad = math.radians(angle_deg)
            r_in = radius * 0.78
            r_out = radius * (1.05 if i == self._current_slot else 0.98)

            x1 = cx + math.cos(rad) * r_in
            y1 = cy + math.sin(rad) * r_in
            x2 = cx + math.cos(rad) * r_out
            y2 = cy + math.sin(rad) * r_out

            st = self._slots[i]
            c = QColor(status_color(pal, st))
            if st == SlotStatus.UNKNOWN:
                c.setAlpha(55)
            w = 5.2 if i == self._current_slot else 3.6
            p.setPen(QPen(c, w, Qt.SolidLine, Qt.RoundCap))
            p.drawLine(QPointF(x1, y1), QPointF(x2, y2))

            # Concentric ping beacon on active slot tip
            if i == self._current_slot:
                ping_t = (self._phase * 0.95) % 1.0 if self._anim_enabled else 0.35
                ping_r = 3.5 + ping_t * 11.0
                ping_c = QColor(c)
                ping_c.setAlpha(int((1.0 - ping_t) * 190))
                p.setBrush(Qt.NoBrush)
                p.setPen(QPen(ping_c, 1.6))
                p.drawEllipse(QPointF(x2, y2), ping_r, ping_r)

                p.setBrush(QColor(pal.text_primary))
                p.setPen(Qt.NoPen)
                p.drawEllipse(QPointF(x2, y2), 3.0 + pulse * 0.8, 3.0 + pulse * 0.8)

        # Cardinal hour labels
        p.setFont(QFont("Consolas", 8, QFont.Bold))
        p.setPen(QColor(pal.text_muted))
        for hour, deg in ((0, -90), (6, 0), (12, 90), (18, 180)):
            rad = math.radians(deg)
            lx = cx + math.cos(rad) * (radius * 1.19)
            ly = cy + math.sin(rad) * (radius * 1.19)
            p.drawText(QRectF(lx - 14, ly - 8, 28, 16), Qt.AlignCenter, f"{hour:02d}")

        # Center readout
        p.setFont(QFont("Consolas", 13, QFont.Bold))
        p.setPen(QColor(pal.text_primary))
        p.drawText(QRectF(cx - 58, cy - 20, 116, 22), Qt.AlignCenter, self._center_title)

        if self._center_sub:
            p.setFont(QFont("Segoe UI", 8, QFont.Bold))
            p.setPen(_blend(c1, c2, pulse * 0.45))
            p.drawText(QRectF(cx - 60, cy + 4, 120, 18), Qt.AlignCenter, self._center_sub)


class MiniBarWidget(QWidget):
    """Compact 48-segment bar for the All-12-Queues comparison table."""

    def __init__(self, parent: Optional[QWidget] = None) -> None:
        super().__init__(parent)
        self.setMinimumHeight(18)
        self.setMaximumHeight(20)
        self._slots: list[SlotStatus] = [SlotStatus.UNKNOWN] * 48
        self._current_slot: int = -1
        self._palette: HardwarePalette = TE01_PALETTE

    def set_data(
        self,
        schedule: Optional[DailySchedule],
        current_slot: int,
        palette: HardwarePalette,
    ) -> None:
        arr = [SlotStatus.UNKNOWN] * 48
        if schedule:
            for s in schedule.slots:
                arr[s.slot_index] = s.status
        self._slots = arr
        self._current_slot = current_slot
        self._palette = palette
        self.update()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing, False)
        pal = self._palette
        w = max(48.0, float(self.width()))
        gap = 1.0
        cw = (w - 47 * gap) / 48.0
        h = float(self.height())
        for i in range(48):
            x = i * (cw + gap)
            c = QColor(status_color(pal, self._slots[i]))
            if self._slots[i] == SlotStatus.UNKNOWN:
                c.setAlpha(55)
            p.fillRect(QRectF(x, 3, max(1.0, cw), h - 6), c)
            if i == self._current_slot:
                p.fillRect(QRectF(x, 0, max(1.8, cw), h), QColor(pal.text_primary))
