import json
import tempfile
import unittest
from pathlib import Path

from helpers import REPO, TOOL

from exhibit_editor import config
from exhibit_editor.config import AppConfig


class TestConfig(unittest.TestCase):
    def test_default_paths(self):
        self.assertEqual(config.repo_root(), REPO)
        self.assertEqual(config.tool_dir(), TOOL)
        self.assertTrue((config.default_resources() / "Server" / "Aetherhaven" / "Museum").is_dir())
        self.assertEqual(config.config_path(), TOOL / "exhibit_editor_config.json")
        self.assertTrue(str(config.default_assets_zip()).endswith("Assets.zip"))

    def test_load_missing_or_broken_gives_defaults(self):
        d = Path(tempfile.mkdtemp())
        self.assertEqual(AppConfig.load(d / "none.json"), AppConfig())
        (d / "bad.json").write_text("{nope", encoding="utf-8")
        self.assertEqual(AppConfig.load(d / "bad.json"), AppConfig())

    def test_save_round_trip_keeps_unknown_keys(self):
        d = Path(tempfile.mkdtemp())
        cfg = AppConfig.from_dict({"snapTurn": 5, "lastExhibit": "a/b#0", "looked": ["x", 3], "future": {"k": 1}})
        cfg.save(d / "c.json")
        text = (d / "c.json").read_text(encoding="utf-8")
        self.assertTrue(text.endswith("}\n"))
        self.assertEqual(json.loads(text)["future"], {"k": 1})
        back = AppConfig.load(d / "c.json")
        self.assertEqual((back.snapTurn, back.lastExhibit, back.looked), (5.0, "a/b#0", ["x"]))


if __name__ == "__main__":
    unittest.main()


class TestRoomChoice(unittest.TestCase):
    def test_room_toggle_per_kind_and_radius_survive_a_save(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "cfg.json"
            AppConfig.from_dict({"roomByKind": {"hoist_winch": False, "sword_hanger": True}, "roomRadius": 9}).save(p)
            back = AppConfig.load(p).to_dict()
            self.assertEqual(back["roomByKind"], {"hoist_winch": False, "sword_hanger": True})
            self.assertEqual(back["roomRadius"], 9)
