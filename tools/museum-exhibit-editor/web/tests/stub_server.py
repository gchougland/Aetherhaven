"""Page builder's stand-in for the Python side (design 6.4), standard library only.

It serves the same addresses from the real files so the page can be built and proved before src/exhibit_editor
runs. It is NOT the tool's server: its writer is minimal (number tokens only, no key insertion) and it has no
browser launch. Run:  python -I web/tests/stub_server.py --port 15597 --resources <COPY of src/main/resources>
First stdout line: "Museum Exhibit Editor (stub) on http://127.0.0.1:<port>/".
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import secrets
import sys
import threading
import zipfile
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, unquote, urlparse

WEB = Path(__file__).resolve().parents[1]
MUSEUM_REL = Path("Server/Aetherhaven/Museum")
POSES_MARKER = "src/main/java/com/hexvane/aetherhaven/museum/MuseumPoses.java"
POSES_FILE = "Server/Aetherhaven/Museum/Poses/core.json"


def load_json_bytes(b: bytes):
    return json.loads(b.decode("utf-8-sig"))


class Assets:
    """Mod resources first, then Assets.zip (never extracted)."""

    def __init__(self, resources: Path, zip_path: Path | None):
        self.res = resources
        self.zip = zipfile.ZipFile(zip_path) if zip_path and zip_path.exists() else None
        self.zip_path = zip_path if self.zip else None
        self.zip_names = set(self.zip.namelist()) if self.zip else set()
        self.items: dict[str, tuple[str, str]] = {}
        self.models: dict[str, tuple[str, str]] = {}
        for rel, idx in (("Server/Item/Items/", self.items), ("Server/Models/", self.models)):
            for n in self.zip_names:
                if n.startswith(rel) and n.endswith(".json"):
                    idx.setdefault(n.rsplit("/", 1)[1][:-5], ("zip", n))
            base = resources / rel
            if base.exists():
                for p in base.rglob("*.json"):
                    idx[p.stem] = ("mod", p.relative_to(resources).as_posix())
        self.cache: dict[str, bytes | None] = {}
        self.lock = threading.Lock()
        self.names = self._names()

    def read(self, rel: str) -> bytes | None:
        with self.lock:
            if rel in self.cache:
                return self.cache[rel]
        p = self.res / rel
        data = None
        if p.is_file():
            data = p.read_bytes()
        elif rel in self.zip_names:
            with self.lock:
                data = self.zip.read(rel)
        with self.lock:
            self.cache[rel] = data
        return data

    def _names(self) -> dict[str, str]:
        names: dict[str, str] = {}
        def parse(text: str):
            for line in text.splitlines():
                m = re.match(r"\s*([^#=\s][^=]*?)\s*=\s*(.*)$", line)
                if m and m.group(1).startswith("items.") and m.group(1).endswith(".name"):
                    names.setdefault(m.group(1)[6:-5], m.group(2).strip())
        lang = self.res / "Server/Languages/en-US"
        if lang.exists():
            for p in sorted(lang.glob("*.lang")):
                parse(p.read_text("utf-8-sig", errors="replace"))
        for n in ("Server/Languages/en-US/server.lang",):
            if n in self.zip_names:
                parse(self.zip.read(n).decode("utf-8-sig", errors="replace"))
        return names

    def merged(self, index: dict, ident: str):
        chain, seen, out = [], set(), {}
        cur = ident
        while cur and cur not in seen and cur in index:
            seen.add(cur)
            root, rel = index[cur]
            d = load_json_bytes(self.read(rel))
            chain.append((cur, d))
            cur = d.get("Parent") if isinstance(d.get("Parent"), str) else None
        def merge(a, b):  # b over a, nested objects field by field
            r = dict(a)
            for k, v in b.items():
                r[k] = merge(r[k], v) if isinstance(v, dict) and isinstance(r.get(k), dict) else v
            return r
        for _, d in reversed(chain):
            out = merge(out, d)
        return out, [c[0] for c in chain]

    @staticmethod
    def common(p):
        if not isinstance(p, str) or not p:
            return None
        p = p.replace("\\", "/")
        return p if p.startswith("Common/") else "Common/" + p

    @staticmethod
    def tex_of(v):
        if isinstance(v, list) and v:
            v = v[0]
        if isinstance(v, dict):
            v = v.get("Texture")
        return v if isinstance(v, str) else None

    def resolve_item(self, ident: str):
        if ident not in self.items:
            return None
        d, parents = self.merged(self.items, ident)
        bt = d.get("BlockType") if isinstance(d.get("BlockType"), dict) else None
        block = None
        if bt:
            cm = bt.get("CustomModel")
            faces = None
            texs = bt.get("Textures")
            if not cm and isinstance(texs, list) and texs and isinstance(texs[0], dict):
                t = texs[0]
                def pickf(*keys):
                    for k in keys:
                        if isinstance(t.get(k), str):
                            return self.common(t[k])
                    return None
                faces = {"top": pickf("Up", "Top", "UpDown", "All"), "bottom": pickf("Down", "Bottom", "UpDown", "All"),
                         "north": pickf("North", "Sides", "All"), "south": pickf("South", "Sides", "All"),
                         "east": pickf("East", "Sides", "All"), "west": pickf("West", "Sides", "All")}
            block = {"model": self.common(cm), "texture": self.common(self.tex_of(bt.get("CustomModelTexture"))),
                     "modelScale": bt.get("CustomModelScale") or 1, "cube": not cm, "faces": faces}
        icon = self.common(d.get("Icon"))
        return {"id": ident, "name": self.names.get(ident, ident.replace("_", " ")),
                "icon": ("/asset/" + icon) if icon and self.read(icon) else None,
                "model": self.common(d.get("Model")), "texture": self.common(d.get("Texture")),
                "itemScale": d.get("Scale") if isinstance(d.get("Scale"), (int, float)) and d.get("Scale") > 0 else 1,
                "droppedAnimation": self.common(d.get("DroppedItemAnimation")),
                "plainBlock": bool(not d.get("Model") and bt and not bt.get("CustomModel")),
                "block": block, "parents": parents}

    def resolve_model(self, ident: str):
        if ident not in self.models:
            return None
        d, parents = self.merged(self.models, ident)
        anims = {}
        for name, s in (d.get("AnimationSets") or {}).items():
            a = (s or {}).get("Animations") or []
            if a and isinstance(a[0], dict) and isinstance(a[0].get("Animation"), str):
                anims[name] = self.common(a[0]["Animation"])
        grad = None
        if d.get("GradientSet") and d.get("GradientId"):
            grad = {"set": d["GradientSet"], "id": d["GradientId"], "texture": None}
        return {"id": ident, "model": self.common(d.get("Model")), "texture": self.common(d.get("Texture")),
                "scale": d.get("Scale") or 1, "animations": anims, "gradient": grad, "parents": parents}

    def resolve_block(self, ident: str):
        r = self.resolve_item(ident)
        if not r or not r["block"]:
            return None
        d, _ = self.merged(self.items, ident)
        return {"id": ident, "model": r["block"]["model"], "texture": r["block"]["texture"],
                "modelScale": r["block"]["modelScale"], "variantRotation": (d.get("BlockType") or {}).get("VariantRotation")}


# ---- minimal JSON text patcher (number tokens only) ---------------------------------------------------------------
class Spans:
    def __init__(self, text: str):
        self.t, self.i, self.spans = text, 0, {}
        self.ws()
        self.value(())

    def ws(self):
        while self.i < len(self.t) and self.t[self.i] in " \t\r\n﻿":
            self.i += 1

    def value(self, path):
        self.ws()
        start, c = self.i, self.t[self.i]
        if c == "{":
            self.i += 1; self.ws()
            if self.t[self.i] == "}":
                self.i += 1
            else:
                while True:
                    self.ws(); key = self.string(); self.ws(); self.i += 1  # ':'
                    self.value(path + (key,)); self.ws()
                    ch = self.t[self.i]; self.i += 1
                    if ch == "}":
                        break
        elif c == "[":
            self.i += 1; self.ws(); n = 0
            if self.t[self.i] == "]":
                self.i += 1
            else:
                while True:
                    self.value(path + (n,)); n += 1; self.ws()
                    ch = self.t[self.i]; self.i += 1
                    if ch == "]":
                        break
        elif c == '"':
            self.string()
        else:
            m = re.compile(r"-?\d+(\.\d+)?([eE][-+]?\d+)?|true|false|null").match(self.t, self.i)
            self.i = m.end()
        self.spans[path] = (start, self.i)

    def string(self):
        m = re.compile(r'"((?:[^"\\]|\\.)*)"').match(self.t, self.i)
        self.i = m.end()
        return json.loads(m.group(0))


def number_text(old: str, value: float, decimals: int) -> str:
    v = round(float(value), decimals)
    if v == 0:
        v = 0.0
    s = f"{v:.{decimals}f}".rstrip("0")
    if s.endswith("."):
        s = s[:-1]
    if "." in old and "." not in s:
        s += ".0"
    if s == "-0":
        s = "0"
    return s


def patch_numbers(text: str, edits: list[tuple[tuple, float, int]]) -> str:
    sp = Spans(text).spans
    reps = []
    for path, value, dec in edits:
        if path not in sp:
            raise ValueError("stub writer cannot insert " + "/".join(map(str, path)))
        a, b = sp[path]
        old = text[a:b]
        if round(float(old), dec) == round(float(value), dec):
            continue
        reps.append((a, b, number_text(old, value, dec)))
    for a, b, s in sorted(reps, reverse=True):
        text = text[:a] + s + text[b:]
    return text


def sha(b: bytes) -> str:
    return hashlib.sha256(b).hexdigest()


class App:
    def __init__(self, resources: Path, zip_path: Path | None, seat_dump: Path | None):
        self.res = resources.resolve()
        self.museum = self.res / MUSEUM_REL
        self.assets = Assets(self.res, zip_path)
        self.seat_dump = seat_dump
        self.token = secrets.token_urlsafe(24)
        self.config_path = Path(os.environ.get("TEMP", ".")) / "exhibit_editor_stub_config.json"
        self.lock = threading.Lock()

    def poses_read(self) -> bool:
        return (self.res.parents[1] / POSES_MARKER.split("src/", 1)[1]).exists() if len(self.res.parents) > 1 else False

    def rel(self, p: Path) -> str:
        return p.relative_to(self.res).as_posix()

    def catalog(self):
        kinds = {}
        for p in sorted((self.museum / "Fixtures").glob("*.json")):
            b = p.read_bytes(); d = load_json_bytes(b)
            fx = self.assets.resolve_block(d.get("block", "")) if d.get("block") else None
            kinds[d.get("kind", p.stem)] = {"file": self.rel(p), "sha256": sha(b),
                "style": "compact" if b.count(b"\n") < 20 else "expanded", "data": d,
                "fixture": {"model": fx["model"], "texture": fx["texture"], "modelScale": fx["modelScale"]} if fx else None}
        wings = {}
        for p in sorted((self.museum / "Wings").glob("*.json")):
            d = load_json_bytes(p.read_bytes()); wings[d.get("id", p.stem)] = d
        rooms, exhibits, habitats = [], [], []
        for p in sorted((self.museum / "Rooms").glob("*.json")):
            d = load_json_bytes(p.read_bytes())
            wid = d.get("wing", "")
            rooms.append({"id": d["id"], "wing": wid, "wingName": wid.replace("_", " ").title(), "file": self.rel(p),
                          "slots": d.get("slots", []), "habitats": d.get("habitats", [])})
            mounts = {}
            for i, line in enumerate(d.get("slots", [])):
                name = line.get("mount") or f"slot{i}"
                m = mounts.setdefault(name, {"cell": [int(c // 1) for c in line.get("cell", [0, 0, 0])],
                                             "kind": line.get("kind", "plinth"), "facing": line.get("facing", "south"), "n": 0})
                item = line.get("itemId")
                if isinstance(item, str) and item.strip():
                    s = line["seat"] if isinstance(line.get("seat"), int) else m["n"]
                    m["n"] += 1
                    r = self.assets.resolve_item(item) or {}
                    fam = item.split("_")[1] if item.split("_")[0] in ("Weapon", "Tool") and "_" in item else None
                    kd = kinds.get(m["kind"], {}).get("data", {})
                    exhibits.append({"id": f"{d['id']}/{name}#{s}", "room": d["id"], "mount": name, "seat": s,
                        "kind": m["kind"], "facing": m["facing"], "cell": m["cell"], "itemId": item,
                        "name": r.get("name", item), "icon": r.get("icon"), "family": fam, "way": kd.get("show", "plinth"),
                        "slot": {"scale": line.get("scale", 0) or 0, "turn": line.get("turn", 0) or 0, "lift": line.get("lift", 0) or 0},
                        "exhibit": {"scale": 0, "seatOffset": None, "yawOffset": 0}, "dump": None})
            for h in d.get("habitats", []):
                habitats.append({"room": d["id"], "id": h.get("id"), "capacity": h.get("capacity"), "residents": []})
        files = []
        pdir = self.museum / "Poses"
        if pdir.exists():
            for p in sorted(pdir.glob("*.json")):
                b = p.read_bytes(); d = load_json_bytes(b)
                files.append({"file": self.rel(p), "root": "mod", "writable": self.rel(p) == POSES_FILE, "sha256": sha(b),
                              "entries": [dict(e, overriddenBy=None) for e in d.get("poses", [])]})
        read = self.poses_read()
        return {"posesRead": read, "kinds": kinds, "rooms": rooms, "exhibits": exhibits, "habitats": habitats,
                "poses": {"read": read, "files": files}, "dump": None}

    def save(self, body):
        base = body.get("base") or {}
        changes = body.get("changes") or []
        errors, texts, conflicts = [], {}, []
        def current(rel):
            p = self.res / rel
            return p.read_bytes() if p.exists() else None
        for rel, h in base.items():
            b = current(rel)
            actual = sha(b) if b is not None else None
            if actual != h:
                conflicts.append({"file": rel, "expected": h, "actual": actual})
        if conflicts:
            return 409, {"ok": False, "conflicts": conflicts}
        poses = None
        for i, c in enumerate(changes):
            try:
                if c.get("level") == 1:
                    rel = f"Server/Aetherhaven/Museum/Fixtures/{c['kind']}.json"
                    if not (self.res / rel).exists() or rel not in base:
                        raise ValueError("unknown kind or file missing from base")
                    t = texts.get(rel) or (self.res / rel).read_bytes().decode("utf-8")
                    data = json.loads(t.lstrip("﻿"))
                    if c["field"] == "seat":
                        seat = data["seats"][c["seat"]]
                        pre = ("seats", c["seat"]) + (() if isinstance(seat, list) else ("point",))
                        edits = [(pre + (k,), float(c["value"][k]), 4) for k in range(3)]
                    elif c["field"] in ("pose", "poseByFamily"):
                        pre = ("pose",) if c["field"] == "pose" else ("poseByFamily", c["family"])
                        edits = [(pre + (k,), float(c["value"][k]), 4 if k == "scale" else 2) for k in ("pitch", "yaw", "roll", "scale")]
                    else:
                        raise ValueError("field not writable: " + str(c.get("field")))
                    texts[rel] = patch_numbers(t, edits)
                    json.loads(texts[rel].lstrip("﻿"))
                elif c.get("level") == 2:
                    if POSES_FILE not in base:
                        raise ValueError("Poses/core.json missing from base")
                    if poses is None:
                        b = current(POSES_FILE)
                        poses = {(e["kind"], e["itemId"]): e for e in (load_json_bytes(b).get("poses", []) if b else [])}
                    key = (c["kind"], c["itemId"])
                    if c.get("remove"):
                        poses.pop(key, None)
                    else:
                        v = c["value"]
                        for k in range(3):
                            if not -4 <= v["offset"][k] <= 4:
                                raise ValueError("offset out of bounds")
                        if not (v["scale"] == 0 or 0.05 <= v["scale"] <= 8):
                            raise ValueError("scale out of bounds")
                        poses[key] = {"kind": c["kind"], "itemId": c["itemId"], "offset": v["offset"], "pitch": v["pitch"],
                                      "yaw": v["yaw"], "roll": v["roll"], "scale": v["scale"]}
                else:
                    raise ValueError("level must be 1 or 2")
            except Exception as e:  # noqa: BLE001
                errors.append({"index": i, "message": str(e)})
        if errors:
            return 400, {"ok": False, "errors": errors}
        if poses is not None:
            nl = "\r\n" if b"\r\n" in (self.museum / "Fixtures/sword_hanger.json").read_bytes() else "\n"
            def nt(v, d):
                return number_text("0" if float(v) == int(float(v)) else "0.0", v, d) if True else ""
            rows = []
            for k in sorted(poses):
                e = poses[k]
                rows.append("    {" + f"\"kind\": {json.dumps(e['kind'])}, \"itemId\": {json.dumps(e['itemId'])}, \"offset\": ["
                            + ", ".join(nt(x, 4) for x in e["offset"]) + f"], \"pitch\": {nt(e['pitch'], 2)}, \"yaw\": {nt(e['yaw'], 2)}, "
                            f"\"roll\": {nt(e['roll'], 2)}, \"scale\": {nt(e['scale'], 4)}" + "}")
            texts[POSES_FILE] = "{" + nl + "  \"schema\": 1," + nl + "  \"poses\": [" + (nl + ("," + nl).join(rows) + nl + "  " if rows else "") + "]" + nl + "}" + nl
        files = []
        if body.get("dryRun") is True:
            import difflib
            for rel, t in texts.items():
                p = self.res / rel
                old = p.read_bytes().decode("utf-8") if p.exists() else ""
                diff = "".join(difflib.unified_diff(old.splitlines(True), t.splitlines(True), "a/" + rel, "b/" + rel))
                files.append({"file": rel, "sha256": sha(t.encode("utf-8")), "numbersChanged": None, "inserted": [],
                              "written": False, "diff": diff})
            return 200, {"ok": True, "files": files, "dryRun": True}
        for rel, t in texts.items():
            p = self.res / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            tmp = p.with_suffix(p.suffix + ".tmp")
            b = t.encode("utf-8")
            tmp.write_bytes(b)
            os.replace(tmp, p)
            files.append({"file": rel, "sha256": sha(b), "numbersChanged": None, "inserted": []})
        return 200, {"ok": True, "files": files}


def make_handler(app: App, port: int):
    hosts = {f"127.0.0.1:{port}", f"localhost:{port}"}
    origins = {f"http://{h}" for h in hosts}
    types = {".js": "text/javascript", ".mjs": "text/javascript", ".css": "text/css", ".html": "text/html; charset=utf-8",
             ".png": "image/png", ".json": "application/json", ".txt": "text/plain; charset=utf-8",
             ".blockymodel": "application/json", ".blockyanim": "application/json"}

    class H(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def send(self, code, body: bytes, ctype="application/json", cache="no-store"):
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", cache)
            self.end_headers()
            self.wfile.write(body)

        def js(self, code, obj):
            self.send(code, json.dumps(obj).encode("utf-8"))

        def guard(self, post=False):
            if self.headers.get("Host") not in hosts:
                self.js(403, {"error": "host"}); return False
            o = self.headers.get("Origin")
            if o and o not in origins:
                self.js(403, {"error": "origin"}); return False
            if post and self.headers.get("X-Exhibit-Token") != app.token:
                self.js(403, {"error": "token"}); return False
            return True

        def do_GET(self):
            if not self.guard():
                return
            u = urlparse(self.path)
            path = unquote(u.path)
            q = {k: v[0] for k, v in parse_qs(u.query).items()}
            if path == "/":
                html = (WEB / "index.html").read_text("utf-8").replace("{{TOKEN}}", app.token)
                return self.send(200, html.encode("utf-8"), types[".html"])
            if path.startswith("/asset/"):
                rel = path[len("/asset/"):]
                if not rel.startswith("Common/") or ".." in rel:
                    return self.js(404, {"error": "not found", "path": rel})
                b = app.assets.read(rel)
                if b is None:
                    return self.js(404, {"error": "not found", "path": rel})
                return self.send(200, b, types.get(Path(rel).suffix, "application/octet-stream"), "max-age=3600")
            if path == "/api/session":
                return self.js(200, {"app": "Aetherhaven Museum Exhibit Editor", "version": 1, "resources": str(app.res),
                    "assetsZip": str(app.assets.zip_path) if app.assets.zip_path else None, "posesRead": app.poses_read(),
                    "posesMarker": POSES_MARKER, "seatDump": None, "stub": True,
                    "writable": ["Server/Aetherhaven/Museum/Fixtures/*.json (existing)", POSES_FILE]})
            if path == "/api/catalog":
                return self.js(200, app.catalog())
            if path == "/api/resolve":
                if "item" in q:
                    r = app.assets.resolve_item(q["item"])
                elif "model" in q:
                    r = app.assets.resolve_model(q["model"])
                elif "block" in q:
                    r = app.assets.resolve_block(q["block"])
                else:
                    r = None
                return self.js(200, r) if r else self.js(404, {"error": "unknown", "query": q})
            if path == "/api/config":
                try:
                    return self.js(200, json.loads(app.config_path.read_text("utf-8")))
                except Exception:  # noqa: BLE001
                    return self.js(200, {})
            if path.startswith("/api/"):
                return self.js(404, {"error": "not found"})
            rel = path.lstrip("/")
            f = (WEB / rel).resolve()
            if ".." in rel or not str(f).startswith(str(WEB)) or not f.is_file() or f.suffix not in types:
                return self.js(404, {"error": "not found", "path": rel})
            return self.send(200, f.read_bytes(), types[f.suffix])

        def do_POST(self):
            u = urlparse(self.path)
            if u.path == "/api/bye":
                if self.guard():
                    self.send(204, b"")
                return
            if not self.guard(post=True):
                return
            n = int(self.headers.get("Content-Length") or 0)
            body = json.loads(self.rfile.read(n) or b"{}")
            if u.path == "/api/heartbeat":
                return self.js(200, {"ok": True})
            if u.path == "/api/config":
                app.config_path.write_text(json.dumps(body, indent=2, ensure_ascii=False) + "\n", "utf-8")
                return self.js(200, {"ok": True})
            if u.path == "/api/save":
                with app.lock:
                    code, obj = app.save(body)
                return self.js(code, obj)
            return self.js(404, {"error": "not found"})

    return H


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=15597)
    ap.add_argument("--resources", required=True)
    ap.add_argument("--assets", default=str(Path(os.environ.get("APPDATA", "")) / "Hytale/install/release/package/game/latest/Assets.zip"))
    a = ap.parse_args()
    app = App(Path(a.resources), Path(a.assets), None)
    srv = ThreadingHTTPServer(("127.0.0.1", a.port), make_handler(app, a.port))
    print(f"Museum Exhibit Editor (stub) on http://127.0.0.1:{a.port}/", flush=True)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
