import collections
import json
import unittest

from helpers import FIXTURES, REAL_RESOURCES, TempResources, fixture

from exhibit_editor import config
from exhibit_editor.assets import Assets
from exhibit_editor.catalog import Catalog, poses_read

ZIP = config.default_assets_zip()
HAVE_ZIP = bool(ZIP and ZIP.is_file())


class TestRealCatalog(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.cat = Catalog(REAL_RESOURCES, Assets(REAL_RESOURCES, ZIP if HAVE_ZIP else None)).build()

    def test_invariants(self):
        # live counts on 2026-11-20 (46 kinds, 16 rooms, 240 exhibits, ways posed 74 / item 69 / block 41 /
        # figure 38 / stage 15 / specimen 3) are in the notes; the test keeps only what must hold as content grows
        ex = self.cat["exhibits"]
        self.assertGreater(len(ex), 0)
        self.assertEqual(len({e["id"] for e in ex}), len(ex), "exhibit ids are unique")
        rooms = {r["id"] for r in self.cat["rooms"]}
        for e in ex:
            with self.subTest(id=e["id"]):
                self.assertIn(e["kind"], self.cat["kinds"])
                self.assertIn(e["room"], rooms)
                self.assertEqual(e["id"], f'{e["room"]}/{e["mount"]}#{e["seat"]}')
                self.assertIn(e["way"], {"posed", "item", "block", "figure", "stage", "specimen", "creature"})
        if HAVE_ZIP:
            self.assertEqual([e["itemId"] for e in ex if not e["icon"]], [])
            self.assertEqual([e["itemId"] for e in ex if e["name"] == e["itemId"]], [])

    def test_vector_ids_and_ways(self):
        vectors = json.loads((FIXTURES / "vectors.json").read_text(encoding="utf-8"))["vectors"] \
            if (FIXTURES / "vectors.json").is_file() else None
        if vectors is None:
            self.skipTest("tests/fixtures/vectors.json not present")
        ids = {e["id"]: e for e in self.cat["exhibits"]}
        for v in vectors:
            with self.subTest(id=v["id"]):
                self.assertIn(v["id"], ids)
                self.assertEqual(ids[v["id"]]["way"], v["way"])

    def test_habitat_residents_by_tag(self):
        # live: 40 unique residents, 27 angler + 13 vivarium; river_pool (tag river) has 4
        river = next(h for h in self.cat["habitats"] if h["id"] == "river_pool")
        self.assertEqual(river["tag"], "river")
        self.assertIn("Fish_Pike_Item", river["residents"])
        self.assertNotIn("Fish_Minnow_Item", river["residents"])  # brook, not river
        jn = next(h for h in self.cat["habitats"] if h["id"] == "jelly_north")
        self.assertIn("jelly_south", jn["sharedWith"])
        # what a habitat row needs to be drawn: the fixture, the boxes and each resident's model
        pike = next(r for r in river["residentInfo"] if r["itemId"] == "Fish_Pike_Item")
        self.assertEqual(pike["model"], "Pike")
        self.assertEqual(river["use"]["kind"], "keepers_hatch")
        self.assertTrue(river["boxes"])
        oak = next(h for h in self.cat["habitats"] if h["id"] == "oak")
        sq = next(r for r in oak["residentInfo"] if r["itemId"] == "Aetherhaven_Critter_Squirrel")
        self.assertEqual(sq["model"], "Squirrel")
        self.assertIn("Aetherhaven_Critter_Squirrel", oak["homes"])

    def test_exhibit_record_shape(self):
        e = next(x for x in self.cat["exhibits"] if x["id"] == "core_high_forge/mithril_sword#0")
        self.assertEqual((e["kind"], e["itemId"], e["family"], e["way"], e["name"]),
                         ("sword_hanger", "Weapon_Sword_Mithril", "Sword", "posed", "Mithril Sword"))
        for k in ("room", "mount", "seat", "facing", "cell", "icon", "slot", "exhibit", "dump"):
            self.assertIn(k, e)
        whale = next(x for x in self.cat["exhibits"] if x["id"] == "core_angler_reef/whale#0")
        # the hoist size lives in the kind pose / Poses entry (which the editor writes), not in the room's slot line
        self.assertEqual(whale["slot"]["scale"], 0.0)

    def test_kind_entries(self):
        k = self.cat["kinds"]["sword_hanger"]
        self.assertEqual(k["file"], "Server/Aetherhaven/Museum/Fixtures/sword_hanger.json")
        self.assertEqual(k["style"], "expanded")
        self.assertEqual(self.cat["kinds"]["catch_board"]["style"], "compact")
        self.assertEqual(len(k["sha256"]), 64)
        if HAVE_ZIP:
            self.assertEqual(k["fixture"]["model"], "Common/Blocks/Aetherhaven/Museum/Sword_Hanger.blockymodel")

    def test_level2_flag_follows_the_marker(self):
        marker = REAL_RESOURCES.parents[2] / "src/main/java/com/hexvane/aetherhaven/museum/MuseumPoses.java"
        self.assertEqual(self.cat["posesRead"], marker.is_file())
        self.assertEqual(self.cat["poses"]["read"], marker.is_file())
        self.assertEqual(self.cat["poses"]["files"][0]["file"], "Server/Aetherhaven/Museum/Poses/core.json")


class TestSpareSeatsFromDump(unittest.TestCase):
    def test_spare_seat_lines_become_exhibits_on_the_base_rooms_mount(self):
        import tempfile
        from pathlib import Path
        lines = [
            {"header": "museum_seats", "schema": 1},
            # a spare seat in the receiving room's annex copy (the line form of final.jar's dump)
            {"id": "core_receiving_room#1/crate_01#0", "way": "item", "kind": "packing_crate", "item": "Ingredient_Bolt_Wool",
             "origin": [56, 128, -10], "turn": 3, "pos": [50.5, 129.5156, -3.5], "rotDeg": [0, 180, 0], "scale": 1, "level2": False},
            {"id": "core_angler_reef/habitat:abyss#0", "way": "habitat", "kind": "habitat:abyss", "item": "Fish_Eel_Moray_Item",
             "origin": [-14, 128, -10], "turn": 3, "pos": [-18, 131, -8], "rotDeg": [0, 0, 0], "scale": None, "level2": False},
        ]
        with tempfile.TemporaryDirectory() as d:
            f = Path(d) / "museum_seats.jsonl"
            f.write_text("\n".join(json.dumps(x) for x in lines) + "\n", encoding="utf-8")
            cat = Catalog(REAL_RESOURCES, Assets(REAL_RESOURCES, ZIP if HAVE_ZIP else None), seat_dump=f).build()
        spare = [e for e in cat["exhibits"] if e.get("spare")]
        self.assertEqual([e["id"] for e in spare], ["core_receiving_room#1/crate_01#0"])
        e = spare[0]
        self.assertEqual((e["room"], e["mount"], e["seat"], e["kind"], e["itemId"], e["way"]),
                         ("core_receiving_room#1", "crate_01", 0, "packing_crate", "Ingredient_Bolt_Wool", "item"))
        self.assertTrue(e["spareMountFound"])
        self.assertFalse(any(x["id"].startswith("core_angler_reef/habitat:") for x in cat["exhibits"]))


class TestPosesFlagAndFiles(unittest.TestCase):
    def test_marker_switches_level2_read(self):
        a = TempResources({"sword_hanger": fixture("sword_hanger")})
        b = TempResources({"sword_hanger": fixture("sword_hanger")}, marker=True)
        try:
            self.assertFalse(poses_read(a.resources))
            self.assertTrue(poses_read(b.resources))
        finally:
            a.close()
            b.close()

    def test_poses_first_file_wins(self):
        r = TempResources({"sword_hanger": fixture("sword_hanger")})
        try:
            d = r.museum / "Poses"
            d.mkdir()
            e = {"kind": "sword_hanger", "itemId": "Weapon_Sword_Iron", "yaw": 10}
            (d / "a_pack.json").write_text(json.dumps({"schema": 1, "poses": [e]}), encoding="utf-8")
            (d / "core.json").write_text(json.dumps({"schema": 1, "poses": [dict(e, yaw=20)]}), encoding="utf-8")
            cat = Catalog(r.resources, Assets(r.resources, None)).build()
            files = {f["file"].rsplit("/", 1)[1]: f for f in cat["poses"]["files"]}
            self.assertIsNone(files["a_pack.json"]["entries"][0]["overriddenBy"])
            self.assertEqual(files["core.json"]["entries"][0]["overriddenBy"],
                             "mod:Server/Aetherhaven/Museum/Poses/a_pack.json")
            self.assertTrue(files["core.json"]["writable"])
            self.assertFalse(files["a_pack.json"]["writable"])
        finally:
            r.close()


if __name__ == "__main__":
    unittest.main()
