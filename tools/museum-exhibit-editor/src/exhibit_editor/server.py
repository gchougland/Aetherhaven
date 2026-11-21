"""The local HTTP server: 127.0.0.1 only, a per-run token, the page's files, assets and the JSON interface (6.4)."""

from __future__ import annotations

import json
import secrets
import threading
import time
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, unquote, urlsplit

from .assets import Assets, safe_rel
from .catalog import POSES_MARKER, Catalog, poses_read
from .config import AppConfig
from .roomprefab import RoomPrefabs
from .writer import FIXTURES_REL, POSES_REL, SaveRefused, Writer

APP_NAME = "Aetherhaven Museum Exhibit Editor"
STATIC_TYPES = {
    ".html": "text/html; charset=utf-8",
    ".js": "text/javascript; charset=utf-8",
    ".mjs": "text/javascript; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".png": "image/png",
    ".json": "application/json; charset=utf-8",
    ".svg": "image/svg+xml",
}
ASSET_TYPES = {
    ".blockymodel": "application/json",
    ".blockyanim": "application/json",
    ".json": "application/json",
    ".png": "image/png",
}
MAX_BODY = 2 * 1024 * 1024
BYE_GRACE_S = 5.0
SILENCE_S = 600.0  # heartbeat silence ends the server only with no tracked browser, after 10 minutes


class Lifecycle:
    """When the server ends. Modes: 'none' (no window: runs until stopped), 'process' (a tracked browser pid), and
    'beacon' (a browser we could not track: bye + 5 s, or 10 minutes without a heartbeat)."""

    def __init__(self, mode: str = "none") -> None:
        self.mode = mode
        self.last_heartbeat: float | None = None
        self.bye_at: float | None = None
        self.process_gone = False
        self.reason: str | None = None
        self._lock = threading.Lock()

    def heartbeat(self) -> None:
        with self._lock:
            self.last_heartbeat = time.monotonic()
            self.bye_at = None

    def bye(self) -> None:
        with self._lock:
            self.bye_at = time.monotonic()

    def should_stop(self, now: float | None = None) -> str | None:
        now = time.monotonic() if now is None else now
        with self._lock:
            if self.mode == "none":
                return None
            if self.mode == "process" and self.process_gone:
                return "browser window closed"
            if self.bye_at is not None and now - self.bye_at >= BYE_GRACE_S:
                return "page gone (bye, no heartbeat within 5 s)"
            if self.mode == "beacon" and self.last_heartbeat is not None and now - self.last_heartbeat >= SILENCE_S:
                return "page silent for 10 minutes"
            return None


class EditorServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = False

    def __init__(self, port: int, web_root: Path, resources: Path, assets_zip: Path | None,
                 seat_dump: Path | None = None, packs: list[Path] | None = None, config_file: Path | None = None,
                 lifecycle: Lifecycle | None = None) -> None:
        super().__init__(("127.0.0.1", port), Handler)
        self.port = self.server_address[1]
        self.token = secrets.token_urlsafe(24)
        self.web_root = Path(web_root).resolve()
        self.resources = Path(resources).resolve()
        self.assets = Assets(self.resources, assets_zip, packs)
        self.catalog = Catalog(self.resources, self.assets, seat_dump, packs)
        self.writer = Writer(self.resources, self.catalog.item_ids)
        self.room_prefabs = RoomPrefabs(self.resources, self.assets)
        self.config_file = config_file
        self.lifecycle = lifecycle or Lifecycle("none")
        self.save_lock = threading.Lock()
        self.last_save: dict | None = None

    @property
    def url(self) -> str:
        return f"http://127.0.0.1:{self.port}/"

    def watch(self, interval: float = 0.5) -> threading.Thread:
        """Starts the thread that shuts the server down when the lifecycle says so."""

        def run() -> None:
            while True:
                reason = self.lifecycle.should_stop()
                if reason:
                    self.lifecycle.reason = reason
                    print(f"Museum Exhibit Editor stopping: {reason}", flush=True)
                    self.shutdown()
                    return
                time.sleep(interval)

        t = threading.Thread(target=run, name="lifecycle", daemon=True)
        t.start()
        return t

    def session(self) -> dict:
        return {
            "app": APP_NAME,
            "version": 1,
            "resources": str(self.resources),
            "assetsZip": str(self.assets.zip_path) if self.assets.zip_path else None,
            "posesRead": poses_read(self.resources),
            "posesMarker": POSES_MARKER,
            "seatDump": str(self.catalog.seat_dump) if self.catalog.seat_dump else None,
            "writable": [f"{FIXTURES_REL}/*.json (existing)", POSES_REL],
            "lastSave": self.last_save,
        }


class Handler(BaseHTTPRequestHandler):
    server: EditorServer
    protocol_version = "HTTP/1.1"
    server_version = "MuseumExhibitEditor/1"

    def log_message(self, format, *args) -> None:  # quiet: the console is for the start line and errors
        pass

    # ------------------------------------------------------------ guards

    def _host_ok(self) -> bool:
        port = self.server.port
        host = self.headers.get("Host", "")
        if host not in (f"127.0.0.1:{port}", f"localhost:{port}"):
            return False
        origin = self.headers.get("Origin")
        if origin is not None and origin not in (f"http://127.0.0.1:{port}", f"http://localhost:{port}"):
            return False
        return True

    def _send(self, status: int, body: bytes, ctype: str, cache: str = "no-store") -> None:
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", cache)
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def _json(self, status: int, obj) -> None:
        self._send(status, json.dumps(obj, ensure_ascii=False).encode("utf-8"), "application/json; charset=utf-8")

    def _body(self):
        n = int(self.headers.get("Content-Length") or 0)
        if n > MAX_BODY:
            raise ValueError("body too large")
        raw = self.rfile.read(n) if n else b""
        return json.loads(raw.decode("utf-8")) if raw.strip() else None

    # ------------------------------------------------------------ GET

    def do_HEAD(self) -> None:
        self.do_GET()

    def do_GET(self) -> None:
        if not self._host_ok():
            return self._json(403, {"error": "forbidden host or origin"})
        parts = urlsplit(self.path)
        path = parts.path
        try:
            if path == "/api/session":
                return self._json(200, self.server.session())
            if path == "/api/catalog":
                return self._json(200, self.server.catalog.build())
            if path == "/api/resolve":
                return self._resolve(parse_qs(parts.query))
            if path == "/api/roomprefab":
                q = parse_qs(parts.query)
                got = self.server.room_prefabs.get(q.get("room", [""])[0])
                if got is None:
                    return self._json(404, {"error": "unknown room"})
                return self._json(200, got)
            if path == "/api/config":
                return self._json(200, AppConfig.load(self.server.config_file).to_dict())
            if path.startswith("/api/"):
                return self._json(404, {"error": "not found", "path": path})
            if path.startswith("/asset/"):
                return self._asset(unquote(path[len("/asset/"):]))
            return self._static(unquote(path))
        except Exception as e:  # keep the server up; the page shows the message
            return self._json(500, {"error": f"{type(e).__name__}: {e}"})

    def _resolve(self, q: dict) -> None:
        a = self.server.assets
        if "item" in q:
            ident = q["item"][0]
            r = a.resolve_item(ident) if safe_rel(ident) == ident else None
        elif "model" in q:
            ident = q["model"][0]
            r = a.resolve_model(ident) if safe_rel(ident) == ident else None
        elif "block" in q:
            ident = q["block"][0]
            r = a.resolve_block(ident) if safe_rel(ident) == ident else None
        else:
            return self._json(400, {"error": "resolve takes item=, model= or block="})
        if r is None:
            return self._json(404, {"error": "unknown id", "id": ident})
        return self._json(200, r)

    def _asset(self, rel: str) -> None:
        rel2 = safe_rel(rel)
        ext = "." + rel.rsplit(".", 1)[-1].lower() if "." in rel else ""
        if rel2 is None or not rel2.startswith("Common/") or ext not in ASSET_TYPES:
            return self._json(404, {"error": "not found", "path": rel})
        got = self.server.assets.read(rel2)
        if got is None:
            return self._json(404, {"error": "not found", "path": rel})
        data, where = got
        self._send(200, data, ASSET_TYPES[ext], "max-age=3600" if where == "zip" else "no-store")

    def _static(self, path: str) -> None:
        rel = "index.html" if path in ("/", "") else path.lstrip("/")
        rel2 = safe_rel(rel)
        ext = "." + rel.rsplit(".", 1)[-1].lower() if "." in rel.rsplit("/", 1)[-1] else ""
        if rel2 is None or ext not in STATIC_TYPES:
            return self._json(404, {"error": "not found", "path": path})
        root = self.server.web_root
        p = (root / rel2).resolve()
        try:
            p.relative_to(root)
        except ValueError:
            return self._json(404, {"error": "not found", "path": path})
        if not p.is_file():
            return self._json(404, {"error": "not found", "path": path})
        data = p.read_bytes()
        if rel2 == "index.html":
            data = data.replace(b"{{TOKEN}}", self.server.token.encode("ascii"))
        self._send(200, data, STATIC_TYPES[ext])

    # ------------------------------------------------------------ POST

    def do_POST(self) -> None:
        if not self._host_ok():
            self.close_connection = True  # the body is not read: do not reuse the connection
            return self._json(403, {"ok": False, "error": "forbidden host or origin"})
        path = urlsplit(self.path).path
        if path == "/api/bye":
            # a sendBeacon cannot set headers: no token, and it only starts the grace period
            n = int(self.headers.get("Content-Length") or 0)
            if 0 < n <= MAX_BODY:
                self.rfile.read(n)
            self.server.lifecycle.bye()
            self.send_response(204)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        if not secrets.compare_digest(self.headers.get("X-Exhibit-Token", ""), self.server.token):
            self.close_connection = True
            return self._json(403, {"ok": False, "error": "missing or wrong X-Exhibit-Token"})
        try:
            body = self._body()
        except (ValueError, UnicodeDecodeError) as e:
            self.close_connection = True
            return self._json(400, {"ok": False, "errors": [{"index": -1, "message": f"bad JSON: {e}"}]})
        if path == "/api/heartbeat":
            self.server.lifecycle.heartbeat()
            return self._json(200, {"ok": True})
        if path == "/api/config":
            if not isinstance(body, dict):
                return self._json(400, {"ok": False, "errors": [{"index": -1, "message": "config is an object"}]})
            AppConfig.from_dict(body).save(self.server.config_file)
            return self._json(200, {"ok": True})
        if path == "/api/save":
            dry = isinstance(body, dict) and body.get("dryRun") is True
            with self.server.save_lock:
                try:
                    out = self.server.writer.save(body, dry_run=dry)
                except SaveRefused as e:
                    return self._json(e.status, e.payload)
                except Exception as e:
                    return self._json(500, {"ok": False, "errors": [{"index": -1, "message": f"{type(e).__name__}: {e}"}]})
                if not dry:
                    self.server.last_save = {"time": time.strftime("%H:%M:%S"),
                                             "files": [f["file"] for f in out["files"] if f.get("written")]}
                return self._json(200, out)
        return self._json(404, {"ok": False, "error": "not found", "path": path})
