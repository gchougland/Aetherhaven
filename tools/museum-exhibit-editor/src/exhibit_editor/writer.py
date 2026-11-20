"""The only code that writes game data: kind files by text patch (design 4.7) and Poses/core.json whole (4.8).

Rules kept here:
- only `<resources>/Server/Aetherhaven/Museum/Fixtures/<existing kind>.json` and `.../Museum/Poses/core.json`;
- a kind file changes only in the number tokens whose rounded value changed, plus a key or object inserted in the
  siblings' style when a value the game reads as 0 becomes non-zero; BOM, line endings and the final newline stay;
- every result is parsed and compared with the intended JSON before anything is written; all files or none;
- nothing changed means nothing written (byte for byte the same file).
"""

from __future__ import annotations

import copy
import difflib
import hashlib
import json
import math
import os
import re
import time
from pathlib import Path
from typing import Callable, Iterable

from . import jsontext as jt

MUSEUM_REL = "Server/Aetherhaven/Museum"
FIXTURES_REL = MUSEUM_REL + "/Fixtures"
POSES_REL = MUSEUM_REL + "/Poses/core.json"
POSE_KEYS = ("pitch", "yaw", "roll", "scale")
ENTRY_KEYS = ("kind", "itemId", "offset", "pitch", "yaw", "roll", "scale")
KIND_ID = re.compile(r"^[a-z0-9_]{1,64}$")
FAMILY_ID = re.compile(r"^[A-Z][A-Za-z0-9]{0,31}$")
ITEM_ID = re.compile(r"^[A-Za-z0-9_]{1,128}$")
POINT_BOUND = 8.0  # kind seat points, blocks (no bound in the design; decided, see notes)
OFFSET_BOUND = 4.0  # Level 2 offsets (design 4.8)
ANGLE_BOUND = 360.0
SCALE_MIN, SCALE_MAX = 0.05, 8.0


class SaveRefused(Exception):
    def __init__(self, status: int, payload: dict) -> None:
        super().__init__(json.dumps(payload))
        self.status = status
        self.payload = payload


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def family_of(item_id: str | None) -> str | None:
    if not item_id:
        return None
    parts = item_id.split("_")
    if len(parts) > 1 and parts[0] in ("Weapon", "Tool") and parts[1]:
        return parts[1]
    return None


def pose_for(kind: dict, family: str | None) -> dict:
    by = kind.get("poseByFamily")
    src = None
    if family and isinstance(by, dict) and isinstance(by.get(family), dict):
        src = by[family]
    elif isinstance(kind.get("pose"), dict):
        src = kind["pose"]
    src = src or {}
    return {k: _num(src.get(k, 0)) for k in POSE_KEYS}


def _num(v) -> float:
    return float(v) if isinstance(v, (int, float)) and not isinstance(v, bool) else 0.0


def _is_num(v) -> bool:
    return isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v)


def _split_bom(raw: bytes) -> tuple[bytes, str]:
    if raw.startswith(b"\xef\xbb\xbf"):
        return b"\xef\xbb\xbf", raw[3:].decode("utf-8")
    return b"", raw.decode("utf-8")


# ================================================================ kind files: text patch


class KindPatch:
    """Applies Level 1 changes to one kind file's text, one primitive edit at a time."""

    def __init__(self, raw: bytes) -> None:
        self.raw = raw
        self.bom, self.text = _split_bom(raw)
        self.intended = json.loads(self.text)
        self.eol = jt.eol_of(self.text)
        root = jt.parse(self.text)
        seats = root.get("seats")
        self.compact = seats is not None and jt.single_line(self.text, seats)
        first = root.members[0] if root.members else None
        if first is not None and not jt.single_line(self.text, root):
            self.step = jt.indent_at(self.text, first[1])
        else:
            self.step = "  "
        self.numbers_changed = 0
        self.inserted: list[str] = []

    # ---- primitives

    def _root(self) -> jt.Node:
        return jt.parse(self.text)

    def _set_intended(self, path: list, value) -> None:
        cur = self.intended
        for p in path[:-1]:
            cur = cur[p]
        cur[path[-1]] = value

    def replace_number(self, path: list, new: float, cls: str) -> None:
        node = jt.find(self._root(), path)
        if node is None or node.kind != "number":
            raise ValueError(f"{_path_text(path)} is not a number in the file")
        dec = jt.DECIMALS[cls]
        if jt.same_number(node.value, new, dec):
            return
        old_text = self.text[node.start:node.end]
        new_text = jt.number_text(new, dec, "." in old_text or "e" in old_text.lower())
        self.text = self.text[:node.start] + new_text + self.text[node.end:]
        self.numbers_changed += 1
        self._set_intended(path, jt.number_value(new_text))

    def insert_member(self, obj_path: list, key: str, value, after: Iterable[str] = ()) -> None:
        root = self._root()
        obj = jt.find(root, obj_path)
        if obj is None or obj.kind != "object":
            raise ValueError(f"{_path_text(obj_path)} is not an object")
        if key in obj.keys():
            raise ValueError(f"{_path_text(obj_path + [key])} exists")
        # compact files keep every inserted value on one line; expanded files spread objects like their siblings
        inline = jt.single_line(self.text, obj) or self.compact
        if not obj.members:
            ind = jt.indent_at(self.text, obj.start)
            if inline:
                body = "{" + json.dumps(key) + ": " + self._render(value, None) + "}"
            else:
                inner = ind + self.step
                body = "{" + self.eol + inner + json.dumps(key) + ": " + self._render(value, inner) + self.eol + ind + "}"
            self.text = self.text[:obj.start] + body + self.text[obj.end:]
        else:
            anchor_key = None
            for a in after:
                if a in obj.keys():
                    anchor_key = a
                    break
            if anchor_key is None:
                anchor_key = obj.members[-1][0]
            anchor = obj.get(anchor_key)
            if jt.single_line(self.text, obj):
                ins = ", " + json.dumps(key) + ": " + self._render(value, None)
            else:
                ind = jt.indent_at(self.text, obj.key_start(anchor_key))
                ins = "," + self.eol + ind + json.dumps(key) + ": " + self._render(value, None if inline else ind)
            self.text = self.text[:anchor.end] + ins + self.text[anchor.end:]
        # the intended object keeps the file's key order: rebuild it with the new key after the anchor
        parsed_value = json.loads(self._render(value, None))
        self._insert_intended(obj_path, key, parsed_value)
        self.inserted.append(_path_text(obj_path + [key]))

    def _insert_intended(self, obj_path: list, key: str, value) -> None:
        cur = self.intended
        for p in obj_path:
            cur = cur[p]
        cur[key] = value  # dict equality ignores order; the parse check covers the text

    def _render(self, value, indent: str | None) -> str:
        """Renders an inserted value: one line when indent is None, else expanded like the siblings."""
        if isinstance(value, dict):
            if not value:
                return "{}"
            if indent is None:
                return "{" + ", ".join(json.dumps(k) + ": " + self._render(v, None) for k, v in value.items()) + "}"
            inner = indent + self.step
            parts = [inner + json.dumps(k) + ": " + self._render(v, inner) for k, v in value.items()]
            return "{" + self.eol + ("," + self.eol).join(parts) + self.eol + indent + "}"
        if isinstance(value, tuple) and len(value) == 2 and isinstance(value[1], str):
            return jt.number_text(value[0], jt.DECIMALS[value[1]], False)
        return json.dumps(value)

    # ---- changes

    def apply(self, ch: dict) -> None:
        field = ch["field"]
        if field == "seat":
            self._apply_seat(ch["seat"], ch["value"])
        elif field == "pose":
            self._apply_pose(["pose"], ch["value"], None)
        elif field == "poseByFamily":
            self._apply_pose(["poseByFamily", ch["family"]], ch["value"], ch["family"])
        else:  # validated earlier
            raise ValueError(f"field {field!r} is not writable")

    def _apply_seat(self, s: int, value: list) -> None:
        seats = self.intended.get("seats")
        if not isinstance(seats, list) or not seats:
            raise ValueError("the kind has no seats to move")
        if s >= len(seats):
            raise ValueError(f"seat {s} does not exist (the kind has {len(seats)}); send the seat whose point it shares")
        entry = seats[s]
        if isinstance(entry, list):
            path = ["seats", s]
            pt = entry
        elif isinstance(entry, dict) and isinstance(entry.get("point"), list):
            path = ["seats", s, "point"]
            pt = entry["point"]
        else:
            raise ValueError(f"seat {s} has no point the writer can change")
        if len(pt) != 3 or not all(_is_num(v) for v in pt):
            raise ValueError(f"seat {s} point is malformed in the file")
        for i in (2, 1, 0):
            self.replace_number(path + [i], value[i], "position")

    def _apply_pose(self, path: list, value: dict, family: str | None) -> None:
        cur = self.intended
        node = None
        for p in path:
            node = cur.get(p) if isinstance(cur, dict) else None
            if node is None:
                break
            cur = node
        if isinstance(node, dict):
            for k in POSE_KEYS:
                if k not in value:
                    continue
                cls = "scale" if k == "scale" else "angle"
                if k in node:
                    self.replace_number(path + [k], value[k], cls)
                elif not jt.same_number(0, value[k], jt.DECIMALS[cls]):
                    self.insert_member(path, k, (value[k], cls))
            return
        if node is not None:
            raise ValueError(f"{_path_text(path)} is not an object in the file")
        # missing: seed whole (4.7), insert only when the game would read something different
        seed = pose_for(self.intended, None) if family else {k: 0.0 for k in POSE_KEYS}
        full = dict(seed)
        for k in POSE_KEYS:
            if k in value:
                full[k] = float(value[k])
        reads_now = pose_for(self.intended, family)
        if all(jt.same_number(reads_now[k], full[k], jt.DECIMALS["scale" if k == "scale" else "angle"]) for k in POSE_KEYS):
            return
        obj = {k: (full[k], "scale" if k == "scale" else "angle") for k in POSE_KEYS}
        if family is None:
            self.insert_member([], "pose", obj, after=("fallbackSeats", "seats"))
        elif isinstance(self.intended.get("poseByFamily"), dict):
            self.insert_member(["poseByFamily"], family, obj)
        else:
            self.insert_member([], "poseByFamily", {family: obj}, after=("pose", "fallbackSeats", "seats"))

    def result(self) -> bytes:
        try:
            back = json.loads(self.text)
        except json.JSONDecodeError as e:  # pragma: no cover - a writer bug
            raise ValueError(f"patched text does not parse: {e}") from e
        if back != self.intended:
            raise ValueError("patched text does not equal the intended JSON")
        return self.bom + self.text.encode("utf-8")


def _path_text(path: list) -> str:
    out = ""
    for p in path:
        out += f"[{p}]" if isinstance(p, int) else (("." if out else "") + str(p))
    return out


# ================================================================ Poses/core.json: whole rewrite


def render_poses(entries: list[dict], eol: str) -> bytes:
    lines = ["{", '  "schema": 1,']
    if not entries:
        lines.append('  "poses": []')
    else:
        lines.append('  "poses": [')
        rows = []
        for e in entries:
            parts = [
                '"kind": ' + json.dumps(e["kind"]),
                '"itemId": ' + json.dumps(e["itemId"]),
                '"offset": [' + ", ".join(jt.number_text(v, 4, False) for v in e["offset"]) + "]",
            ]
            for k in ("pitch", "yaw", "roll"):
                parts.append(json.dumps(k) + ": " + jt.number_text(e[k], 2, False))
            parts.append('"scale": ' + jt.number_text(e["scale"], 4, False))
            for k, v in e.items():
                if k not in ENTRY_KEYS:
                    parts.append(json.dumps(k) + ": " + json.dumps(v, ensure_ascii=False))
            rows.append("    {" + ", ".join(parts) + "}")
        lines.append(("," + eol).join(rows))
        lines.append("  ]")
    lines.append("}")
    return (eol.join(lines) + eol).encode("utf-8")


def _clean_entry(e: dict) -> dict:
    off = e.get("offset") if isinstance(e.get("offset"), list) else [0, 0, 0]
    out = {
        "kind": e["kind"],
        "itemId": e["itemId"],
        "offset": [float(jt.quantize(_num(v), 4)) for v in (list(off) + [0, 0, 0])[:3]],
    }
    for k in ("pitch", "yaw", "roll"):
        out[k] = float(jt.quantize(_num(e.get(k, 0)), 2))
    out["scale"] = float(jt.quantize(_num(e.get("scale", 0)), 4))
    for k, v in e.items():
        if k not in ENTRY_KEYS:
            out[k] = v
    return out


# ================================================================ the writer


class Writer:
    def __init__(self, resources: Path, item_ids: Callable[[], set[str]] | None = None) -> None:
        self.resources = Path(resources).resolve()
        self.museum = self.resources / "Server" / "Aetherhaven" / "Museum"
        self.fixtures = self.museum / "Fixtures"
        self.poses = self.museum / "Poses" / "core.json"
        self._item_ids = item_ids

    # ---- allow-list

    def kind_ids(self) -> dict[str, Path]:
        if not self.fixtures.is_dir():
            return {}
        return {p.stem: p for p in sorted(self.fixtures.glob("*.json")) if KIND_ID.match(p.stem)}

    def allowed(self, path: Path) -> bool:
        """True only for an existing kind file directly in Fixtures, or Poses/core.json."""
        try:
            r = Path(path).resolve()
        except OSError:
            return False
        nc = os.path.normcase
        if nc(str(r)) == nc(str(self.poses.resolve())):
            return True
        if nc(str(r.parent)) != nc(str(self.fixtures.resolve())) or r.suffix.lower() != ".json":
            return False
        return r.is_file() and KIND_ID.match(r.stem) is not None

    def rel_of_kind(self, kind: str) -> str:
        return f"{FIXTURES_REL}/{kind}.json"

    # ---- validation

    def _validate(self, body, kinds: dict[str, Path]) -> tuple[list[dict], list[dict]]:
        errors: list[dict] = []
        if not isinstance(body, dict):
            return [], [{"index": -1, "message": "the body must be a JSON object"}]
        changes = body.get("changes")
        base = body.get("base")
        if not isinstance(changes, list):
            errors.append({"index": -1, "message": "'changes' must be a list"})
            changes = []
        if not isinstance(base, dict):
            errors.append({"index": -1, "message": "'base' must be an object of file -> sha256"})
        allowed_rel = {self.rel_of_kind(k) for k in kinds} | {POSES_REL}
        if isinstance(base, dict):
            for f in base:
                if f not in allowed_rel:
                    errors.append({"index": -1, "message": f"base names a file the editor may not write: {f}"})
        item_ids = None
        ok: list[dict] = []
        for i, ch in enumerate(changes):
            def bad(msg: str) -> None:
                errors.append({"index": i, "message": msg})

            if not isinstance(ch, dict):
                bad("a change must be an object")
                continue
            level, kind = ch.get("level"), ch.get("kind")
            if not isinstance(kind, str) or not KIND_ID.match(kind) or kind not in kinds:
                bad(f"unknown kind {kind!r}")
                continue
            if level == 1:
                field = ch.get("field")
                extra = set(ch) - {"level", "kind", "field", "seat", "family", "value"}
                if extra:
                    bad(f"unknown keys {sorted(extra)}")
                    continue
                if field == "seat":
                    s, v = ch.get("seat"), ch.get("value")
                    if not isinstance(s, int) or isinstance(s, bool) or s < 0:
                        bad("'seat' must be a seat number")
                        continue
                    if not (isinstance(v, list) and len(v) == 3 and all(_is_num(x) for x in v)):
                        bad("a seat value is [right, up, front] in blocks")
                        continue
                    if any(abs(x) > POINT_BOUND for x in v):
                        bad(f"a seat point lies within [-{POINT_BOUND:g}, {POINT_BOUND:g}] blocks")
                        continue
                elif field in ("pose", "poseByFamily"):
                    if field == "poseByFamily":
                        fam = ch.get("family")
                        if not isinstance(fam, str) or not FAMILY_ID.match(fam):
                            bad("'family' must be a family name such as Sword")
                            continue
                    msg = _check_pose(ch.get("value"))
                    if msg:
                        bad(msg)
                        continue
                else:
                    bad(f"field {field!r} is not writable (only seat, pose, poseByFamily)")
                    continue
                ok.append(dict(ch, _file=self.rel_of_kind(kind), _index=i))
            elif level == 2:
                item = ch.get("itemId")
                extra = set(ch) - {"level", "kind", "itemId", "value", "remove"}
                if extra:
                    bad(f"unknown keys {sorted(extra)}")
                    continue
                if not isinstance(item, str) or not ITEM_ID.match(item):
                    bad("'itemId' must be an item id")
                    continue
                if item_ids is None:
                    item_ids = self._item_ids() if self._item_ids else None
                if item_ids is not None and item not in item_ids:
                    bad(f"{item} is not an exhibit's item id")
                    continue
                if ch.get("remove") is True:
                    if "value" in ch:
                        bad("a removal carries no value")
                        continue
                else:
                    msg = _check_entry(ch.get("value"))
                    if msg:
                        bad(msg)
                        continue
                ok.append(dict(ch, _file=POSES_REL, _index=i))
            else:
                bad("'level' must be 1 or 2")
        return ok, errors

    # ---- save

    def save(self, body, dry_run: bool = False) -> dict:
        kinds = self.kind_ids()
        ok, errors = self._validate(body, kinds)
        if errors:
            raise SaveRefused(400, {"ok": False, "errors": errors})
        base = body["base"]
        by_file: dict[str, list[dict]] = {}
        for ch in ok:
            by_file.setdefault(ch["_file"], []).append(ch)
        missing = [f for f in by_file if f not in base]
        if missing:
            raise SaveRefused(400, {"ok": False, "errors": [
                {"index": -1, "message": f"base must name every file the changes touch: {f}"} for f in missing]})
        # conflicts
        current: dict[str, bytes | None] = {}
        conflicts = []
        for f in by_file:
            path = self._path_of(f, kinds)
            data = path.read_bytes() if path.is_file() else None
            current[f] = data
            actual = sha256(data) if data is not None else None
            if base.get(f) != actual:
                conflicts.append({"file": f, "expected": base.get(f), "actual": actual})
        if conflicts:
            raise SaveRefused(409, {"ok": False, "conflicts": conflicts})
        # compute every file before writing any
        results = []
        outputs: dict[str, bytes | None] = {}
        errors = []
        for f, chs in by_file.items():
            try:
                if f == POSES_REL:
                    new, n, inserted = self._poses_bytes(current[f], chs, kinds)
                else:
                    patch = KindPatch(current[f])
                    for ch in chs:
                        try:
                            patch.apply(ch)
                        except ValueError as e:
                            errors.append({"index": ch["_index"], "message": str(e)})
                    new, n, inserted = patch.result(), patch.numbers_changed, patch.inserted
            except ValueError as e:
                errors.append({"index": chs[0]["_index"], "message": f"{f}: {e}"})
                continue
            outputs[f] = new
            old = current[f]
            changed = new is not None and new != old
            entry = {"file": f, "sha256": sha256(new) if new is not None else (sha256(old) if old else None),
                     "numbersChanged": n, "inserted": inserted, "written": changed and not dry_run}
            if dry_run:
                entry["diff"] = unified_diff(f, old, new)
            results.append(entry)
        if errors:
            raise SaveRefused(400, {"ok": False, "errors": errors})
        if not dry_run:
            self._write_all({f: outputs[f] for f in outputs if outputs[f] is not None and outputs[f] != current[f]},
                            kinds, current)
        out = {"ok": True, "files": results}
        if dry_run:
            out["dryRun"] = True
        return out

    def _path_of(self, rel: str, kinds: dict[str, Path]) -> Path:
        if rel == POSES_REL:
            path = self.poses
        else:
            kind = rel[len(FIXTURES_REL) + 1:-len(".json")]
            path = kinds[kind]
        if not self.allowed(path) and not (rel == POSES_REL):
            raise SaveRefused(403, {"ok": False, "errors": [{"index": -1, "message": f"not writable: {rel}"}]})
        return path

    def _write_all(self, outputs: dict[str, bytes], kinds: dict[str, Path], originals: dict[str, bytes | None]) -> None:
        """Every file goes to `<file>.tmp` first, then each is swapped in with os.replace. If a swap fails, the files
        already swapped get their old bytes back, so a save lands whole or not at all."""
        temps = []
        done: list[tuple[Path, str]] = []
        try:
            for rel, data in outputs.items():
                path = self._path_of(rel, kinds)
                if not self.allowed(path):
                    raise SaveRefused(403, {"ok": False, "errors": [{"index": -1, "message": f"not writable: {rel}"}]})
                path.parent.mkdir(exist_ok=True)
                tmp = path.with_name(path.name + ".tmp")
                tmp.write_bytes(data)
                temps.append((tmp, path, rel))
            for tmp, path, rel in temps:
                _replace(tmp, path)
                done.append((path, rel))
        except BaseException as e:
            failed = []
            for path, rel in reversed(done):
                try:
                    old = originals.get(rel)
                    if old is None:
                        path.unlink()
                    else:
                        back = path.with_name(path.name + ".tmp")
                        back.write_bytes(old)
                        _replace(back, path)
                except OSError:
                    failed.append(rel)
            if failed:
                raise SaveRefused(500, {"ok": False, "errors": [{"index": -1, "message":
                    f"save failed ({e}) and these files could not be put back: {failed}"}]}) from e
            if isinstance(e, OSError):
                raise SaveRefused(500, {"ok": False, "errors": [{"index": -1, "message":
                    f"save failed, nothing changed: {e}"}]}) from e
            raise
        finally:
            for tmp, _, _ in temps:
                if tmp.exists():
                    tmp.unlink()

    def _poses_bytes(self, old: bytes | None, chs: list[dict], kinds: dict[str, Path]):
        entries: dict[tuple, dict] = {}
        order_extra = []
        if old is not None:
            _, text = _split_bom(old)
            data = json.loads(text)
            if not isinstance(data, dict) or data.get("schema") != 1 or not isinstance(data.get("poses"), list):
                raise ValueError("Poses/core.json is not {schema: 1, poses: [...]}; it is left as it is")
            for e in data["poses"]:
                if isinstance(e, dict) and isinstance(e.get("kind"), str) and isinstance(e.get("itemId"), str):
                    entries.setdefault((e["kind"], e["itemId"]), _clean_entry(e))
                else:
                    order_extra.append(e)
            if order_extra:
                raise ValueError("Poses/core.json has entries without kind and itemId; it is left as it is")
        before = copy.deepcopy(entries)
        inserted = []
        for ch in chs:
            key = (ch["kind"], ch["itemId"])
            if ch.get("remove") is True:
                entries.pop(key, None)
                continue
            v = ch["value"]
            e = dict(entries.get(key) or {"kind": key[0], "itemId": key[1]})
            e["offset"] = list(v.get("offset", e.get("offset", [0, 0, 0])))
            for k in ("pitch", "yaw", "roll", "scale"):
                e[k] = v.get(k, e.get(k, 0))
            entries[key] = _clean_entry(e)
        # an entry equal to its seeds reverts to inherited (4.8)
        for key in list(entries):
            if self._is_seed(entries[key], kinds):
                entries.pop(key)
        for key in entries:
            if key not in before:
                inserted.append(f"poses[{key[0]}/{key[1]}]")
        n = 0
        for key in set(before) | set(entries):
            a, b = before.get(key), entries.get(key)
            if a != b:
                n += 1
        if old is None and not entries:
            return None, 0, []
        if entries == before and old is not None:
            return old, 0, []
        eol = self._eol()
        rows = [entries[k] for k in sorted(entries)]
        return render_poses(rows, eol), n, inserted

    def _is_seed(self, e: dict, kinds: dict[str, Path]) -> bool:
        if any(v != 0 for v in e["offset"]) or e["scale"] != 0:
            return False
        path = kinds.get(e["kind"])
        kind = {}
        if path is not None:
            try:
                kind = json.loads(_split_bom(path.read_bytes())[1])
            except (OSError, ValueError):
                kind = {}
        show = kind.get("show")
        if show == "posed":
            seed = pose_for(kind, family_of(e["itemId"]))
        elif show == "specimen":
            seed = pose_for(kind, None) if isinstance(kind.get("pose"), dict) else {k: 0.0 for k in POSE_KEYS}
        else:
            seed = {k: 0.0 for k in POSE_KEYS}
        return all(jt.same_number(seed[k], e[k], 2) for k in ("pitch", "yaw", "roll"))

    def _eol(self) -> str:
        ref = self.fixtures / "sword_hanger.json"
        try:
            return jt.eol_of(ref.read_bytes().decode("utf-8", "replace"))
        except OSError:
            for p in self.kind_ids().values():
                return jt.eol_of(p.read_bytes().decode("utf-8", "replace"))
        return "\n"


def _replace(src: Path, dst: Path, tries: int = 20) -> None:
    """os.replace, retried briefly: OneDrive or a virus scanner can hold a file for a moment on Windows."""
    for i in range(tries):
        try:
            os.replace(src, dst)
            return
        except PermissionError:
            if i == tries - 1:
                raise
            time.sleep(0.05)


def _check_pose(v) -> str | None:
    if not isinstance(v, dict) or not v:
        return "a pose value is an object of pitch, yaw, roll, scale"
    extra = set(v) - set(POSE_KEYS)
    if extra:
        return f"a pose has only pitch, yaw, roll, scale (not {sorted(extra)})"
    for k, x in v.items():
        if not _is_num(x):
            return f"pose.{k} must be a number"
        if k == "scale":
            if x != 0 and not (SCALE_MIN <= x <= SCALE_MAX):
                return f"scale is 0 (not set) or lies in [{SCALE_MIN}, {SCALE_MAX:g}]"
        elif abs(x) > ANGLE_BOUND:
            return f"pose.{k} lies in [-360, 360] degrees"
    return None


def _check_entry(v) -> str | None:
    if not isinstance(v, dict):
        return "a Level 2 value is an object of offset, pitch, yaw, roll, scale"
    extra = set(v) - {"offset", "pitch", "yaw", "roll", "scale"}
    if extra:
        return f"a Level 2 entry has only offset, pitch, yaw, roll, scale (not {sorted(extra)})"
    off = v.get("offset", [0, 0, 0])
    if not (isinstance(off, list) and len(off) == 3 and all(_is_num(x) for x in off)):
        return "offset is [right, up, front] in blocks"
    if any(abs(x) > OFFSET_BOUND for x in off):
        return "each offset lies in [-4, 4] blocks"
    rest = {k: v[k] for k in ("pitch", "yaw", "roll", "scale") if k in v}
    return _check_pose(rest) if rest else None


def unified_diff(rel: str, old: bytes | None, new: bytes | None) -> str:
    a = (old or b"").decode("utf-8", "replace").splitlines(keepends=True)
    b = (new or b"").decode("utf-8", "replace").splitlines(keepends=True)
    return "".join(difflib.unified_diff(a, b, "a/" + rel, "b/" + rel))
