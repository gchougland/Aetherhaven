"""Paths and the tool's own settings file, in the shape of the other editors' config.py."""

from __future__ import annotations

import json
import os
from dataclasses import asdict, dataclass, field
from pathlib import Path

MUSEUM_REL = Path("src/main/resources/Server/Aetherhaven/Museum")


def repo_root() -> Path:
    # exhibit_editor/config.py -> parents[4] = repo (tools/museum-exhibit-editor/src/exhibit_editor)
    here = Path(__file__).resolve()
    return here.parents[4]


def tool_dir() -> Path:
    return Path(__file__).resolve().parents[2]


def default_resources() -> Path:
    env = os.environ.get("AETHERHAVEN_MUSEUM_RESOURCES")
    if env:
        return Path(env)
    root = repo_root()
    if (root / MUSEUM_REL).is_dir():
        return root / "src/main/resources"
    for p in Path(__file__).resolve().parents:
        if (p / MUSEUM_REL).is_dir():
            return p / "src/main/resources"
    return root / "src/main/resources"


def default_assets_zip() -> Path | None:
    env = os.environ.get("AETHERHAVEN_HYTALE_ASSETS")
    if env:
        return Path(env)
    appdata = os.environ.get("APPDATA")
    if not appdata:
        return None
    return Path(appdata) / "Hytale/install/release/package/game/latest/Assets.zip"


def default_seat_dump() -> Path | None:
    env = os.environ.get("AETHERHAVEN_MUSEUM_SEAT_DUMP")
    return Path(env) if env else None


def default_packs() -> list[Path]:
    env = os.environ.get("AETHERHAVEN_MUSEUM_PACKS")
    return [Path(p) for p in env.split(os.pathsep) if p.strip()] if env else []


def config_path() -> Path:
    return tool_dir() / "exhibit_editor_config.json"


@dataclass
class AppConfig:
    snapMove: float = 1 / 32
    snapTurn: float = 15.0
    snapScale: float = 0.05
    lastExhibit: str | None = None
    view: str = "visitor"
    looked: list = field(default_factory=list)
    extra: dict = field(default_factory=dict)  # keys the page adds that this version does not name

    @classmethod
    def load(cls, path: Path | None = None) -> "AppConfig":
        p = path or config_path()
        try:
            data = json.loads(p.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return cls()
        return cls.from_dict(data)

    @classmethod
    def from_dict(cls, data) -> "AppConfig":
        cfg = cls()
        if not isinstance(data, dict):
            return cfg
        for k, v in data.items():
            if k == "extra":
                continue
            if k in ("snapMove", "snapTurn", "snapScale"):
                if isinstance(v, (int, float)) and not isinstance(v, bool) and v >= 0:
                    setattr(cfg, k, float(v))
            elif k == "lastExhibit":
                cfg.lastExhibit = v if isinstance(v, str) else None
            elif k == "view":
                if isinstance(v, str):
                    cfg.view = v
            elif k == "looked":
                if isinstance(v, list):
                    cfg.looked = [x for x in v if isinstance(x, str)]
            else:
                cfg.extra[k] = v
        return cfg

    def to_dict(self) -> dict:
        d = asdict(self)
        extra = d.pop("extra")
        d.update(extra)
        return d

    def save(self, path: Path | None = None) -> None:
        p = path or config_path()
        p.write_text(json.dumps(self.to_dict(), indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
