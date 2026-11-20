"""Shared test helpers: temporary resource trees built from copies of real kind files. Nothing is written in the repo."""

from __future__ import annotations

import hashlib
import json
import shutil
import tempfile
from pathlib import Path

TESTS = Path(__file__).resolve().parent
FIXTURES = TESTS / "fixtures"
TOOL = TESTS.parent
REPO = TOOL.parents[1]
REAL_RESOURCES = REPO / "src" / "main" / "resources"
REAL_MUSEUM = REAL_RESOURCES / "Server" / "Aetherhaven" / "Museum"
FIX_REL = "Server/Aetherhaven/Museum/Fixtures"
POSES_REL = "Server/Aetherhaven/Museum/Poses/core.json"


def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def with_eol(data: bytes, eol: bytes) -> bytes:
    """The fixture with one line ending throughout (git may check the copies out either way)."""
    return data.replace(b"\r\n", b"\n").replace(b"\n", eol)


class TempResources:
    """A throw-away `<tmp>/repo/src/main/resources` holding the given kind files and a wing naming the items."""

    def __init__(self, kinds: dict[str, bytes], items: list[str] | None = None, marker: bool = False) -> None:
        self.tmp = Path(tempfile.mkdtemp(prefix="exhibit_editor_test_"))
        self.repo = self.tmp / "repo"
        self.resources = self.repo / "src" / "main" / "resources"
        self.museum = self.resources / "Server" / "Aetherhaven" / "Museum"
        self.fixtures = self.museum / "Fixtures"
        self.fixtures.mkdir(parents=True)
        (self.museum / "Wings").mkdir()
        (self.museum / "Rooms").mkdir()
        for k, data in kinds.items():
            (self.fixtures / f"{k}.json").write_bytes(data)
        items = items or ["Weapon_Sword_Mithril", "Weapon_Sword_Iron", "Fish_Snapjaw_Item", "Tool_Axe_Iron",
                          "Aetherhaven_Festival_Ticket_Spring"]
        wing = {"schema": 1, "id": "test", "exhibits": [{"itemId": i, "fixture": "x"} for i in items]}
        (self.museum / "Wings" / "test.json").write_text(json.dumps(wing), encoding="utf-8")
        if marker:
            m = self.repo / "src/main/java/com/hexvane/aetherhaven/museum/MuseumPoses.java"
            m.parent.mkdir(parents=True)
            m.write_text("// marker\n", encoding="utf-8")

    def kind(self, k: str) -> Path:
        return self.fixtures / f"{k}.json"

    def snapshot(self) -> dict[str, bytes]:
        return {str(p.relative_to(self.tmp)): p.read_bytes() for p in self.tmp.rglob("*") if p.is_file()}

    def base(self, *kinds: str, poses: bool = False) -> dict:
        b = {f"{FIX_REL}/{k}.json": sha(self.kind(k).read_bytes()) for k in kinds}
        if poses:
            p = self.museum / "Poses" / "core.json"
            b[POSES_REL] = sha(p.read_bytes()) if p.is_file() else None
        return b

    def close(self) -> None:
        shutil.rmtree(self.tmp, ignore_errors=True)


def fixture(name: str, eol: bytes = b"\r\n") -> bytes:
    return with_eol((FIXTURES / f"{name}.json").read_bytes(), eol)


def changed_lines(a: bytes, b: bytes) -> list[tuple[bytes, bytes]]:
    la, lb = a.split(b"\n"), b.split(b"\n")
    assert len(la) == len(lb), "line count changed"
    return [(x, y) for x, y in zip(la, lb) if x != y]
