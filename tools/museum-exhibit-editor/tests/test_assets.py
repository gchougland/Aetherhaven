import json
import unittest

from helpers import REAL_RESOURCES

from exhibit_editor import config
from exhibit_editor.assets import Assets, merge, safe_rel

ZIP = config.default_assets_zip()
HAVE_ZIP = bool(ZIP and ZIP.is_file())


class TestPure(unittest.TestCase):
    def test_merge_nested_field_by_field(self):
        parent = {"BlockType": {"CustomModel": "Gem.blockymodel", "DrawType": "Model"}, "Scale": 2, "List": [1]}
        child = {"BlockType": {"CustomModelTexture": "Ruby.png"}, "List": [2]}
        self.assertEqual(merge(parent, child), {
            "BlockType": {"CustomModel": "Gem.blockymodel", "DrawType": "Model", "CustomModelTexture": "Ruby.png"},
            "Scale": 2, "List": [2]})

    def test_safe_rel(self):
        self.assertEqual(safe_rel("Common/Icons/a.png"), "Common/Icons/a.png")
        for bad in ("../x", "Common/../../x", "/etc/passwd", "C:/x", "Common\\x", "Common//x", "", "a/./b"):
            with self.subTest(bad=bad):
                self.assertIsNone(safe_rel(bad))


@unittest.skipUnless(HAVE_ZIP, "Assets.zip not on this machine")
class TestResolveReal(unittest.TestCase):
    """Real ids of the five drawn ways: every answer names a real file of the right type."""

    @classmethod
    def setUpClass(cls):
        cls.a = Assets(REAL_RESOURCES, ZIP)

    def assertPng(self, rel):
        got = self.a.read(rel)
        self.assertIsNotNone(got, rel)
        self.assertTrue(got[0].startswith(b"\x89PNG\r\n\x1a\n"), rel)

    def assertJsonFile(self, rel, key):
        got = self.a.read(rel)
        self.assertIsNotNone(got, rel)
        self.assertIn(key, json.loads(got[0].decode("utf-8-sig")), rel)

    def test_posed_sword(self):
        r = self.a.resolve_item("Weapon_Sword_Iron")
        self.assertEqual(r["model"], "Common/Items/Weapons/Sword/Iron.blockymodel")
        self.assertEqual(r["parents"], ["Template_Weapon_Sword"])
        self.assertEqual(r["droppedAnimation"], "Common/Items/Animations/Dropped/Dropped_Diagonal_Left.blockyanim")
        self.assertEqual(r["itemScale"], 1.0)
        self.assertFalse(r["plainBlock"])
        self.assertJsonFile(r["model"], "nodes")
        self.assertPng(r["texture"])
        self.assertPng(r["icon"][len("/asset/"):])
        self.assertJsonFile(r["droppedAnimation"], "nodeAnimations")

    def test_item_way_gem_needs_the_nested_merge(self):
        r = self.a.resolve_item("Rock_Gem_Ruby")
        self.assertIsNone(r["model"])
        self.assertEqual(r["block"]["model"], "Common/Resources/Ores/Gem.blockymodel")
        self.assertEqual(r["block"]["texture"], "Common/Resources/Ores/Gem_Textures/Ruby.png")
        self.assertFalse(r["plainBlock"])  # it has a custom model, so the 0.6 shrink does not apply
        self.assertJsonFile(r["block"]["model"], "nodes")
        self.assertPng(r["block"]["texture"])

    def test_item_way_mod_ticket(self):
        r = self.a.resolve_item("Aetherhaven_Festival_Ticket_Spring")
        self.assertTrue(r["model"].endswith(".blockymodel"))
        self.assertJsonFile(r["model"], "nodes")
        self.assertPng(r["texture"])
        self.assertIsNone(r["droppedAnimation"])

    def test_plain_cube_block_item(self):
        r = self.a.resolve_item("Rock_Stone")
        self.assertTrue(r["plainBlock"])
        self.assertTrue(r["block"]["cube"])
        self.assertEqual(r["block"]["faces"]["top"], "Common/BlockTextures/Rock_Stone.png")
        self.assertPng(r["block"]["faces"]["north"])

    def test_ore_block_has_its_stone_cube_and_its_model(self):
        """CubeWithModel (an ore): the stone cube's faces AND the ore model, so the page draws both."""
        r = self.a.resolve_item("Ore_Copper_Stone")
        b = r["block"]
        self.assertEqual(b["drawType"], "CubeWithModel")
        self.assertEqual(b["model"], "Common/Resources/Ores/Ore_Large.blockymodel")
        self.assertEqual(b["faces"]["top"], "Common/BlockTextures/Rock_Stone.png")
        self.assertPng(b["faces"]["west"])
        a = self.a.resolve_item("Ore_Adamantite_Magma")["block"]["faces"]  # Sides + UpDown
        self.assertNotEqual(a["top"], a["north"])
        self.assertPng(a["top"])
        self.assertPng(a["north"])

    def test_specimen_snapjaw_inherits_idle(self):
        r = self.a.resolve_model("Snapjaw")
        self.assertEqual(r["parents"], ["Bluegill"])
        self.assertEqual(r["animations"]["Idle"],
                         "Common/NPC/Swimming_Wildlife/Bluegill/Animations/Default/Idle.blockyanim")
        self.assertJsonFile(r["model"], "nodes")
        self.assertPng(r["texture"])
        self.assertJsonFile(r["animations"]["Idle"], "nodeAnimations")

    def test_live_crab_hitbox(self):
        # m2-scale: the hitbox the game fits a habitat resident with (1.6 x 0.9 x 1.6 for the crab, read in game)
        r = self.a.resolve_model("Crab")
        self.assertEqual(r["hitBox"], {"min": [-0.8, 0.0, -0.8], "max": [0.8, 0.9, 0.8]})

    def test_specimen_whale(self):
        r = self.a.resolve_model("Whale_Humpback")
        self.assertJsonFile(r["model"], "nodes")
        self.assertPng(r["texture"])

    def test_figure_mod_model_with_zip_parents(self):
        r = self.a.resolve_model("Aetherhaven_Museum_Figure_Rest")
        self.assertEqual(r["model"], "Common/Characters/Aetherhaven/Museum/Figure.blockymodel")
        self.assertEqual(r["parents"][:2], ["Mannequin", "Player"])
        self.assertEqual(self.a.read(r["model"])[1], "mod")
        self.assertJsonFile(r["model"], "nodes")
        self.assertPng(r["texture"])
        self.assertIn("Idle", r["animations"])
        self.assertJsonFile(r["animations"]["Idle"], "nodeAnimations")

    def test_fixture_block(self):
        r = self.a.resolve_block("Aetherhaven_Museum_Sword_Hanger")
        self.assertEqual(r["model"], "Common/Blocks/Aetherhaven/Museum/Sword_Hanger.blockymodel")
        self.assertEqual(r["variantRotation"], "NESW")
        self.assertEqual(r["modelScale"], 1.0)
        self.assertJsonFile(r["model"], "nodes")
        self.assertPng(r["texture"])

    def test_unknown_ids(self):
        self.assertIsNone(self.a.resolve_item("No_Such_Item"))
        self.assertIsNone(self.a.resolve_model("No_Such_Model"))

    def test_read_refuses_escape(self):
        self.assertIsNone(self.a.read("../build.gradle.kts"))
        self.assertIsNone(self.a.read("Common/../../build.gradle.kts"))


if __name__ == "__main__":
    unittest.main()
