"""Reads Fixtures, Rooms, Wings, Exhibits and Poses into the `/api/catalog` shape (design 6.4). No transform math.

Mounts, seats and exhibit ids follow transforms.md 3: the first slot line with a given `mount` creates it (cell, kind
default `plinth`, facing default `south`); every line with an `itemId` adds a seat, whose number defaults to the count
of earlier item lines on that mount. Exhibit id = `<roomId>/<mount>#<seat>`.
"""

from __future__ import annotations

import hashlib
import json
from pathlib import Path

from .assets import Assets
from .writer import FIXTURES_REL, MUSEUM_REL, POSES_REL, family_of

POSES_MARKER = "src/main/java/com/hexvane/aetherhaven/museum/MuseumPoses.java"


def _read_json(path: Path):
    raw = path.read_bytes()
    return json.loads(raw.decode("utf-8-sig")), raw


def _num(v, default=0.0):
    return float(v) if isinstance(v, (int, float)) and not isinstance(v, bool) else default


def repo_of(resources: Path) -> Path | None:
    """`<repo>/src/main/resources` -> `<repo>`; None when the resources root is not in that layout."""
    r = Path(resources).resolve()
    if r.name == "resources" and r.parent.name == "main" and r.parent.parent.name == "src":
        return r.parent.parent.parent
    return None


def poses_read(resources: Path) -> bool:
    """Level 2 is read by the game iff MuseumPoses.java exists in the same repository (design 4.8)."""
    repo = repo_of(resources)
    return bool(repo and (repo / POSES_MARKER).is_file())


def file_style(raw: bytes) -> str:
    text = raw.decode("utf-8-sig", "replace")
    i = text.find('"seats"')
    if i < 0:
        return "expanded"
    j = text.find("[", i)
    line_end = text.find("\n", j)
    seg = text[j:line_end if line_end >= 0 else len(text)]
    return "compact" if seg.count("[") >= 1 and "]" in seg else "expanded"


def load_seat_dump(path: Path | None) -> dict | None:
    if not path:
        return None
    p = Path(path)
    if not p.is_file():
        return {"file": str(p), "error": "not found", "header": None, "lines": {}}
    header = None
    lines = {}
    errors = 0
    for raw in p.read_text(encoding="utf-8-sig").splitlines():
        raw = raw.strip()
        if not raw:
            continue
        try:
            obj = json.loads(raw)
        except ValueError:
            errors += 1
            continue
        if isinstance(obj, dict) and obj.get("header") == "museum_seats":
            header = obj
        elif isinstance(obj, dict) and isinstance(obj.get("id"), str):
            lines[obj["id"]] = obj
    return {"file": str(p.resolve()), "header": header, "lines": lines, "badLines": errors}


class Catalog:
    def __init__(self, resources: Path, assets: Assets, seat_dump: Path | None = None,
                 packs: list[Path] | None = None) -> None:
        self.resources = Path(resources).resolve()
        self.museum = self.resources / MUSEUM_REL
        self.assets = assets
        self.seat_dump = Path(seat_dump).resolve() if seat_dump else None
        self.packs = [Path(p).resolve() for p in (packs or [])]

    # ------------------------------------------------------------ exhibits by item id (wings, then Exhibits files)

    def exhibit_records(self) -> tuple[dict[str, dict], dict[str, dict], dict[str, str]]:
        """(itemId -> exhibit record with its wing, wingId -> wing file data, alias -> itemId)."""
        by_item: dict[str, dict] = {}
        wings: dict[str, dict] = {}
        aliases: dict[str, str] = {}
        for p in sorted((self.museum / "Wings").glob("*.json")):
            try:
                d, _ = _read_json(p)
            except (OSError, ValueError):
                continue
            wid = d.get("id") or p.stem
            wings[wid] = d
            for e in d.get("exhibits", []) or []:
                if isinstance(e, dict) and isinstance(e.get("itemId"), str):
                    by_item.setdefault(e["itemId"], dict(e, wing=wid))
        for p in sorted((self.museum / "Exhibits").glob("*.json")):
            try:
                d, _ = _read_json(p)
            except (OSError, ValueError):
                continue
            wid = d.get("wingId")
            for e in d.get("exhibits", []) or []:
                if isinstance(e, dict) and isinstance(e.get("itemId"), str):
                    by_item.setdefault(e["itemId"], dict(e, wing=wid))
        for item, e in by_item.items():
            for a in e.get("alsoAccepts") or []:
                if isinstance(a, str):
                    aliases.setdefault(a, item)
        return by_item, wings, aliases

    def item_ids(self) -> set[str]:
        return set(self.exhibit_records()[0])

    # ------------------------------------------------------------ the catalogue

    def build(self) -> dict:
        self.assets.refresh()
        lang = self.assets.lang()
        by_item, wings, aliases = self.exhibit_records()
        dump = load_seat_dump(self.seat_dump)
        dump_lines = (dump or {}).get("lines", {})

        kinds = {}
        for p in sorted((self.museum / "Fixtures").glob("*.json")):
            try:
                data, raw = _read_json(p)
            except (OSError, ValueError) as e:
                kinds[p.stem] = {"file": f"{FIXTURES_REL}/{p.name}", "error": str(e)}
                continue
            fixture = None
            if isinstance(data.get("block"), str):
                b = self.assets.resolve_block(data["block"])
                if b:
                    fixture = {"block": data["block"], "model": b["model"], "texture": b["texture"],
                               "modelScale": b["modelScale"], "variantRotation": b["variantRotation"]}
            kinds[p.stem] = {"file": f"{FIXTURES_REL}/{p.name}", "sha256": hashlib.sha256(raw).hexdigest(),
                             "style": file_style(raw), "data": data, "fixture": fixture}

        rooms, exhibits, habitats = [], [], []
        item_cache: dict[str, dict | None] = {}
        for p in sorted((self.museum / "Rooms").glob("*.json")):
            try:
                room, _ = _read_json(p)
            except (OSError, ValueError):
                continue
            rid = room.get("id") or p.stem
            wid = room.get("wing")
            wing = wings.get(wid) or {}
            wing_name = lang.get(wing.get("nameLangKey") or "", None) or (wid or "")
            slots = room.get("slots") or []
            rooms.append({"id": rid, "wing": wid, "wingName": wing_name, "file": f"{MUSEUM_REL}/Rooms/{p.name}",
                          "slots": slots, "habitats": room.get("habitats") or []})
            mounts: dict[str, dict] = {}
            for n, line in enumerate(slots):
                if not isinstance(line, dict):
                    continue
                mname = line.get("mount") or f"slot{n}"
                if mname not in mounts:
                    cell = line.get("cell") if isinstance(line.get("cell"), list) else [0, 0, 0]
                    mounts[mname] = {"cell": [int(_num(c) // 1) for c in cell[:3]],
                                     "kind": line.get("kind") or "plinth",
                                     "facing": line.get("facing") or "south", "items": 0,
                                     "pose": line.get("pose"), "poseComplete": line.get("poseComplete")}
                m = mounts[mname]
                item = line.get("itemId")
                if not isinstance(item, str) or not item.strip():
                    continue
                seat = line.get("seat")
                seat = int(seat) if isinstance(seat, int) and not isinstance(seat, bool) else m["items"]
                m["items"] += 1
                rec = by_item.get(item) or by_item.get(aliases.get(item, ""), None) or {}
                if item not in item_cache:
                    item_cache[item] = self.assets.resolve_item(item, lang, rec.get("nameLangKey"))
                res = item_cache[item]
                kind = kinds.get(m["kind"], {})
                way = (kind.get("data") or {}).get("show") or "unknown"
                ex_id = f"{rid}/{mname}#{seat}"
                d = dump_lines.get(ex_id)
                exhibits.append({
                    "id": ex_id, "room": rid, "mount": mname, "seat": seat, "kind": m["kind"],
                    "facing": m["facing"], "cell": m["cell"], "itemId": item,
                    "name": (self.assets.name_of(item, lang, rec.get("nameLangKey")) if rec else
                             (res["name"] if res else item)),
                    "icon": res["icon"] if res else None,
                    "family": family_of(item),
                    "way": (d.get("way") if d and d.get("way") else way),
                    "slot": {"scale": _num(line.get("scale")), "turn": _num(line.get("turn")),
                             "lift": _num(line.get("lift"))},
                    "exhibit": {"scale": _num(rec.get("scale")), "seatOffset": rec.get("seatOffset"),
                                "yawOffset": _num(rec.get("yawOffset"))},
                    "dump": d,
                    # extras beyond 6.4 (never renamed or removed fields): what the page may need for some ways
                    "showBlock": rec.get("showBlock"),
                    "specimenModel": rec.get("specimenModel"),
                    "figurePose": m["pose"], "figurePoseComplete": m["poseComplete"],
                    "kindWay": way, "known": bool(rec),
                })
            # habitat residents: the wing's non-pending exhibits whose habitat equals the habitat's tag
            for h in room.get("habitats") or []:
                if not isinstance(h, dict):
                    continue
                tag = h.get("tag") or h.get("id")
                residents = [i for i, e in by_item.items()
                             if e.get("wing") == wid and e.get("habitat") == tag and not e.get("pending")]
                shared = [o.get("id") for o in room.get("habitats") or []
                          if isinstance(o, dict) and o is not h and (o.get("tag") or o.get("id")) == tag]
                # habitats sharing a tag share one resident list; which pool each fish lands in is Java-only
                habitats.append({"room": rid, "id": h.get("id"), "tag": tag, "capacity": h.get("capacity"),
                                 "residents": residents, "sharedWith": shared})

        return {
            "posesRead": poses_read(self.resources),
            "kinds": kinds,
            "rooms": rooms,
            "exhibits": exhibits,
            "habitats": habitats,
            "poses": self.poses(set(kinds), set(by_item)),
            "dump": None if dump is None else {k: v for k, v in dump.items() if k != "lines"} | {
                "count": len(dump_lines)},
        }

    # ------------------------------------------------------------ Level 2 files

    def poses(self, kind_ids: set[str], item_ids: set[str]) -> dict:
        files = []
        seen: dict[tuple, str] = {}
        roots = [("mod", self.resources)] + [(f"pack:{p}", p) for p in self.packs]
        for root_name, root in roots:
            pdir = root / MUSEUM_REL / "Poses"
            for p in sorted(pdir.glob("*.json")) if pdir.is_dir() else []:
                rel = f"{MUSEUM_REL}/Poses/{p.name}"
                writable = root_name == "mod" and rel == POSES_REL
                entry = {"file": rel, "root": root_name, "writable": writable, "entries": []}
                try:
                    data, raw = _read_json(p)
                    entry["sha256"] = hashlib.sha256(raw).hexdigest()
                except (OSError, ValueError) as e:
                    entry["error"] = str(e)
                    files.append(entry)
                    continue
                if not isinstance(data, dict) or data.get("schema") != 1 or not isinstance(data.get("poses"), list):
                    entry["error"] = "not {schema: 1, poses: [...]}"
                    files.append(entry)
                    continue
                for e in data["poses"]:
                    if not isinstance(e, dict) or not isinstance(e.get("kind"), str) or not isinstance(
                            e.get("itemId"), str):
                        continue
                    key = (e["kind"], e["itemId"])
                    off = e.get("offset") if isinstance(e.get("offset"), list) else [0, 0, 0]
                    out = {"kind": e["kind"], "itemId": e["itemId"],
                           "offset": [_num(v) for v in (list(off) + [0, 0, 0])[:3]],
                           "pitch": _num(e.get("pitch")), "yaw": _num(e.get("yaw")), "roll": _num(e.get("roll")),
                           "scale": _num(e.get("scale")),
                           "overriddenBy": seen.get(key) if key in seen else None,
                           "unknownKind": e["kind"] not in kind_ids, "unknownItem": e["itemId"] not in item_ids}
                    seen.setdefault(key, f"{root_name}:{rel}")
                    entry["entries"].append(out)
                files.append(entry)
        if not any(f["file"] == POSES_REL and f["root"] == "mod" for f in files):
            files.insert(0, {"file": POSES_REL, "root": "mod", "writable": True, "sha256": None, "entries": [],
                             "exists": False})
        return {"read": poses_read(self.resources), "files": files}
