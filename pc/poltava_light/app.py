from __future__ import annotations

import sys

from PySide6.QtWidgets import QApplication

from .main_window import MainWindow
from .storage import ScheduleRepository


def main() -> int:
    app = QApplication(sys.argv)
    app.setApplicationName("Полтава Світло")
    app.setQuitOnLastWindowClosed(False)

    repo = ScheduleRepository()
    win = MainWindow(repo)
    win.show()
    return app.exec()


if __name__ == "__main__":
    raise SystemExit(main())
