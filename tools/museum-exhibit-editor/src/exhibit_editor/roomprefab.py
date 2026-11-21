"""A museum room's prefab for the page's room context: its blocks (room cells), fluids and every block id resolved.

Read only. The room file `Server/Aetherhaven/Museum/Rooms/<room>.json` names its prefab (relative to
`Server/Prefabs/`); an annex id such as `core_receiving_room#1` uses its base room. The parsed answer is cached per
room until the room or prefab file changes on disk.
"""

from __future__ import annotations

import json
import threading
from pathlib import Path

from .assets import Assets, safe_rel

ROOMS_REL = "Server/Aetherhaven/Museum/Rooms"
PREFABS_REL = "Server/Prefabs"


class RoomPrefabs:
    def __init__(self, resources: Path, assets: Assets) -> None:
        self.resources = Path(resources).resolve()
        self.assets = assets
        self._lock = threading.Lock()
        self._cache: dict[str, tuple[tuple, dict]] = {}

    def _paths(self, room_id: str) -> tuple[Path, str] | None:
        base = room_id.split("#", 1)[0]
        if safe_rel(base) != base or "/" in base:
            return None
        rf = self.resources / ROOMS_REL / f"{base}.json"
        if not rf.is_file():
            return None
        return rf, base

    def get(self, room_id: str) -> dict | None:
        found = self._paths(room_id)
        if found is None:
            return None
        rf, base = found
        try:
            room = json.loads(rf.read_bytes().decode("utf-8-sig"))
        except (OSError, ValueError):
            return None
        rel = room.get("prefab") if isinstance(room, dict) else None
        rel = rel.replace("\\", "/") if isinstance(rel, str) else None
        if not rel or safe_rel(rel) != rel or not rel.endswith(".prefab.json"):
            return {"room": base, "prefab": None, "error": "the room file names no prefab"}
        pf = (self.resources / PREFABS_REL / rel).resolve()
        try:
            pf.relative_to(self.resources)
        except ValueError:
            return None
        if not pf.is_file():
            return {"room": base, "prefab": f"{PREFABS_REL}/{rel}", "error": "prefab file not found"}
        stamp = (rf.stat().st_mtime_ns, pf.stat().st_mtime_ns, pf.stat().st_size)
        with self._lock:
            hit = self._cache.get(base)
            if hit and hit[0] == stamp:
                return hit[1]
        out = self._build(base, room, rel, pf)
        with self._lock:
            self._cache[base] = (stamp, out)
        return out

    def _build(self, base: str, room: dict, rel: str, pf: Path) -> dict:
        data = json.loads(pf.read_bytes().decode("utf-8-sig"))
        ax, ay, az = (int(data.get(k) or 0) for k in ("anchorX", "anchorY", "anchorZ"))
        blocks, names = [], set()
        for b in data.get("blocks") or []:
            if not isinstance(b, dict) or not isinstance(b.get("name"), str):
                continue
            try:
                x, y, z = int(b["x"]) - ax, int(b["y"]) - ay, int(b["z"]) - az
            except (KeyError, TypeError, ValueError):
                continue
            rot = b.get("rotation") if isinstance(b.get("rotation"), int) else 0
            entry = {"x": x, "y": y, "z": z, "name": b["name"]}
            if rot:
                entry["rotation"] = rot
            if b.get("filler"):
                entry["filler"] = 1
            blocks.append(entry)
            names.add(b["name"])
        fluids = []
        for f in data.get("fluids") or []:
            if isinstance(f, dict) and all(isinstance(f.get(k), int) for k in ("x", "y", "z")):
                fluids.append({"x": f["x"] - ax, "y": f["y"] - ay, "z": f["z"] - az,
                               "name": f.get("name"), "level": f.get("level")})
        defs = {}
        for n in sorted(names):
            r = self.assets.resolve_block(n) if safe_rel(n) == n else None
            defs[n] = None if r is None else {k: r[k] for k in ("model", "texture", "modelScale", "cube", "faces",
                                                                  "drawType", "opacity")}
        return {"room": base, "prefab": f"{PREFABS_REL}/{rel}", "size": room.get("size"), "blocks": blocks,
                "fluids": fluids, "defs": defs,
                "unresolved": sorted(n for n, d in defs.items() if d is None)}
