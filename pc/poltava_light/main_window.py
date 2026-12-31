from __future__ import annotations

from datetime import datetime
from typing import Optional

from PySide6.QtCore import QEasingCurve, QObject, QPropertyAnimation, QThread, QTimer, Qt, Signal
from PySide6.QtGui import QAction, QColor, QFont, QIcon, QPainter, QPen, QPixmap
from PySide6.QtWidgets import (
    QApplication,
    QCheckBox,
    QComboBox,
    QFrame,
    QGraphicsOpacityEffect,
    QGridLayout,
    QHBoxLayout,
    QInputDialog,
    QLabel,
    QMainWindow,
    QMenu,
    QPushButton,
    QScrollArea,
    QSpinBox,
    QSystemTrayIcon,
    QTabWidget,
    QVBoxLayout,
    QWidget,
)

from .models import (
    CheckResult,
    CrossMidnightPhase,
    DailySchedule,
    HardwareThemeMode,
    HeroVisualizerMode,
    NotificationSettings,
    ScheduleDiff,
    SlotStatus,
    analyze_cross_midnight_phase,
    find_continuous_light_windows,
    format_abs_clock,
    format_duration,
    group_slots_into_blocks,
)
from .storage import ALL_POLTAVA_QUEUES, LOCATION_NAME_PRESETS, ScheduleRepository
from .theme import build_stylesheet, get_palette, status_color, status_title_uk
from .widgets import (
    AmbientGradientStrip,
    LedMatrixWidget,
    LivingStatusBadge,
    MiniBarWidget,
    RadialChronoWidget,
    ShimmerProgressBar,
)


def create_status_icon(hex_color: str) -> QIcon:
    pix = QPixmap(64, 64)
    pix.fill(Qt.transparent)
    p = QPainter(pix)
    p.setRenderHint(QPainter.Antialiasing, True)
    p.setBrush(QColor("#141412"))
    p.setPen(QPen(QColor(hex_color), 5))
    p.drawRoundedRect(4, 4, 56, 56, 14, 14)
    # Inner LED core
    p.setBrush(QColor(hex_color))
    p.setPen(Qt.NoPen)
    p.drawEllipse(20, 20, 24, 24)
    p.end()
    return QIcon(pix)


class _FetchWorker(QObject):
    finished = Signal(object, object, bool, str)  # result, diff, tomorrow_new, error_msg

    def __init__(self, repo: ScheduleRepository) -> None:
        super().__init__()
        self.repo = repo

    def run(self) -> None:
        try:
            res, diff, t_new = self.repo.refresh_from_network()
            self.finished.emit(res, diff, t_new, "")
        except Exception as exc:
            self.finished.emit(None, None, False, str(exc))


class MainWindow(QMainWindow):
    def __init__(self, repo: ScheduleRepository) -> None:
        super().__init__()
        self.repo = repo
        self._theme_mode = repo.get_theme_mode()
        self._viz_mode = repo.get_visualizer_mode()
        self._palette = get_palette(self._theme_mode)
        self._showing_tomorrow = False
        self._result: CheckResult = repo.get_cached_result()
        self._diff: Optional[ScheduleDiff] = repo.get_last_diff()
        self._error_text: str = ""
        self._is_fetching = False
        self._planner_min_minutes = 60
        self._planner_secondary_queue: str = ""
        self._last_reminded_key: str = ""
        self._last_emergency_notified_sig: str = ""
        self._force_quit = False
        self._anim_phase: float = 0.0
        self._cur_status: SlotStatus = SlotStatus.UNKNOWN
        self._fade_anim: Optional[QPropertyAnimation] = None

        self.setWindowTitle("Полтава Світло v4.0 — PC")
        self.resize(1020, 740)
        self.setMinimumSize(860, 640)
        self.setWindowIcon(create_status_icon(self._palette.power_on))

        self._build_ui()
        self._setup_tray()
        self._apply_theme()
        self._refresh_ui_from_state()

        # 1-second live countdown & reminder tick
        self._sec_timer = QTimer(self)
        self._sec_timer.timeout.connect(self._on_second_tick)
        self._sec_timer.start(1000)

        # ~30 FPS shimmer / glow animation timer (auto-paused when hidden or disabled)
        self._anim_timer = QTimer(self)
        self._anim_timer.timeout.connect(self._on_anim_tick)
        self._anim_timer.start(33)

        # Auto-refresh timer
        self._auto_timer = QTimer(self)
        self._auto_timer.timeout.connect(self.trigger_refresh)
        self._restart_auto_timer()

        # Initial network fetch right after window shows
        QTimer.singleShot(250, self.trigger_refresh)

    # ------------------------------------------------------------------
    # UI Construction
    # ------------------------------------------------------------------

    def _build_ui(self) -> None:
        root = QWidget()
        root.setObjectName("RootChassis")
        self.setCentralWidget(root)
        main_lay = QVBoxLayout(root)
        main_lay.setContentsMargins(14, 12, 14, 12)
        main_lay.setSpacing(10)

        # 0. Flowing iridescent top accent strip
        self.ambient_strip = AmbientGradientStrip()
        main_lay.addWidget(self.ambient_strip)

        # 1. Top Hardware Header Bar
        header = QFrame()
        header.setObjectName("PanelCard")
        h_lay = QHBoxLayout(header)
        h_lay.setContentsMargins(12, 8, 12, 8)
        h_lay.setSpacing(8)

        title_col = QVBoxLayout()
        title_col.setSpacing(1)
        self.lbl_brand = QLabel("POLTAVA LIGHT // v4.0 PC")
        self.lbl_brand.setFont(QFont("Consolas", 12, QFont.Bold))
        self.lbl_subtitle = QLabel("Моніторинг графіків ПОЕ · 12 черг · Живий таймер")
        self.lbl_subtitle.setStyleSheet("font-size: 11px;")
        title_col.addWidget(self.lbl_brand)
        title_col.addWidget(self.lbl_subtitle)
        h_lay.addLayout(title_col)
        h_lay.addStretch(1)

        # Pinned queues quick-switch bar
        self.pinned_lay = QHBoxLayout()
        self.pinned_lay.setSpacing(6)
        h_lay.addLayout(self.pinned_lay)

        self.cmb_queue = QComboBox()
        self.cmb_queue.setMinimumWidth(135)
        self.cmb_queue.currentIndexChanged.connect(self._on_queue_combo_changed)
        h_lay.addWidget(self.cmb_queue)

        self.btn_today = QPushButton("Сьогодні")
        self.btn_today.clicked.connect(lambda: self._set_day_mode(False))
        self.btn_tomorrow = QPushButton("Завтра")
        self.btn_tomorrow.clicked.connect(lambda: self._set_day_mode(True))
        h_lay.addWidget(self.btn_today)
        h_lay.addWidget(self.btn_tomorrow)

        self.btn_theme = QPushButton("TE-01")
        self.btn_theme.setToolTip("Перемкнути тему: TE-01 Field / NTH-24 OLED")
        self.btn_theme.clicked.connect(self._toggle_theme)
        h_lay.addWidget(self.btn_theme)

        self.btn_share = QPushButton("Копіювати")
        self.btn_share.setToolTip("Скопіювати графік у буфер обміну (для Telegram)")
        self.btn_share.clicked.connect(self._copy_share_text)
        h_lay.addWidget(self.btn_share)

        self.btn_refresh = QPushButton("Оновити")
        self.btn_refresh.setObjectName("KeycapCta")
        self.btn_refresh.clicked.connect(self.trigger_refresh)
        h_lay.addWidget(self.btn_refresh)

        main_lay.addWidget(header)

        # 2. Emergency / Diff / Error Banners
        self.banner_emergency = QFrame()
        self.banner_emergency.setObjectName("AlertBanner")
        be_lay = QHBoxLayout(self.banner_emergency)
        be_lay.setContentsMargins(12, 7, 12, 7)
        self.lbl_emergency = QLabel()
        self.lbl_emergency.setWordWrap(True)
        be_lay.addWidget(self.lbl_emergency)
        self.banner_emergency.hide()
        main_lay.addWidget(self.banner_emergency)

        self.banner_diff = QFrame()
        self.banner_diff.setObjectName("DiffBanner")
        bd_lay = QHBoxLayout(self.banner_diff)
        bd_lay.setContentsMargins(12, 7, 12, 7)
        self.lbl_diff = QLabel()
        self.lbl_diff.setWordWrap(True)
        btn_diff_close = QPushButton("OK")
        btn_diff_close.setFixedWidth(48)
        btn_diff_close.clicked.connect(self._dismiss_diff)
        bd_lay.addWidget(self.lbl_diff, 1)
        bd_lay.addWidget(btn_diff_close)
        self.banner_diff.hide()
        main_lay.addWidget(self.banner_diff)

        # 3. Hero Instrument Deck
        hero = QFrame()
        hero.setObjectName("PanelCard")
        hero_lay = QHBoxLayout(hero)
        hero_lay.setContentsMargins(14, 12, 14, 12)
        hero_lay.setSpacing(14)

        # Left column: status, live countdown, progress, stats
        left_col = QVBoxLayout()
        left_col.setSpacing(8)

        top_status_row = QHBoxLayout()
        self.status_badge = LivingStatusBadge()
        self.lbl_date_meta = QLabel("—")
        self.lbl_date_meta.setStyleSheet("font-size: 11px;")
        top_status_row.addWidget(self.status_badge)
        top_status_row.addStretch(1)
        top_status_row.addWidget(self.lbl_date_meta)
        left_col.addLayout(top_status_row)

        self.lbl_countdown = QLabel("--:--:--")
        self.lbl_countdown.setFont(QFont("Consolas", 30, QFont.Bold))
        left_col.addWidget(self.lbl_countdown)

        self.lbl_phase_sub = QLabel("Очікування даних...")
        self.lbl_phase_sub.setStyleSheet("font-size: 12px;")
        left_col.addWidget(self.lbl_phase_sub)

        self.phase_progress = ShimmerProgressBar()
        left_col.addWidget(self.phase_progress)

        self.lbl_dispatch = QLabel("")
        self.lbl_dispatch.setWordWrap(True)
        self.lbl_dispatch.setStyleSheet("font-size: 11px;")
        left_col.addWidget(self.lbl_dispatch)

        stats_row = QHBoxLayout()
        stats_row.setSpacing(8)
        self.lbl_stat_on = self._make_stat_chip("Зі світлом", "-- год")
        self.lbl_stat_off = self._make_stat_chip("Без світла", "-- год")
        self.lbl_stat_sw = self._make_stat_chip("Перемик.", "-- год")
        for w in (self.lbl_stat_on, self.lbl_stat_off, self.lbl_stat_sw):
            stats_row.addWidget(w)
        left_col.addLayout(stats_row)

        hero_lay.addLayout(left_col, 4)

        # Right column: Switchable LED Matrix / Radial Chronograph
        right_col = QVBoxLayout()
        right_col.setSpacing(6)

        viz_header = QHBoxLayout()
        self.lbl_viz_title = QLabel("48-СЕГМЕНТНА LED-МАТРИЦЯ (24 ГОД)")
        self.lbl_viz_title.setFont(QFont("Consolas", 10, QFont.Bold))
        self.btn_viz_mode = QPushButton("Радар 24H")
        self.btn_viz_mode.clicked.connect(self._toggle_visualizer)
        viz_header.addWidget(self.lbl_viz_title)
        viz_header.addStretch(1)
        viz_header.addWidget(self.btn_viz_mode)
        right_col.addLayout(viz_header)

        self.led_matrix = LedMatrixWidget()
        self.radial_chrono = RadialChronoWidget()
        right_col.addWidget(self.led_matrix)
        right_col.addWidget(self.radial_chrono)

        hero_lay.addLayout(right_col, 5)
        main_lay.addWidget(hero)

        # 4. Tabs: Schedule / Planner / All 12 Queues / Emergencies & Settings
        self.tabs = QTabWidget()
        self.tab_schedule = self._build_schedule_tab()
        self.tab_planner = self._build_planner_tab()
        self.tab_queues = self._build_queues_tab()
        self.tab_settings = self._build_settings_tab()

        self.tabs.addTab(self.tab_schedule, "Графік (блоки)")
        self.tabs.addTab(self.tab_planner, "Планувальник приладів")
        self.tabs.addTab(self.tab_queues, "Усі 12 черг")
        self.tabs.addTab(self.tab_settings, "Аварійні та Налаштування")
        self.tabs.currentChanged.connect(self._animate_tab_fade)
        main_lay.addWidget(self.tabs, 1)

        # 5. Footer status line
        footer = QHBoxLayout()
        self.lbl_footer_sync = QLabel("Остання перевірка: —")
        self.lbl_footer_sync.setStyleSheet("font-size: 11px;")
        self.lbl_footer_poe = QLabel("")
        self.lbl_footer_poe.setStyleSheet("font-size: 11px;")
        footer.addWidget(self.lbl_footer_sync)
        footer.addStretch(1)
        footer.addWidget(self.lbl_footer_poe)
        main_lay.addLayout(footer)

    def _make_stat_chip(self, title: str, val: str) -> QFrame:
        box = QFrame()
        box.setObjectName("RecessedWell")
        lay = QVBoxLayout(box)
        lay.setContentsMargins(8, 5, 8, 5)
        lay.setSpacing(1)
        t = QLabel(title)
        t.setStyleSheet("font-size: 10px;")
        v = QLabel(val)
        v.setFont(QFont("Consolas", 12, QFont.Bold))
        lay.addWidget(t)
        lay.addWidget(v)
        box._value_label = v  # type: ignore[attr-defined]
        box._title_label = t  # type: ignore[attr-defined]
        return box

    def _build_schedule_tab(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(10, 10, 10, 10)
        lay.setSpacing(8)

        self.lbl_longest_window = QLabel("")
        self.lbl_longest_window.setStyleSheet("font-size: 12px; font-weight: 600;")
        lay.addWidget(self.lbl_longest_window)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        self.blocks_container = QWidget()
        self.blocks_grid = QGridLayout(self.blocks_container)
        self.blocks_grid.setContentsMargins(0, 0, 4, 0)
        self.blocks_grid.setSpacing(8)
        scroll.setWidget(self.blocks_container)
        lay.addWidget(scroll, 1)
        return w

    def _build_planner_tab(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(10, 10, 10, 10)
        lay.setSpacing(10)

        ctrl = QHBoxLayout()
        ctrl.addWidget(QLabel("Тривалість роботи приладу:"))
        for mins, label in [(30, "30 хв"), (60, "1 год"), (90, "1.5 год"), (120, "2 год"), (180, "3 год"), (240, "4 год")]:
            btn = QPushButton(label)
            btn.setProperty("dur_mins", mins)
            btn.clicked.connect(lambda _=False, m=mins: self._set_planner_duration(m))
            ctrl.addWidget(btn)
        ctrl.addStretch(1)
        ctrl.addWidget(QLabel("Перетин з 2-ю чергою:"))
        self.cmb_planner_q2 = QComboBox()
        self.cmb_planner_q2.addItem("Лише обрана черга", "")
        for q in ALL_POLTAVA_QUEUES:
            self.cmb_planner_q2.addItem(f"Черга {q}", q)
        self.cmb_planner_q2.currentIndexChanged.connect(self._on_planner_q2_changed)
        ctrl.addWidget(self.cmb_planner_q2)
        lay.addLayout(ctrl)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        self.planner_container = QWidget()
        self.planner_lay = QVBoxLayout(self.planner_container)
        self.planner_lay.setContentsMargins(0, 0, 4, 0)
        self.planner_lay.setSpacing(6)
        scroll.setWidget(self.planner_container)
        lay.addWidget(scroll, 1)
        return w

    def _build_queues_tab(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(10, 10, 10, 10)
        lay.setSpacing(8)

        hint = QLabel("Натисніть на чергу, щоб переключитися. Можна закріпити до 4 локацій (Дім, Робота, Батьки) та перейменувати.")
        hint.setStyleSheet("font-size: 11px;")
        lay.addWidget(hint)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        self.queues_container = QWidget()
        self.queues_lay = QVBoxLayout(self.queues_container)
        self.queues_lay.setContentsMargins(0, 0, 4, 0)
        self.queues_lay.setSpacing(6)
        scroll.setWidget(self.queues_container)
        lay.addWidget(scroll, 1)
        return w

    def _build_settings_tab(self) -> QWidget:
        w = QWidget()
        lay = QHBoxLayout(w)
        lay.setContentsMargins(10, 10, 10, 10)
        lay.setSpacing(12)

        # Left: Emergency events list
        emg_box = QFrame()
        emg_box.setObjectName("RecessedWell")
        emg_lay = QVBoxLayout(emg_box)
        emg_lay.setContentsMargins(10, 10, 10, 10)
        lbl_e = QLabel("АВАРІЙНІ ПОДІЇ (ГАВ / СГАВ / ГОП)")
        lbl_e.setFont(QFont("Consolas", 11, QFont.Bold))
        emg_lay.addWidget(lbl_e)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        self.emg_container = QWidget()
        self.emg_list_lay = QVBoxLayout(self.emg_container)
        self.emg_list_lay.setContentsMargins(0, 0, 4, 0)
        self.emg_list_lay.setSpacing(6)
        scroll.setWidget(self.emg_container)
        emg_lay.addWidget(scroll, 1)
        lay.addWidget(emg_box, 1)

        # Right: PC Notification & Tray Settings
        set_box = QFrame()
        set_box.setObjectName("RecessedWell")
        set_lay = QVBoxLayout(set_box)
        set_lay.setContentsMargins(12, 10, 12, 10)
        set_lay.setSpacing(8)
        lbl_s = QLabel("СПОВІЩЕННЯ ТА РОБОТА НА ПК")
        lbl_s.setFont(QFont("Consolas", 11, QFont.Bold))
        set_lay.addWidget(lbl_s)

        s = self.repo.get_notification_settings()
        self.chk_notif_enabled = QCheckBox("Увімкнути сповіщення Windows (у треї)")
        self.chk_notif_enabled.setChecked(s.enabled)
        self.chk_notif_emg = QCheckBox("Аварійні відключення (ГАВ / СГАВ)")
        self.chk_notif_emg.setChecked(s.emergency_enabled)
        self.chk_notif_change = QCheckBox("Зміни у графіку на сьогодні")
        self.chk_notif_change.setChecked(s.schedule_change_enabled)
        self.chk_notif_tomorrow = QCheckBox("Публікація графіка на завтра")
        self.chk_notif_tomorrow.setChecked(s.tomorrow_published_enabled)
        self.chk_notif_rem = QCheckBox("Нагадування перед відключенням")
        self.chk_notif_rem.setChecked(s.reminder_enabled)
        self.chk_notif_rest = QCheckBox("Нагадування перед увімкненням світла")
        self.chk_notif_rest.setChecked(s.power_restored_reminder_enabled)
        self.chk_notif_quiet = QCheckBox("Тихі години (23:00 – 07:00)")
        self.chk_notif_quiet.setChecked(s.quiet_hours_enabled)
        self.chk_tray_close = QCheckBox("Згортати в трей при закритті вікна (X)")
        self.chk_tray_close.setChecked(s.minimize_to_tray_on_close)
        self.chk_animations = QCheckBox("Плавні анімації та переливання")
        self.chk_animations.setChecked(s.animations_enabled)

        for chk in (
            self.chk_notif_enabled,
            self.chk_notif_emg,
            self.chk_notif_change,
            self.chk_notif_tomorrow,
            self.chk_notif_rem,
            self.chk_notif_rest,
            self.chk_notif_quiet,
            self.chk_tray_close,
            self.chk_animations,
        ):
            chk.stateChanged.connect(self._save_settings_from_ui)
            set_lay.addWidget(chk)

        row_lead = QHBoxLayout()
        row_lead.addWidget(QLabel("Попереджати за (хв):"))
        self.cmb_lead = QComboBox()
        for m in (10, 15, 30):
            self.cmb_lead.addItem(f"{m} хв", m)
        idx_lead = self.cmb_lead.findData(s.reminder_lead_minutes)
        if idx_lead >= 0:
            self.cmb_lead.setCurrentIndex(idx_lead)
        self.cmb_lead.currentIndexChanged.connect(self._save_settings_from_ui)
        row_lead.addWidget(self.cmb_lead)
        row_lead.addStretch(1)
        set_lay.addLayout(row_lead)

        row_auto = QHBoxLayout()
        row_auto.addWidget(QLabel("Автооновлення (хв):"))
        self.spn_auto = QSpinBox()
        self.spn_auto.setRange(1, 60)
        self.spn_auto.setValue(s.auto_refresh_minutes)
        self.spn_auto.valueChanged.connect(self._save_settings_from_ui)
        row_auto.addWidget(self.spn_auto)
        row_auto.addStretch(1)
        set_lay.addLayout(row_auto)

        set_lay.addStretch(1)
        lay.addWidget(set_box, 1)
        return w

    # ------------------------------------------------------------------
    # System Tray
    # ------------------------------------------------------------------

    def _setup_tray(self) -> None:
        self.tray = QSystemTrayIcon(create_status_icon(self._palette.power_on), self)
        menu = QMenu()
        act_open = QAction("Відкрити Полтава Світло", self)
        act_open.triggered.connect(self._show_from_tray)
        act_refresh = QAction("Оновити зараз", self)
        act_refresh.triggered.connect(self.trigger_refresh)
        act_quit = QAction("Вихід", self)
        act_quit.triggered.connect(self._quit_app)
        menu.addAction(act_open)
        menu.addAction(act_refresh)
        menu.addSeparator()
        menu.addAction(act_quit)
        self.tray.setContextMenu(menu)
        self.tray.activated.connect(self._on_tray_activated)
        self.tray.show()

    def _on_tray_activated(self, reason) -> None:
        if reason in (QSystemTrayIcon.Trigger, QSystemTrayIcon.DoubleClick):
            if self.isVisible() and not self.isMinimized():
                self.hide()
            else:
                self._show_from_tray()

    def _show_from_tray(self) -> None:
        self.showNormal()
        self.activateWindow()
        self.raise_()

    def _quit_app(self) -> None:
        self._force_quit = True
        self.tray.hide()
        QApplication.quit()

    def closeEvent(self, event) -> None:
        if not self._force_quit and self.repo.get_notification_settings().minimize_to_tray_on_close:
            event.ignore()
            self.hide()
            return
        self.tray.hide()
        super().closeEvent(event)

    def _notify(self, title: str, message: str, critical: bool = False) -> None:
        s = self.repo.get_notification_settings()
        if not s.enabled:
            return
        if s.quiet_hours_enabled and not critical:
            h = datetime.now().hour
            if h >= 23 or h < 7:
                return
        icon = QSystemTrayIcon.Warning if critical else QSystemTrayIcon.Information
        self.tray.showMessage(title, message, icon, 7000)

    # ------------------------------------------------------------------
    # Theme & Controls Actions
    # ------------------------------------------------------------------

    def _apply_theme(self) -> None:
        self._palette = get_palette(self._theme_mode)
        self.setStyleSheet(build_stylesheet(self._palette))
        self.btn_theme.setText("TE-01" if self._theme_mode == HardwareThemeMode.TE01_FIELD else "NTH-24")
        self.lbl_subtitle.setStyleSheet(f"color: {self._palette.text_secondary}; font-size: 11px;")
        self.lbl_date_meta.setStyleSheet(f"color: {self._palette.text_secondary}; font-size: 11px;")
        self.lbl_footer_sync.setStyleSheet(f"color: {self._palette.text_muted}; font-size: 11px;")
        self.lbl_footer_poe.setStyleSheet(f"color: {self._palette.text_muted}; font-size: 11px;")
        self.lbl_dispatch.setStyleSheet(f"color: {self._palette.text_secondary}; font-size: 11px;")

    def _toggle_theme(self) -> None:
        self._theme_mode = (
            HardwareThemeMode.NTH24_OLED
            if self._theme_mode == HardwareThemeMode.TE01_FIELD
            else HardwareThemeMode.TE01_FIELD
        )
        self.repo.set_theme_mode(self._theme_mode)
        self._apply_theme()
        self._refresh_ui_from_state()

    def _toggle_visualizer(self) -> None:
        self._viz_mode = (
            HeroVisualizerMode.RADIAL_CHRONO
            if self._viz_mode == HeroVisualizerMode.LED_MATRIX
            else HeroVisualizerMode.LED_MATRIX
        )
        self.repo.set_visualizer_mode(self._viz_mode)
        self._refresh_ui_from_state()

    def _set_day_mode(self, tomorrow: bool) -> None:
        self._showing_tomorrow = tomorrow
        self._refresh_ui_from_state()
        if self.repo.get_notification_settings().animations_enabled:
            self.led_matrix.trigger_wave()

    def _on_queue_combo_changed(self, idx: int) -> None:
        q = self.cmb_queue.itemData(idx)
        if q and q != self.repo.get_selected_queue():
            self.repo.set_selected_queue(q)
            self._result = self.repo.get_cached_result(q)
            self._diff = None
            self._refresh_ui_from_state()

    def _select_queue(self, q: str) -> None:
        self.repo.set_selected_queue(q)
        self._result = self.repo.get_cached_result(q)
        self._diff = None
        self._refresh_ui_from_state()

    def _dismiss_diff(self) -> None:
        self._diff = None
        self.repo.clear_last_diff()
        self.banner_diff.hide()

    def _set_planner_duration(self, mins: int) -> None:
        self._planner_min_minutes = mins
        self._rebuild_planner_tab()

    def _on_planner_q2_changed(self, idx: int) -> None:
        self._planner_secondary_queue = self.cmb_planner_q2.itemData(idx) or ""
        self._rebuild_planner_tab()

    def _save_settings_from_ui(self) -> None:
        new_s = NotificationSettings(
            enabled=self.chk_notif_enabled.isChecked(),
            emergency_enabled=self.chk_notif_emg.isChecked(),
            schedule_change_enabled=self.chk_notif_change.isChecked(),
            tomorrow_published_enabled=self.chk_notif_tomorrow.isChecked(),
            reminder_enabled=self.chk_notif_rem.isChecked(),
            power_restored_reminder_enabled=self.chk_notif_rest.isChecked(),
            reminder_lead_minutes=int(self.cmb_lead.currentData() or 15),
            quiet_hours_enabled=self.chk_notif_quiet.isChecked(),
            auto_refresh_minutes=int(self.spn_auto.value()),
            minimize_to_tray_on_close=self.chk_tray_close.isChecked(),
            animations_enabled=self.chk_animations.isChecked(),
        )
        self.repo.save_notification_settings(new_s)
        self._restart_auto_timer()
        self._on_anim_tick()

    def _restart_auto_timer(self) -> None:
        mins = max(1, self.repo.get_notification_settings().auto_refresh_minutes)
        self._auto_timer.start(mins * 60 * 1000)

    def _copy_share_text(self) -> None:
        sched = self._active_schedule()
        if not sched:
            return
        day_tag = "Завтра" if self._showing_tomorrow else "Сьогодні"
        txt = sched.to_share_text(self.repo.get_selected_queue_label(), day_tag)
        QApplication.clipboard().setText(txt)
        self.btn_share.setText("Скопійовано!")
        QTimer.singleShot(1800, lambda: self.btn_share.setText("Копіювати"))

    # ------------------------------------------------------------------
    # Network Refresh
    # ------------------------------------------------------------------

    def trigger_refresh(self) -> None:
        if self._is_fetching:
            return
        self._is_fetching = True
        self.btn_refresh.setEnabled(False)
        self.btn_refresh.setText("Оновлення...")

        self._thread = QThread(self)
        self._worker = _FetchWorker(self.repo)
        self._worker.moveToThread(self._thread)
        self._thread.started.connect(self._worker.run)
        self._worker.finished.connect(self._on_fetch_finished)
        self._worker.finished.connect(self._thread.quit)
        self._worker.finished.connect(self._worker.deleteLater)
        self._thread.finished.connect(self._thread.deleteLater)
        self._thread.start()

    def _on_fetch_finished(
        self,
        res: Optional[CheckResult],
        diff: Optional[ScheduleDiff],
        tomorrow_new: bool,
        error_msg: str,
    ) -> None:
        self._is_fetching = False
        self.btn_refresh.setEnabled(True)
        self.btn_refresh.setText("Оновити")

        if error_msg:
            self._error_text = error_msg
            self._refresh_ui_from_state()
            return

        self._error_text = ""
        if res is not None:
            self._result = res
        if diff is not None:
            self._diff = diff
            if self.repo.get_notification_settings().schedule_change_enabled:
                sign = "+" if diff.delta_light_minutes >= 0 else ""
                self._notify(
                    f"Зміни графіка ({diff.queue_number})",
                    f"{sign}{diff.delta_light_minutes} хв світла · " + "; ".join(diff.changed_ranges[:2]),
                )

        if tomorrow_new and self.repo.get_notification_settings().tomorrow_published_enabled:
            self._notify("Опубліковано графік на завтра", "Дані для всіх 12 черг вже доступні у програмі.")

        # Emergency notification check
        now = datetime.now()
        now_min = now.hour * 60 + now.minute
        active_emg = [e for e in self._result.emergencies if e.is_currently_active(now_min, now)]
        if active_emg and self.repo.get_notification_settings().emergency_enabled:
            sig = "|".join(f"{e.type_name}:{e.begin_hour}:{e.begin_minute}" for e in active_emg)
            if sig != self._last_emergency_notified_sig:
                self._last_emergency_notified_sig = sig
                first = active_emg[0]
                self._notify(
                    f"Увага: {first.type_name}!",
                    f"{first.reason_name or 'Аварійне відключення'} ({first.begin_hour:02d}:{first.begin_minute:02d}–{first.end_hour:02d}:{first.end_minute:02d})",
                    critical=True,
                )

        self._refresh_ui_from_state()
        if self.repo.get_notification_settings().animations_enabled:
            self.led_matrix.trigger_wave()

    # ------------------------------------------------------------------
    # State -> UI Sync
    # ------------------------------------------------------------------

    def _active_schedule(self) -> Optional[DailySchedule]:
        if self._showing_tomorrow:
            return self._result.tomorrow_schedule
        return self._result.schedule

    def _refresh_ui_from_state(self) -> None:
        pal = self._palette
        saved = self.repo.get_saved_queues()
        selected_q = self.repo.get_selected_queue()

        # Queue combo
        self.cmb_queue.blockSignals(True)
        self.cmb_queue.clear()
        for sq in saved:
            self.cmb_queue.addItem(sq.display_title, sq.queue_number)
        idx = self.cmb_queue.findData(selected_q)
        if idx >= 0:
            self.cmb_queue.setCurrentIndex(idx)
        self.cmb_queue.blockSignals(False)

        # Pinned pills
        while self.pinned_lay.count():
            item = self.pinned_lay.takeAt(0)
            if item.widget():
                item.widget().deleteLater()
        for sq in saved:
            if sq.is_pinned:
                btn = QPushButton(sq.short_pill_title)
                btn.setProperty("active", "true" if sq.queue_number == selected_q else "false")
                btn.style().unpolish(btn)
                btn.style().polish(btn)
                btn.clicked.connect(lambda _=False, qn=sq.queue_number: self._select_queue(qn))
                self.pinned_lay.addWidget(btn)

        # Day toggle buttons
        has_tomorrow = self._result.tomorrow_schedule is not None and bool(self._result.tomorrow_schedule.slots)
        self.btn_tomorrow.setEnabled(has_tomorrow)
        if self._showing_tomorrow and not has_tomorrow:
            self._showing_tomorrow = False
        self.btn_today.setProperty("active", "false" if self._showing_tomorrow else "true")
        self.btn_tomorrow.setProperty("active", "true" if self._showing_tomorrow else "false")
        for b in (self.btn_today, self.btn_tomorrow):
            b.style().unpolish(b)
            b.style().polish(b)

        # Banners
        now = datetime.now()
        now_min = now.hour * 60 + now.minute
        active_emg = [e for e in self._result.emergencies if e.is_currently_active(now_min, now)]
        if active_emg:
            e0 = active_emg[0]
            self.lbl_emergency.setText(
                f"АВАРІЙНИЙ РЕЖИМ ({e0.type_name}): {e0.begin_hour:02d}:{e0.begin_minute:02d}–"
                f"{e0.end_hour:02d}:{e0.end_minute:02d} · {e0.reason_name} {e0.note}".strip()
            )
            self.banner_emergency.show()
        elif self._error_text:
            self.lbl_emergency.setText(f"Помилка оновлення: {self._error_text}")
            self.banner_emergency.show()
        else:
            self.banner_emergency.hide()

        if self._diff and self._diff.queue_number == selected_q:
            sign = "+" if self._diff.delta_light_minutes >= 0 else ""
            self.lbl_diff.setText(
                f"Графік оновлено о {self._diff.detected_at} ({sign}{self._diff.delta_light_minutes} хв світла): "
                + " · ".join(self._diff.changed_ranges)
            )
            self.banner_diff.show()
        else:
            self.banner_diff.hide()

        # Hero & Visualizer
        sched = self._active_schedule()
        if sched:
            self.lbl_date_meta.setText(sched.date or ("Завтра" if self._showing_tomorrow else "Сьогодні"))
            stats = sched.calculate_stats()
            self.lbl_stat_on._value_label.setText(f"{stats.hours_on:.1f} год")  # type: ignore[attr-defined]
            self.lbl_stat_off._value_label.setText(f"{stats.hours_off:.1f} год")  # type: ignore[attr-defined]
            self.lbl_stat_sw._value_label.setText(f"{stats.hours_switching:.1f} год")  # type: ignore[attr-defined]
            self.lbl_stat_on._value_label.setStyleSheet(f"color: {pal.power_on};")  # type: ignore[attr-defined]
            self.lbl_stat_off._value_label.setStyleSheet(f"color: {pal.power_off};")  # type: ignore[attr-defined]
            self.lbl_stat_sw._value_label.setStyleSheet(f"color: {pal.power_switching};")  # type: ignore[attr-defined]

            if sched.dispatch_spans:
                spans_txt = "  |  ".join(f"{sp.formatted_range} → {sp.volume_label}" for sp in sched.dispatch_spans)
                self.lbl_dispatch.setText(f"Обсяг обмежень ПОЕ: {spans_txt}")
            else:
                self.lbl_dispatch.setText("")
            self.lbl_footer_poe.setText(f"Дані ПОЕ: {sched.poe_updated_at}" if sched.poe_updated_at else "")
        else:
            self.lbl_date_meta.setText("Немає даних")
            self.lbl_dispatch.setText("")

        # Visualizer switch
        is_led = self._viz_mode == HeroVisualizerMode.LED_MATRIX
        self.led_matrix.setVisible(is_led)
        self.radial_chrono.setVisible(not is_led)
        self.lbl_viz_title.setText(
            "48-СЕГМЕНТНА LED-МАТРИЦЯ (24 ГОД)" if is_led else "24H РАДІАЛЬНИЙ ХРОНОГРАФ"
        )
        self.btn_viz_mode.setText("Радар 24H" if is_led else "LED-матриця")

        last_chk = self.repo.get_last_check_time() or "—"
        self.lbl_footer_sync.setText(f"Остання перевірка: {last_chk}")

        self._on_second_tick()
        self._rebuild_schedule_tab()
        self._rebuild_planner_tab()
        self._rebuild_queues_tab()
        self._rebuild_emergencies_tab()

    def _on_second_tick(self) -> None:
        pal = self._palette
        now = datetime.now()
        now_min = now.hour * 60 + now.minute
        now_sec = now.second
        cur_slot = -1 if self._showing_tomorrow else (now_min // 30)

        today_sched = self._result.schedule
        tomorrow_sched = self._result.tomorrow_schedule
        active_sched = self._active_schedule()

        phase: Optional[CrossMidnightPhase] = analyze_cross_midnight_phase(today_sched, tomorrow_sched, now_min)

        if phase:
            self._cur_status = phase.status
            st_col = status_color(pal, phase.status)
            self.status_badge.set_state(status_title_uk(phase.status), phase.status, pal)
            self.ambient_strip.set_state(phase.status, pal)

            rem_s = phase.remaining_seconds(now_min, now_sec)
            hh = rem_s // 3600
            mm = (rem_s % 3600) // 60
            ss = rem_s % 60
            countdown_str = f"{hh:02d}:{mm:02d}:{ss:02d}"
            self.lbl_countdown.setText(countdown_str)
            self.lbl_countdown.setStyleSheet(f"color: {pal.text_primary};")

            end_str = phase.end_clock_formatted()
            tomorrow_hint = " (завтра)" if phase.wraps_into_tomorrow else ""
            if phase.next_status == SlotStatus.ON:
                next_lbl = f"Увімкнення о {end_str}{tomorrow_hint}"
            elif phase.next_status == SlotStatus.OFF:
                next_lbl = f"Вимкнення о {end_str}{tomorrow_hint}"
            elif phase.next_status == SlotStatus.SWITCHING:
                next_lbl = f"Перемикання о {end_str}{tomorrow_hint}"
            else:
                next_lbl = f"До {end_str}{tomorrow_hint}"
            self.lbl_phase_sub.setText(next_lbl)

            frac = phase.progress_fraction(now_min)
            self.phase_progress.set_state(frac, phase.status, pal)

            # Tray icon + tooltip
            self.tray.setIcon(create_status_icon(st_col))
            q_lbl = self.repo.get_selected_queue_label()
            self.tray.setToolTip(f"Полтава Світло ({q_lbl})\n{status_title_uk(phase.status)} · {countdown_str}\n{next_lbl}")

            # Reminder notification
            s = self.repo.get_notification_settings()
            rem_mins = phase.remaining_minutes(now_min)
            if s.enabled and rem_mins == s.reminder_lead_minutes and now_sec == 0:
                r_key = f"{now.strftime('%Y-%m-%d')}:{phase.true_end_abs_min}:{phase.next_status}"
                if r_key != self._last_reminded_key:
                    if phase.next_status == SlotStatus.OFF and s.reminder_enabled:
                        self._last_reminded_key = r_key
                        self._notify(
                            f"Через {rem_mins} хв вимкнення ({q_lbl})",
                            f"Відключення за графіком о {end_str}.",
                        )
                    elif phase.next_status == SlotStatus.ON and s.power_restored_reminder_enabled:
                        self._last_reminded_key = r_key
                        self._notify(
                            f"Через {rem_mins} хв увімкнення ({q_lbl})",
                            f"Світло має з'явитися о {end_str}.",
                        )
        else:
            self._cur_status = SlotStatus.UNKNOWN
            self.status_badge.set_state("НЕМАЄ ДАНИХ", SlotStatus.UNKNOWN, pal)
            self.ambient_strip.set_state(SlotStatus.UNKNOWN, pal)
            self.lbl_countdown.setText("--:--:--")
            self.lbl_phase_sub.setText("Натисніть «Оновити» для завантаження графіка")
            self.phase_progress.set_state(0.0, SlotStatus.UNKNOWN, pal)
            self.tray.setIcon(create_status_icon(pal.power_unknown))

        if self._viz_mode == HeroVisualizerMode.LED_MATRIX:
            self.led_matrix.set_data(active_sched, cur_slot, pal)
        else:
            c_title = self.lbl_countdown.text()
            c_sub = status_title_uk(phase.status) if phase else "24H"
            self.radial_chrono.set_data(active_sched, cur_slot, now_min, pal, c_title, c_sub)

    def _on_anim_tick(self) -> None:
        if not self.isVisible() or self.isMinimized():
            return
        enabled = self.repo.get_notification_settings().animations_enabled
        if enabled:
            self._anim_phase += 0.045
        self.ambient_strip.set_phase(self._anim_phase, enabled)
        self.status_badge.set_phase(self._anim_phase, enabled)
        self.phase_progress.set_phase(self._anim_phase, enabled)
        if self._viz_mode == HeroVisualizerMode.LED_MATRIX:
            self.led_matrix.set_phase(self._anim_phase, enabled)
        else:
            self.radial_chrono.set_phase(self._anim_phase, enabled)

    def _animate_tab_fade(self, idx: int) -> None:
        if not self.repo.get_notification_settings().animations_enabled:
            return
        page = self.tabs.widget(idx)
        if not page:
            return
        eff = QGraphicsOpacityEffect(page)
        page.setGraphicsEffect(eff)
        anim = QPropertyAnimation(eff, b"opacity", page)
        anim.setDuration(220)
        anim.setStartValue(0.35)
        anim.setEndValue(1.0)
        anim.setEasingCurve(QEasingCurve.OutCubic)
        anim.finished.connect(lambda: page.setGraphicsEffect(None))
        self._fade_anim = anim
        anim.start()

    # ------------------------------------------------------------------
    # Tab Builders
    # ------------------------------------------------------------------

    def _rebuild_schedule_tab(self) -> None:
        while self.blocks_grid.count():
            it = self.blocks_grid.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        sched = self._active_schedule()
        pal = self._palette
        if not sched or not sched.slots:
            self.lbl_longest_window.setText("Немає даних для відображення блоків.")
            return

        lw = sched.find_longest_light_window()
        if lw:
            self.lbl_longest_window.setText(
                f"Найдовше безперервне вікно зі світлом: "
                f"{lw.start_hour:02d}:{lw.start_minute:02d} – {lw.end_hour:02d}:{lw.end_minute:02d} "
                f"({format_duration(lw.duration_minutes)})"
            )
            self.lbl_longest_window.setStyleSheet(f"color: {pal.power_on}; font-size: 12px; font-weight: 600;")
        else:
            self.lbl_longest_window.setText("")

        blocks = group_slots_into_blocks(sched.slots)
        for idx, b in enumerate(blocks):
            card = QFrame()
            card.setObjectName("RecessedWell")
            clay = QHBoxLayout(card)
            clay.setContentsMargins(12, 8, 12, 8)
            dot = QLabel("●")
            col = status_color(pal, b.status)
            dot.setStyleSheet(f"color: {col}; font-size: 14px;")
            t_lbl = QLabel(f"{b.start_hour:02d}:{b.start_minute:02d} – {b.end_hour:02d}:{b.end_minute:02d}")
            t_lbl.setFont(QFont("Consolas", 12, QFont.Bold))
            s_lbl = QLabel(status_title_uk(b.status))
            s_lbl.setStyleSheet(f"color: {col}; font-weight: 600;")
            d_lbl = QLabel(format_duration(b.duration_minutes))
            d_lbl.setStyleSheet(f"color: {pal.text_secondary};")

            clay.addWidget(dot)
            clay.addWidget(t_lbl)
            clay.addWidget(s_lbl)
            clay.addStretch(1)
            clay.addWidget(d_lbl)
            self.blocks_grid.addWidget(card, idx // 2, idx % 2)

    def _rebuild_planner_tab(self) -> None:
        while self.planner_lay.count():
            it = self.planner_lay.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        pal = self._palette
        today_all = self.repo.get_all_cached_today()
        tomorrow_all = self.repo.get_all_cached_tomorrow()
        q1 = self.repo.get_selected_queue()
        q2 = self._planner_secondary_queue

        now = datetime.now()
        ref_min = -1 if self._showing_tomorrow else (now.hour * 60 + now.minute)
        p_today = tomorrow_all.get(q1) if self._showing_tomorrow else today_all.get(q1)
        p_tomorrow = None if self._showing_tomorrow else tomorrow_all.get(q1)
        s_today = (tomorrow_all.get(q2) if self._showing_tomorrow else today_all.get(q2)) if q2 else None
        s_tomorrow = (None if self._showing_tomorrow else tomorrow_all.get(q2)) if q2 else None

        windows = find_continuous_light_windows(
            primary_today=p_today,
            primary_tomorrow=p_tomorrow,
            ref_min=ref_min,
            min_duration_minutes=self._planner_min_minutes,
            secondary_today=s_today,
            secondary_tomorrow=s_tomorrow,
        )

        if not windows:
            lbl = QLabel(f"Немає вікон зі світлом тривалістю від {format_duration(self._planner_min_minutes)}.")
            lbl.setStyleSheet(f"color: {pal.text_secondary}; padding: 12px;")
            self.planner_lay.addWidget(lbl)
        else:
            for w in windows:
                card = QFrame()
                card.setObjectName("RecessedWell")
                row = QHBoxLayout(card)
                row.setContentsMargins(12, 8, 12, 8)
                t_str = f"{format_abs_clock(w.start_abs_min)} – {format_abs_clock(w.end_abs_min)}"
                if w.crosses_midnight:
                    t_str += " (через північ)"
                lbl_t = QLabel(t_str)
                lbl_t.setFont(QFont("Consolas", 12, QFont.Bold))
                lbl_t.setStyleSheet(f"color: {pal.power_on};")
                lbl_d = QLabel(f"Доступно: {format_duration(w.duration_minutes)}")
                row.addWidget(lbl_t)
                row.addStretch(1)
                row.addWidget(lbl_d)
                self.planner_lay.addWidget(card)
        self.planner_lay.addStretch(1)

    def _rebuild_queues_tab(self) -> None:
        while self.queues_lay.count():
            it = self.queues_lay.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        pal = self._palette
        saved = self.repo.get_saved_queues()
        selected_q = self.repo.get_selected_queue()
        all_scheds = self.repo.get_all_cached_tomorrow() if self._showing_tomorrow else self.repo.get_all_cached_today()
        now = datetime.now()
        cur_slot = -1 if self._showing_tomorrow else ((now.hour * 60 + now.minute) // 30)

        for sq in saved:
            card = QFrame()
            card.setObjectName("RecessedWell")
            if sq.queue_number == selected_q:
                card.setStyleSheet(f"QFrame#RecessedWell {{ border: 1px solid {pal.power_on}; }}")
            row = QHBoxLayout(card)
            row.setContentsMargins(10, 6, 10, 6)
            row.setSpacing(10)

            btn_sel = QPushButton(sq.display_title)
            btn_sel.setMinimumWidth(145)
            if sq.queue_number == selected_q:
                btn_sel.setProperty("active", "true")
            btn_sel.clicked.connect(lambda _=False, qn=sq.queue_number: self._select_queue(qn))
            row.addWidget(btn_sel)

            sched = all_scheds.get(sq.queue_number)
            bar = MiniBarWidget()
            bar.set_data(sched, cur_slot, pal)
            row.addWidget(bar, 1)

            if sched:
                st = sched.calculate_stats()
                lbl_st = QLabel(f"+{st.hours_on:.1f} / -{st.hours_off:.1f} год")
                lbl_st.setFont(QFont("Consolas", 10))
                lbl_st.setMinimumWidth(105)
                row.addWidget(lbl_st)

            btn_pin = QPushButton("★ Закріп." if sq.is_pinned else "☆ Закріп.")
            btn_pin.setFixedWidth(90)
            btn_pin.clicked.connect(lambda _=False, qn=sq.queue_number: self._toggle_pin(qn))
            row.addWidget(btn_pin)

            btn_ren = QPushButton("Назва")
            btn_ren.setFixedWidth(68)
            btn_ren.clicked.connect(lambda _=False, qn=sq.queue_number: self._rename_queue(qn))
            row.addWidget(btn_ren)

            self.queues_lay.addWidget(card)
        self.queues_lay.addStretch(1)

    def _toggle_pin(self, q: str) -> None:
        self.repo.toggle_pin_queue(q)
        self._refresh_ui_from_state()

    def _rename_queue(self, q: str) -> None:
        cur = self.repo.get_queue_custom_name(q)
        text, ok = QInputDialog.getText(
            self,
            f"Назва для черги {q}",
            f"Введіть назву (наприклад: {', '.join(LOCATION_NAME_PRESETS)}) або залиште порожнім:",
            text=cur,
        )
        if ok:
            self.repo.set_queue_custom_name(q, text)
            self._refresh_ui_from_state()

    def _rebuild_emergencies_tab(self) -> None:
        while self.emg_list_lay.count():
            it = self.emg_list_lay.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        pal = self._palette
        events = self._result.emergencies
        if not events:
            lbl = QLabel("Наразі аварійних подій (ГАВ/СГАВ/ГОП) не зафіксовано.")
            lbl.setStyleSheet(f"color: {pal.text_secondary};")
            self.emg_list_lay.addWidget(lbl)
        else:
            now = datetime.now()
            now_min = now.hour * 60 + now.minute
            for e in events[:20]:
                active = e.is_currently_active(now_min, now)
                card = QFrame()
                card.setObjectName("PanelCard")
                clay = QVBoxLayout(card)
                clay.setContentsMargins(8, 6, 8, 6)
                clay.setSpacing(2)
                head = QLabel(
                    f"{'🔴 АКТИВНО · ' if active else ''}{e.type_name} · {e.date} "
                    f"({e.begin_hour:02d}:{e.begin_minute:02d}–{e.end_hour:02d}:{e.end_minute:02d})"
                )
                head.setFont(QFont("Consolas", 10, QFont.Bold))
                if active:
                    head.setStyleSheet(f"color: {pal.power_off};")
                body = QLabel(f"{e.reason_name} {e.note}".strip() or "Без додаткового опису")
                body.setWordWrap(True)
                body.setStyleSheet(f"color: {pal.text_secondary}; font-size: 11px;")
                clay.addWidget(head)
                clay.addWidget(body)
                self.emg_list_lay.addWidget(card)
        self.emg_list_lay.addStretch(1)
