from __future__ import annotations

import time
import requests


class PoeApiError(Exception):
    pass


class PoeApiService:
    BASE_URL = "https://www.poe.pl.ua"
    GPV_URL = f"{BASE_URL}/customs/dynamicgpv-info.php"
    EMERGENCY_URL = f"{BASE_URL}/customs/dynamic-unloading-info.php"

    USER_AGENT = (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    )

    def __init__(self) -> None:
        self._session = requests.Session()
        self._session.headers.update(
            {
                "User-Agent": self.USER_AGENT,
                "Accept-Language": "uk-UA,uk;q=0.9,en-US;q=0.8,en;q=0.7",
                "Cache-Control": "no-cache",
            }
        )

    def fetch_gpv_html(self) -> str:
        headers = {
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Upgrade-Insecure-Requests": "1",
        }
        last_err: Exception | None = None
        for attempt in range(2):
            try:
                resp = self._session.get(self.GPV_URL, headers=headers, timeout=10)
                if resp.status_code != 200:
                    raise PoeApiError(f"HTTP {resp.status_code}: {resp.reason}")
                text = resp.text
                if not text or not text.strip():
                    raise PoeApiError("Порожня відповідь від poe.pl.ua")
                return text
            except requests.exceptions.ConnectionError as exc:
                last_err = exc
                if attempt == 0:
                    time.sleep(0.45)
            except requests.exceptions.Timeout as exc:
                last_err = exc
                if attempt == 0:
                    time.sleep(0.45)
            except Exception as exc:
                last_err = exc
                break

        if isinstance(last_err, requests.exceptions.Timeout):
            raise PoeApiError("Час очікування poe.pl.ua вичерпано (вимкніть закордонний VPN)") from last_err
        if isinstance(last_err, requests.exceptions.ConnectionError):
            raise PoeApiError("Немає інтернету або сайт poe.pl.ua недоступний") from last_err
        raise PoeApiError(f"Помилка зв'язку з poe.pl.ua: {last_err}") from last_err

    def fetch_emergency_json(self) -> str:
        headers = {"Accept": "application/json, text/plain, */*"}
        try:
            resp = self._session.get(self.EMERGENCY_URL, headers=headers, timeout=9)
            if resp.status_code != 200:
                return "[]"
            return resp.text or "[]"
        except Exception:
            return "[]"
