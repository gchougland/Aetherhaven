"""The asset index and resolver: the mod's resources first, then the release Assets.zip (read only, never extracted).

Mod files are always read fresh from disk (the page re-reads after a save); only zip entries are cached.
Ids follow render.md part 2 and 4: an item id is the base name of `Server/Item/Items/**/<id>.json`, a ModelAsset id the
base name of `Server/Models/**/<id>.json`; model, texture and animation paths in the JSON are relative to `Common/`.
"""

from __future__ import annotations

import json
import threading
import zipfile
from collections import OrderedDict
from pathlib import Path

ITEMS_PREFIX = "Server/Item/Items/"
MODELS_PREFIX = "Server/Models/"
LANG_PREFIX = "Server/Languages/en-US/"
GRADIENTS = "Cosmetics/CharacterCreator/GradientSets.json"
FACE_KEYS = ("top", "bottom", "north", "south", "east", "west")


def merge(parent: dict, child: dict) -> dict:
    """Child fields replace the parent's; nested objects merge field by field (render.md 2: Rock_Gem_Ruby)."""
    out = dict(parent)
    for k, v in child.items():
        if isinstance(v, dict) and isinstance(out.get(k), dict):
            out[k] = merge(out[k], v)
        else:
            out[k] = v
    return out


def _common(path) -> str | None:
    if not isinstance(path, str) or not path.strip():
        return None
    p = path.strip().replace("\\", "/").lstrip("/")
    return p if p.startswith("Common/") else "Common/" + p


def _texture_of(v) -> str | None:
    """A texture field is a path, or a list of {Texture, Weight}: the first entry is drawn."""
    if isinstance(v, str):
        return v
    if isinstance(v, list) and v:
        first = v[0]
        if isinstance(first, dict):
            return first.get("Texture")
        if isinstance(first, str):
            return first
    return None


def safe_rel(path: str) -> str | None:
    """A forward-slash relative path with no '..', no drive, no backslash; else None."""
    if not isinstance(path, str) or not path or "\\" in path or ":" in path or "\x00" in path:
        return None
    if path.startswith("/"):
        return None
    parts = path.split("/")
    if any(p in ("..", ".", "") or p != p.strip() for p in parts):
        return None
    return path


class Assets:
    def __init__(self, resources: Path, assets_zip: Path | None, packs: list[Path] | None = None) -> None:
        self.resources = Path(resources).resolve()
        self.zip_path = Path(assets_zip).resolve() if assets_zip and Path(assets_zip).is_file() else None
        self.packs = [Path(p).resolve() for p in (packs or []) if Path(p).is_dir()]
        # p3-rooms: the mod's optional sub-packs (subplugin-assets/<Sub>/, beside src/main/resources) hold items a
        # museum may show (Gaia's Draught and the other town remedies); read after the main resources, never written
        root = self.resources.parent.parent.parent if self.resources.as_posix().lower().endswith("src/main/resources") else None
        sub = root / "subplugin-assets" if root else None
        self.subpacks = sorted(p for p in sub.iterdir() if p.is_dir()) if sub and sub.is_dir() else []
        self._lock = threading.RLock()
        self._zip: zipfile.ZipFile | None = None
        self._zip_names: set[str] = set()
        self._zip_items: dict[str, str] = {}
        self._zip_models: dict[str, str] = {}
        self._zip_cache: OrderedDict[str, bytes] = OrderedDict()
        self._zip_cache_bytes = 0
        self._zip_lang: dict[str, str] | None = None
        self._gradients: list | None = None
        if self.zip_path:
            self._zip = zipfile.ZipFile(self.zip_path)
            for n in self._zip.namelist():
                self._zip_names.add(n)
                if n.endswith(".json"):
                    if n.startswith(ITEMS_PREFIX):
                        self._zip_items.setdefault(n.rsplit("/", 1)[1][:-5], n)
                    elif n.startswith(MODELS_PREFIX):
                        self._zip_models.setdefault(n.rsplit("/", 1)[1][:-5], n)

    # ------------------------------------------------------------ raw files

    def _zip_read(self, name: str) -> bytes | None:
        if self._zip is None or name not in self._zip_names:
            return None
        with self._lock:
            data = self._zip_cache.get(name)
            if data is not None:
                self._zip_cache.move_to_end(name)
                return data
            data = self._zip.read(name)
            self._zip_cache[name] = data
            self._zip_cache_bytes += len(data)
            while self._zip_cache_bytes > 128 * 1024 * 1024 and len(self._zip_cache) > 1:
                _, old = self._zip_cache.popitem(last=False)
                self._zip_cache_bytes -= len(old)
            return data

    def read(self, rel: str) -> tuple[bytes, str] | None:
        """Bytes of `rel` (e.g. `Common/Icons/...png`) and where they came from ("mod" or "zip"); None if absent."""
        rel = safe_rel(rel)
        if rel is None:
            return None
        p = (self.resources / rel)
        try:
            rp = p.resolve()
            if rp.is_file() and str(rp).lower().startswith(str(self.resources).lower()):
                return rp.read_bytes(), "mod"
        except OSError:
            pass
        for sp in self.subpacks:
            q = sp / rel
            if q.is_file():
                return q.read_bytes(), "mod"
        data = self._zip_read(rel)
        if data is not None:
            return data, "zip"
        return None

    def exists(self, rel: str | None) -> bool:
        if not rel:
            return False
        rel2 = safe_rel(rel)
        if rel2 is None:
            return False
        if (self.resources / rel2).is_file() or any((sp / rel2).is_file() for sp in self.subpacks):
            return True
        return rel2 in self._zip_names

    @staticmethod
    def _json(data: bytes):
        return json.loads(data.decode("utf-8-sig"))

    # ------------------------------------------------------------ indexes (mod side rebuilt on demand)

    def refresh(self) -> None:
        """Forget the mod's id -> file indexes (file contents are never cached); the catalog calls this each time."""
        with self._lock:
            self._mod_idx = {}

    def _mod_index(self, prefix: str) -> dict[str, Path]:
        with self._lock:
            cache = getattr(self, "_mod_idx", None)
            if cache is None:
                cache = self._mod_idx = {}
            if prefix in cache:
                return cache[prefix]
            out: dict[str, Path] = {}
            for base in [self.resources] + self.subpacks:
                root = base / prefix
                if root.is_dir():
                    for p in sorted(root.rglob("*.json")):
                        out.setdefault(p.stem, p)
            cache[prefix] = out
            return out

    def _load(self, kind: str, ident: str) -> tuple[dict, str] | None:
        """The raw JSON of an item or a ModelAsset, and its path; mod first, then zip."""
        prefix = ITEMS_PREFIX if kind == "item" else MODELS_PREFIX
        mod = self._mod_index(prefix).get(ident)
        if mod is not None:
            try:
                base = next((b for b in [self.resources] + self.subpacks if mod.is_relative_to(b)), self.resources)
                return self._json(mod.read_bytes()), mod.relative_to(base).as_posix()
            except (OSError, ValueError):
                return None
        name = (self._zip_items if kind == "item" else self._zip_models).get(ident)
        if name:
            data = self._zip_read(name)
            if data is not None:
                try:
                    return self._json(data), name
                except ValueError:
                    return None
        return None

    def merged(self, kind: str, ident: str) -> tuple[dict, list[str], str] | None:
        """The Parent chain folded in, the parent ids, and the asset's own file."""
        got = self._load(kind, ident)
        if got is None:
            return None
        data, path = got
        chain = [data]
        parents: list[str] = []
        seen = {ident}
        cur = data
        while isinstance(cur.get("Parent"), str) and cur["Parent"] not in seen and len(parents) < 16:
            pid = cur["Parent"]
            seen.add(pid)
            parents.append(pid)
            pg = self._load(kind, pid)
            if pg is None:
                break
            cur = pg[0]
            chain.append(cur)
        out: dict = {}
        for d in reversed(chain):
            out = merge(out, d)
        return out, parents, path

    # ------------------------------------------------------------ names

    def _lang_from(self, rel_files: list[tuple[str, bytes]]) -> dict[str, str]:
        out: dict[str, str] = {}
        for rel, data in rel_files:
            stem = rel.rsplit("/", 1)[-1][:-len(".lang")]
            for line in data.decode("utf-8-sig", "replace").splitlines():
                s = line.strip()
                if not s or s.startswith("#") or "=" not in s:
                    continue
                k, v = s.split("=", 1)
                out.setdefault(f"{stem}.{k.strip()}", v.strip())
        return out

    def lang(self) -> dict[str, str]:
        """Every en-US key: the mod's files (fresh), then the zip's (cached)."""
        mod_dir = self.resources / LANG_PREFIX
        mod_files = []
        if mod_dir.is_dir():
            for p in sorted(mod_dir.glob("*.lang")):
                mod_files.append((p.name, p.read_bytes()))
        for sp in self.subpacks:
            d = sp / LANG_PREFIX
            if d.is_dir():
                for p in sorted(d.glob("*.lang")):
                    mod_files.append((p.name, p.read_bytes()))
        out = self._lang_from(mod_files)
        if self._zip_lang is None:
            files = []
            for n in sorted(self._zip_names):
                if n.startswith(LANG_PREFIX) and n.endswith(".lang") and n.count("/") == 3:
                    files.append((n, self._zip_read(n) or b""))
            self._zip_lang = self._lang_from(files)
        for k, v in self._zip_lang.items():
            out.setdefault(k, v)
        return out

    def name_of(self, item_id: str, lang: dict[str, str], lang_key: str | None = None) -> str:
        if lang_key and lang_key in lang:
            return lang[lang_key]
        k = f"server.items.{item_id}.name"
        if k in lang:
            return lang[k]
        suffix = f".items.{item_id}.name"
        for key, v in lang.items():
            if key.endswith(suffix):
                return v
        return item_id

    # ------------------------------------------------------------ resolve

    def resolve_item(self, item_id: str, lang: dict[str, str] | None = None, lang_key: str | None = None) -> dict | None:
        got = self.merged("item", item_id)
        if got is None:
            return None
        d, parents, path = got
        lang = lang if lang is not None else self.lang()
        icon = _common(d.get("Icon"))
        model = _common(d.get("Model"))
        texture = _common(_texture_of(d.get("Texture")))
        scale = d.get("Scale")
        item_scale = float(scale) if isinstance(scale, (int, float)) and not isinstance(scale, bool) and scale > 0 else 1.0
        bt = d.get("BlockType") if isinstance(d.get("BlockType"), dict) else None
        block = self._block_of(bt) if bt else None
        plain = model is None and bt is not None and (block is None or block.get("model") is None)
        name_key = lang_key
        if not name_key:
            tp = d.get("TranslationProperties")
            if isinstance(tp, dict) and isinstance(tp.get("Name"), str):
                name_key = tp["Name"]
        return {
            "id": item_id,
            "name": self.name_of(item_id, lang, name_key),
            "icon": ("/asset/" + icon) if icon and self.exists(icon) else None,
            "model": model,
            "texture": texture,
            "itemScale": item_scale,
            "droppedAnimation": _common(d.get("DroppedItemAnimation")),
            "plainBlock": plain,
            "block": block,
            "parents": parents,
            "file": path,
        }

    def _block_of(self, bt: dict) -> dict:
        model = _common(bt.get("CustomModel"))
        tex = _common(_texture_of(bt.get("CustomModelTexture")))
        ms = bt.get("CustomModelScale")
        faces = None
        textures = bt.get("Textures")
        # A cube block has faces; so does a CubeWithModel block (an ore: the stone cube under the ore model) and a Cube
        # block with an overlay model (Rock_Volcanic_Cracked_Lava: the rock cube under its lava cracks).
        cube_too = model is None or bt.get("DrawType") in ("CubeWithModel", "Cube")
        if cube_too and isinstance(textures, list) and textures and isinstance(textures[0], dict):
            t = textures[0]
            f = {k: None for k in FACE_KEYS}
            spec = [("All", FACE_KEYS), ("Sides", ("north", "south", "east", "west")),
                    ("UpDown", ("top", "bottom")), ("Top", ("top",)), ("Up", ("top",)), ("Bottom", ("bottom",)),
                    ("Down", ("bottom",)), ("North", ("north",)), ("South", ("south",)), ("East", ("east",)),
                    ("West", ("west",))]
            for key, targets in spec:
                if isinstance(t.get(key), str):
                    for face in targets:
                        f[face] = _common(t[key])
            faces = f
        return {
            "model": model,
            "texture": tex,
            "modelScale": float(ms) if isinstance(ms, (int, float)) and not isinstance(ms, bool) and ms > 0 else 1.0,
            "cube": model is None,
            "drawType": bt.get("DrawType"),
            "variantRotation": bt.get("VariantRotation"),
            "faces": faces,
            "opacity": bt.get("Opacity") if isinstance(bt.get("Opacity"), str) else None,
        }

    def resolve_block(self, block_item_id: str) -> dict | None:
        got = self.merged("item", block_item_id)
        if got is None:
            return None
        d, parents, path = got
        bt = d.get("BlockType") if isinstance(d.get("BlockType"), dict) else {}
        b = self._block_of(bt)
        return {"id": block_item_id, "model": b["model"], "texture": b["texture"], "modelScale": b["modelScale"],
                "variantRotation": b["variantRotation"], "cube": b["cube"], "faces": b["faces"],
                "drawType": b["drawType"], "opacity": b["opacity"], "parents": parents,
                "file": path}

    def resolve_model(self, model_id: str) -> dict | None:
        got = self.merged("model", model_id)
        if got is None:
            return None
        d, parents, path = got
        anims = {}
        sets = d.get("AnimationSets")
        if isinstance(sets, dict):
            for name, s in sets.items():
                lst = s.get("Animations") if isinstance(s, dict) else None
                if isinstance(lst, list) and lst and isinstance(lst[0], dict) and lst[0].get("Animation"):
                    anims[name] = _common(lst[0]["Animation"])
        gradient = None
        gs, gid = d.get("GradientSet"), d.get("GradientId")
        if isinstance(gs, str) and gid is not None:
            gradient = {"set": gs, "id": str(gid), "texture": self._gradient_texture(gs, str(gid))}
        scale = d.get("Scale")
        # m2-scale: the model's HitBox, which the game fits a live creature to its box with (ShowHabitat.fitScale)
        hit = None
        hb = d.get("HitBox")
        if isinstance(hb, dict) and isinstance(hb.get("Min"), dict) and isinstance(hb.get("Max"), dict):
            try:
                hit = {"min": [float(hb["Min"].get(a, 0)) for a in "XYZ"], "max": [float(hb["Max"].get(a, 0)) for a in "XYZ"]}
            except (TypeError, ValueError):
                hit = None
        return {
            "id": model_id,
            "hitBox": hit,
            "model": _common(d.get("Model")),
            "texture": _common(_texture_of(d.get("Texture"))),
            "scale": float(scale) if isinstance(scale, (int, float)) and not isinstance(scale, bool) and scale > 0 else 1.0,
            "animations": anims,
            "gradient": gradient,
            "parents": parents,
            "file": path,
        }

    def _gradient_texture(self, set_id: str, grad_id: str) -> str | None:
        if self._gradients is None:
            got = self.read(GRADIENTS)
            try:
                self._gradients = self._json(got[0]) if got else []
            except ValueError:
                self._gradients = []
        for s in self._gradients if isinstance(self._gradients, list) else []:
            if isinstance(s, dict) and s.get("Id") == set_id:
                g = (s.get("Gradients") or {}).get(grad_id)
                if isinstance(g, dict):
                    return _common(g.get("Texture"))
        return None
