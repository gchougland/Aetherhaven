"""Entry point: python -m exhibit_editor.main [--port N] [--resources DIR] [--assets ZIP] [--seat-dump FILE]
[--packs DIR;DIR] [--no-browser]"""

from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

from . import browser, config
from .server import EditorServer, Lifecycle


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    p = argparse.ArgumentParser(prog="exhibit_editor", description="Aetherhaven Museum Exhibit Editor")
    p.add_argument("--port", type=int, default=0, help="port on 127.0.0.1 (default: a free one)")
    p.add_argument("--resources", type=Path, default=None, help="src/main/resources of the mod")
    p.add_argument("--assets", type=Path, default=None, help="the release Assets.zip")
    p.add_argument("--seat-dump", type=Path, default=None, help="museum_seats.jsonl written by the server")
    p.add_argument("--packs", default=None, help="read-only extra resource roots for Poses, separated by ;")
    p.add_argument("--no-browser", action="store_true", help="start the server only (agents and tests)")
    p.add_argument("--web", type=Path, default=None, help=argparse.SUPPRESS)
    p.add_argument("--config", type=Path, default=None, help=argparse.SUPPRESS)
    return p.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    a = parse_args(argv)
    resources = a.resources or config.default_resources()
    assets = a.assets or config.default_assets_zip()
    dump = a.seat_dump or config.default_seat_dump()
    packs = [Path(x) for x in a.packs.split(os.pathsep) if x.strip()] if a.packs else config.default_packs()
    web = a.web or (config.tool_dir() / "web")
    if not (Path(resources) / "Server" / "Aetherhaven" / "Museum").is_dir():
        print(f"error: no Server/Aetherhaven/Museum under {resources}", file=sys.stderr, flush=True)
        return 2
    life = Lifecycle("none" if a.no_browser else "process")
    srv = EditorServer(a.port, web, resources, assets, dump, packs, a.config, life)
    print(f"Museum Exhibit Editor on {srv.url}", flush=True)
    if srv.assets.zip_path is None:
        print(f"note: Assets.zip not found at {assets}; vanilla models show as grey boxes", flush=True)
    if not a.no_browser:
        proc, how = browser.open_window(srv.url)
        if proc is None:
            life.mode = "beacon"
        else:
            def gone(handed_off: bool) -> None:
                if handed_off:  # an instance already using the profile took the address: fall back to the page
                    life.mode = "beacon"
                else:
                    life.process_gone = True

            browser.watch_process(proc, gone)
        print(f"window: {how}", flush=True)
    srv.watch()
    try:
        srv.serve_forever(poll_interval=0.25)
    except KeyboardInterrupt:
        print("Museum Exhibit Editor stopping: Ctrl+C", flush=True)
    finally:
        srv.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
