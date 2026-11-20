"""Opens the editor in its own window: Edge in app mode, then Chrome, then the default browser.

The window gets its own profile folder outside the repo, so Edge starts a new browser process (one we can watch)
instead of handing the address to the owner's open Edge. Only a process started here is ever watched.
"""

from __future__ import annotations

import os
import subprocess
import time
import webbrowser
from pathlib import Path
from typing import Callable

EDGE_PATHS = [
    r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe",
    r"C:\Program Files\Microsoft\Edge\Application\msedge.exe",
]
CHROME_PATHS = [
    r"C:\Program Files\Google\Chrome\Application\chrome.exe",
    r"C:\Program Files (x86)\Google\Chrome\Application\chrome.exe",
]
HANDOFF_S = 3.0  # a browser that exits this fast handed the address to an instance already using the profile


def _app_path(exe: str) -> str | None:
    try:
        import winreg
    except ImportError:
        return None
    key = r"SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths" + "\\" + exe
    for hive in (winreg.HKEY_CURRENT_USER, winreg.HKEY_LOCAL_MACHINE):
        try:
            with winreg.OpenKey(hive, key) as k:
                v, _ = winreg.QueryValueEx(k, "")
                if v and Path(v.strip('"')).is_file():
                    return v.strip('"')
        except OSError:
            continue
    return None


def find_browser(exe: str, fixed: list[str]) -> str | None:
    return _app_path(exe) or next((p for p in fixed if Path(p).is_file()), None)


def profile_dir() -> Path:
    base = os.environ.get("LOCALAPPDATA") or str(Path.home() / "AppData" / "Local")
    return Path(base) / "Aetherhaven" / "museum-exhibit-editor" / "edge-profile"


def app_args(exe: str, url: str, profile: Path) -> list[str]:
    return [exe, f"--app={url}", f"--user-data-dir={profile}", "--no-first-run", "--no-default-browser-check",
            "--window-size=1500,950"]


def open_window(url: str, popen: Callable = subprocess.Popen, find: Callable = find_browser,
                fallback: Callable = webbrowser.open) -> tuple[object | None, str]:
    """Returns (process or None, how). how is 'edge', 'chrome' or 'default'."""
    profile = profile_dir()
    for name, exe, fixed in (("edge", "msedge.exe", EDGE_PATHS), ("chrome", "chrome.exe", CHROME_PATHS)):
        path = find(exe, fixed)
        if not path:
            continue
        try:
            profile.mkdir(parents=True, exist_ok=True)
            proc = popen(app_args(path, url, profile), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return proc, name
        except OSError:
            continue
    fallback(url)
    return None, "default"


def watch_process(proc, on_gone: Callable[[bool], None]) -> None:
    """Waits for the tracked browser in a thread; on_gone(handed_off) when it exits."""
    import threading

    started = time.monotonic()

    def run() -> None:
        proc.wait()
        on_gone(time.monotonic() - started < HANDOFF_S)

    threading.Thread(target=run, name="browser-watch", daemon=True).start()
