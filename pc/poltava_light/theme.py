from __future__ import annotations

from dataclasses import dataclass

from .models import HardwareThemeMode, SlotStatus


@dataclass(frozen=True)
class HardwarePalette:
    name: str
    chassis_bg: str
    panel_bg: str
    recessed_bg: str
    secondary_bg: str
    highlight_bg: str
    border: str
    text_primary: str
    text_secondary: str
    text_muted: str
    power_on: str
    power_off: str
    power_switching: str
    power_unknown: str
    accent_signal: str
    cta_bg: str
    cta_fg: str
    cta_lip: str


TE01_PALETTE = HardwarePalette(
    name="TE-01 Field",
    chassis_bg="#141412",
    panel_bg="#1E1E1B",
    recessed_bg="#0A0A09",
    secondary_bg="#262622",
    highlight_bg="#33332D",
    border="#34342E",
    text_primary="#F2EFE9",
    text_secondary="#A09D92",
    text_muted="#8B897E",
    power_on="#B8FF3B",
    power_off="#FF5A1F",
    power_switching="#FFB800",
    power_unknown="#858379",
    accent_signal="#FF5A1F",
    cta_bg="#F2EFE9",
    cta_fg="#141412",
    cta_lip="#8E8B80",
)

NTH24_PALETTE = HardwarePalette(
    name="NTH-24 OLED",
    chassis_bg="#000000",
    panel_bg="#0C0E12",
    recessed_bg="#050608",
    secondary_bg="#141820",
    highlight_bg="#1F2532",
    border="#1F2430",
    text_primary="#F4F6FA",
    text_secondary="#96A0B2",
    text_muted="#778399",
    power_on="#2EF29B",
    power_off="#FF3B30",
    power_switching="#FFB800",
    power_unknown="#687285",
    accent_signal="#FF3B30",
    cta_bg="#EFF3F8",
    cta_fg="#050608",
    cta_lip="#687285",
)


def get_palette(mode: HardwareThemeMode) -> HardwarePalette:
    return NTH24_PALETTE if mode == HardwareThemeMode.NTH24_OLED else TE01_PALETTE


def status_color(palette: HardwarePalette, status: SlotStatus) -> str:
    return {
        SlotStatus.ON: palette.power_on,
        SlotStatus.OFF: palette.power_off,
        SlotStatus.SWITCHING: palette.power_switching,
        SlotStatus.UNKNOWN: palette.power_unknown,
    }[status]


def status_title_uk(status: SlotStatus) -> str:
    return {
        SlotStatus.ON: "СВІТЛО Є",
        SlotStatus.OFF: "СВІТЛА НЕМАЄ",
        SlotStatus.SWITCHING: "ПЕРЕМИКАННЯ",
        SlotStatus.UNKNOWN: "НЕВІДОМО",
    }[status]


def build_stylesheet(p: HardwarePalette) -> str:
    return f"""
    QMainWindow, QDialog, QWidget#RootChassis {{
        background-color: {p.chassis_bg};
        color: {p.text_primary};
        font-family: "Segoe UI", "Inter", sans-serif;
    }}
    QWidget {{
        color: {p.text_primary};
        font-family: "Segoe UI", "Inter", sans-serif;
    }}
    QFrame#PanelCard {{
        background-color: {p.panel_bg};
        border: 1px solid {p.border};
        border-radius: 10px;
    }}
    QFrame#RecessedWell {{
        background-color: {p.recessed_bg};
        border: 1px solid {p.border};
        border-radius: 8px;
    }}
    QFrame#AlertBanner {{
        background-color: {p.secondary_bg};
        border: 1px solid {p.power_off};
        border-radius: 8px;
    }}
    QFrame#DiffBanner {{
        background-color: {p.secondary_bg};
        border: 1px solid {p.power_switching};
        border-radius: 8px;
    }}
    QPushButton {{
        background-color: {p.secondary_bg};
        color: {p.text_primary};
        border: 1px solid {p.border};
        border-radius: 7px;
        padding: 6px 12px;
        font-weight: 600;
        font-size: 12px;
    }}
    QPushButton:hover {{
        background-color: {p.highlight_bg};
        border-color: {p.text_muted};
    }}
    QPushButton:pressed {{
        background-color: {p.recessed_bg};
    }}
    QPushButton[active="true"] {{
        background-color: {p.highlight_bg};
        border: 1px solid {p.power_on};
        color: {p.power_on};
    }}
    QPushButton#KeycapCta {{
        background-color: {p.cta_bg};
        color: {p.cta_fg};
        border: 1px solid {p.cta_lip};
        border-bottom: 3px solid {p.cta_lip};
        border-radius: 8px;
        padding: 7px 14px;
        font-weight: 700;
    }}
    QPushButton#KeycapCta:hover {{
        background-color: {p.text_primary};
    }}
    QPushButton#KeycapCta:pressed {{
        border-bottom: 1px solid {p.cta_lip};
        padding-top: 9px;
    }}
    QComboBox, QLineEdit, QSpinBox {{
        background-color: {p.recessed_bg};
        color: {p.text_primary};
        border: 1px solid {p.border};
        border-radius: 6px;
        padding: 5px 10px;
        font-size: 12px;
    }}
    QComboBox QAbstractItemView {{
        background-color: {p.panel_bg};
        color: {p.text_primary};
        selection-background-color: {p.highlight_bg};
        border: 1px solid {p.border};
    }}
    QTabWidget::pane {{
        border: 1px solid {p.border};
        background-color: {p.panel_bg};
        border-radius: 10px;
        top: -1px;
    }}
    QTabBar::tab {{
        background-color: {p.secondary_bg};
        color: {p.text_secondary};
        border: 1px solid {p.border};
        padding: 8px 16px;
        margin-right: 4px;
        border-top-left-radius: 8px;
        border-top-right-radius: 8px;
        font-weight: 600;
        font-size: 12px;
    }}
    QTabBar::tab:selected {{
        background-color: {p.panel_bg};
        color: {p.power_on};
        border-bottom-color: {p.panel_bg};
    }}
    QScrollArea {{
        border: none;
        background-color: transparent;
    }}
    QScrollBar:vertical {{
        background: {p.recessed_bg};
        width: 8px;
        border-radius: 4px;
    }}
    QScrollBar::handle:vertical {{
        background: {p.border};
        border-radius: 4px;
        min-height: 24px;
    }}
    QCheckBox {{
        spacing: 8px;
        font-size: 12px;
    }}
    QCheckBox::indicator {{
        width: 16px;
        height: 16px;
        border-radius: 4px;
        border: 1px solid {p.border};
        background-color: {p.recessed_bg};
    }}
    QCheckBox::indicator:checked {{
        background-color: {p.power_on};
        border-color: {p.power_on};
    }}
    """
