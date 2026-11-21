"""The room context's server side: a room's prefab blocks and their resolved definitions (read only)."""

import json
import os
import shutil
import tempfile
import unittest
from pathlib import Path

from helpers import REAL_RESOURCES

from exhibit_editor.assets import Assets
from exhibit_editor.config import default_assets_zip
from exhibit_editor.roomprefab import RoomPrefabs


class TestRoomPrefab(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        z = default_assets_zip()
        cls.assets = Assets(REAL_RESOURCES, z if z and z.is_file() else None)
        cls.rp = RoomPrefabs(REAL_RESOURCES, cls.assets)

    def test_reef_room_blocks_are_room_cells(self):
        got = self.rp.get("core_angler_reef")
        self.assertEqual(got["prefab"], "Server/Prefabs/Museum/Room_Angler_Reef.prefab.json")
        at = {(b["x"], b["y"], b["z"]): b for b in got["blocks"]}
        self.assertEqual(at[(7, 1, 4)]["name"], "Aetherhaven_Museum_Hoist_Winch")
        self.assertEqual(at[(7, 1, 4)]["rotation"], 3)
        self.assertEqual(at[(7, 2, 4)]["name"], "Deco_Iron_Chain_Small")
        self.assertEqual(at[(5, 5, 4)]["name"], "Aetherhaven_Museum_Sling_Chain")
        self.assertTrue(any(b.get("filler") for b in got["blocks"]))
        self.assertEqual(got["fluids"], [])
        self.assertIn("Aetherhaven_Museum_Hoist_Winch", got["defs"])

    @unittest.skipUnless(default_assets_zip() and default_assets_zip().is_file(), "needs the release Assets.zip")
    def test_every_block_resolves_with_opacity(self):
        got = self.rp.get("core_angler_reef")
        self.assertEqual(got["unresolved"], [])
        self.assertEqual(got["defs"]["Rock_Slate_Brick"]["opacity"] in (None, "Solid"), True)
        self.assertTrue(got["defs"]["Rock_Slate_Brick"]["faces"]["top"])
        self.assertTrue(got["defs"]["Wood_Darkwood_Beam"]["model"].endswith(".blockymodel"))
        # a Cube with an overlay model keeps its cube faces
        lava = got["defs"]["Rock_Volcanic_Cracked_Lava"]
        self.assertTrue(lava["model"] and lava["faces"])

    def test_annex_uses_base_room_and_bad_ids_are_refused(self):
        self.assertEqual(self.rp.get("core_receiving_room#1")["room"], "core_receiving_room")
        for bad in ("../x", "nope", "a/b", ""):
            self.assertIsNone(self.rp.get(bad))

    def test_cached_until_the_prefab_changes_and_fluids_are_read(self):
        tmp = Path(tempfile.mkdtemp(prefix="exhibit_editor_rp_"))
        try:
            res = tmp / "resources"
            (res / "Server/Aetherhaven/Museum/Rooms").mkdir(parents=True)
            (res / "Server/Prefabs/Museum").mkdir(parents=True)
            (res / "Server/Aetherhaven/Museum/Rooms/r.json").write_text(
                json.dumps({"id": "r", "prefab": "Museum/R.prefab.json"}), encoding="utf-8")
            pf = res / "Server/Prefabs/Museum/R.prefab.json"
            pf.write_text(json.dumps({"anchorX": 1, "blocks": [{"x": 1, "y": 0, "z": 0, "name": "Nope_Block"}],
                                      "fluids": [{"x": 2, "y": 1, "z": 0, "name": "Water_Source", "level": 1}]}),
                          encoding="utf-8")
            rp = RoomPrefabs(res, Assets(res, None))
            a = rp.get("r")
            self.assertEqual(a["blocks"], [{"x": 0, "y": 0, "z": 0, "name": "Nope_Block"}])
            self.assertEqual(a["fluids"], [{"x": 1, "y": 1, "z": 0, "name": "Water_Source", "level": 1}])
            self.assertEqual(a["unresolved"], ["Nope_Block"])
            self.assertIs(rp.get("r"), a)
            pf.write_text(json.dumps({"blocks": []}), encoding="utf-8")
            os.utime(pf, ns=(1, 10 ** 18))
            self.assertEqual(rp.get("r")["blocks"], [])
        finally:
            shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    unittest.main()
