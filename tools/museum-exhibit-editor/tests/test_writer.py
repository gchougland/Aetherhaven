import json
import unittest
from pathlib import Path

from helpers import (FIX_REL, POSES_REL, REAL_MUSEUM, TempResources, changed_lines, fixture, sha)

from exhibit_editor.writer import KindPatch, SaveRefused, Writer, pose_for

POSE_KEYS = ("pitch", "yaw", "roll", "scale")


def seat_points(data):
    out = []
    for s in data.get("seats", []):
        out.append(s if isinstance(s, list) else s["point"])
    return out


class WriterCase(unittest.TestCase):
    kinds = ("sword_hanger", "catch_board", "tool_board", "keepsake_mantel")
    eol = b"\r\n"

    def setUp(self):
        self.res = TempResources({k: fixture(k, self.eol) for k in self.kinds})
        self.w = Writer(self.res.resources, lambda: {"Weapon_Sword_Mithril", "Weapon_Sword_Iron", "Fish_Snapjaw_Item",
                                                     "Tool_Axe_Iron", "Aetherhaven_Festival_Ticket_Spring"})

    def tearDown(self):
        self.res.close()

    def save(self, changes, *kinds, poses=False, dry=False):
        body = {"base": self.res.base(*kinds, poses=poses), "changes": changes}
        return self.w.save(body, dry_run=dry)

    def refused(self, body, status=400):
        before = self.res.snapshot()
        with self.assertRaises(SaveRefused) as cm:
            self.w.save(body)
        self.assertEqual(cm.exception.status, status, cm.exception.payload)
        self.assertEqual(self.res.snapshot(), before, "a refused save wrote something")
        return cm.exception.payload


class TestKindPatch(WriterCase):
    def test_sword_hanger_move_and_turn_changes_two_tokens(self):
        old = self.res.kind("sword_hanger").read_bytes()
        out = self.save([
            {"level": 1, "kind": "sword_hanger", "field": "seat", "seat": 0, "value": [0, 0.1875, -0.25]},
            {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"pitch": 0, "yaw": 105, "roll": 0, "scale": 0}},
        ], "sword_hanger")
        new = self.res.kind("sword_hanger").read_bytes()
        diff = changed_lines(old, new)
        self.assertEqual(diff, [(b"        -0.2812\r", b"        -0.25\r"), (b'    "yaw": 90,\r', b'    "yaw": 105,\r')])
        self.assertEqual(out["files"][0]["numbersChanged"], 2)
        self.assertEqual(out["files"][0]["sha256"], sha(new))
        self.assertEqual(new.count(b"\r\n"), old.count(b"\r\n"))
        self.assertNotIn(b"\n", new.replace(b"\r\n", b""))

    def test_sixty_fourth_tie_is_the_same_number(self):
        # the model's cup top is -0.28125 (1/64 grid); the file says -0.2812: no change
        old = self.res.kind("sword_hanger").read_bytes()
        out = self.save([{"level": 1, "kind": "sword_hanger", "field": "seat", "seat": 0,
                          "value": [0.0, 0.1875, -0.28125]}], "sword_hanger")
        self.assertEqual(self.res.kind("sword_hanger").read_bytes(), old)
        self.assertEqual(out["files"][0]["numbersChanged"], 0)
        self.assertFalse(out["files"][0]["written"])

    def test_decimal_kept_and_integer_kept(self):
        self.save([{"level": 1, "kind": "sword_hanger", "field": "seat", "seat": 0, "value": [0.5, 0.1875, -0.2812]},
                   {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": 90.5}}], "sword_hanger")
        text = self.res.kind("sword_hanger").read_bytes().decode("utf-8")
        self.assertIn("        0.5,\r\n", text)  # was 0.0
        self.assertIn('"yaw": 90.5,', text)
        self.save([{"level": 1, "kind": "sword_hanger", "field": "seat", "seat": 0, "value": [0, 0.1875, -0.2812]},
                   {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": 90}}], "sword_hanger")
        text = self.res.kind("sword_hanger").read_bytes().decode("utf-8")
        self.assertIn("        0.0,\r\n", text)  # a token with '.' keeps one decimal
        self.assertIn('"yaw": 90.0,', text)

    def test_catch_board_compact_one_token_one_line(self):
        old = self.res.kind("catch_board").read_bytes()
        self.save([{"level": 1, "kind": "catch_board", "field": "pose",
                    "value": {"pitch": 0, "yaw": 255, "roll": 0, "scale": 0.48}}], "catch_board")
        new = self.res.kind("catch_board").read_bytes()
        self.assertEqual(changed_lines(old, new), [
            (b'  "pose": {"pitch": 0, "yaw": 270, "roll": 0, "scale": 0.48},\r',
             b'  "pose": {"pitch": 0, "yaw": 255, "roll": 0, "scale": 0.48},\r')])

    def test_catch_board_compact_seat(self):
        old = self.res.kind("catch_board").read_bytes()
        self.save([{"level": 1, "kind": "catch_board", "field": "seat", "seat": 0, "value": [0.95, 0.375, -0.12]}],
                  "catch_board")
        new = self.res.kind("catch_board").read_bytes()
        self.assertEqual(changed_lines(old, new), [(b'  "seats": [{"point": [0.95, 0.35, -0.12]}],\r',
                                                    b'  "seats": [{"point": [0.95, 0.375, -0.12]}],\r')])

    def test_tool_board_new_family_in_siblings_style(self):
        old = self.res.kind("tool_board").read_bytes()
        out = self.save([{"level": 1, "kind": "tool_board", "field": "poseByFamily", "family": "Axe",
                          "value": {"pitch": 0, "yaw": 45, "roll": 0, "scale": 0}}], "tool_board")
        new = self.res.kind("tool_board").read_bytes()
        self.assertEqual(out["files"][0]["inserted"], ["poseByFamily.Axe"])
        expect = old.replace(
            b'      "scale": 0\r\n    }\r\n  },\r\n  "accepts"',
            b'      "scale": 0\r\n    },\r\n    "Axe": {\r\n      "pitch": 0,\r\n      "yaw": 45,\r\n'
            b'      "roll": 0,\r\n      "scale": 0\r\n    }\r\n  },\r\n  "accepts"')
        self.assertNotEqual(expect, old)
        self.assertEqual(new, expect)
        self.assertEqual(json.loads(new)["poseByFamily"]["Axe"], {"pitch": 0, "yaw": 45, "roll": 0, "scale": 0})

    def test_family_equal_to_pose_is_not_inserted(self):
        old = self.res.kind("tool_board").read_bytes()
        self.save([{"level": 1, "kind": "tool_board", "field": "poseByFamily", "family": "Axe",
                    "value": {"pitch": 0, "yaw": 90, "roll": 0, "scale": 0}}], "tool_board")
        self.assertEqual(self.res.kind("tool_board").read_bytes(), old)

    def test_existing_family_changes_in_place(self):
        old = self.res.kind("tool_board").read_bytes()
        self.save([{"level": 1, "kind": "tool_board", "field": "poseByFamily", "family": "Shovel",
                    "value": {"pitch": 0, "yaw": 15, "roll": 0, "scale": 0}}], "tool_board")
        new = self.res.kind("tool_board").read_bytes()
        self.assertEqual(len(changed_lines(old, new)), 1)

    def test_keepsake_pose_inserted_after_seats(self):
        old = self.res.kind("keepsake_mantel").read_bytes()
        out = self.save([{"level": 1, "kind": "keepsake_mantel", "field": "pose",
                          "value": {"pitch": 0, "yaw": 0, "roll": 0, "scale": 0.5}}], "keepsake_mantel")
        new = self.res.kind("keepsake_mantel").read_bytes()
        self.assertEqual(out["files"][0]["inserted"], ["pose"])
        expect = old.replace(b'    }\r\n  ],\r\n  "accepts"',
                             b'    }\r\n  ],\r\n  "pose": {\r\n    "pitch": 0,\r\n    "yaw": 0,\r\n    "roll": 0,\r\n'
                             b'    "scale": 0.5\r\n  },\r\n  "accepts"')
        self.assertNotEqual(expect, old)
        self.assertEqual(new, expect)

    def test_keepsake_zero_pose_is_a_no_op(self):
        old = self.res.kind("keepsake_mantel").read_bytes()
        self.save([{"level": 1, "kind": "keepsake_mantel", "field": "pose",
                    "value": {"pitch": 0, "yaw": 0, "roll": 0, "scale": 0}}], "keepsake_mantel")
        self.assertEqual(self.res.kind("keepsake_mantel").read_bytes(), old)

    def test_compact_pose_insert_is_one_line(self):
        data = fixture("catch_board").replace(b'  "pose": {"pitch": 0, "yaw": 270, "roll": 0, "scale": 0.48},\r\n', b"")
        p = KindPatch(data)
        p.apply({"field": "pose", "value": {"pitch": 0, "yaw": 270, "roll": 0, "scale": 0.48}})
        self.assertEqual(p.result(), fixture("catch_board"))

    def test_missing_key_inserted_in_existing_pose(self):
        data = fixture("sword_hanger").replace(b',\r\n    "scale": 0\r\n', b"\r\n")
        p = KindPatch(data)
        p.apply({"field": "pose", "value": {"pitch": 0, "yaw": 90, "roll": 0, "scale": 0}})
        self.assertEqual(p.result(), data)  # scale 0 = what the game reads: nothing inserted
        p.apply({"field": "pose", "value": {"scale": 1.25}})
        self.assertEqual(p.result(), fixture("sword_hanger").replace(b'"scale": 0\r\n  }', b'"scale": 1.25\r\n  }'))

    def test_bare_array_seat_stays_bare(self):
        data = fixture("catch_board").replace(b'[{"point": [0.95, 0.35, -0.12]}]', b"[[0.95, 0.35, -0.12]]")
        p = KindPatch(data)
        p.apply({"field": "seat", "seat": 0, "value": [1, 0.35, -0.12]})
        self.assertIn(b'"seats": [[1.0, 0.35, -0.12]]', p.result())

    def test_bom_and_missing_final_newline_kept(self):
        data = b"\xef\xbb\xbf" + fixture("catch_board").rstrip(b"\r\n")
        p = KindPatch(data)
        p.apply({"field": "pose", "value": {"yaw": 180}})
        out = p.result()
        self.assertTrue(out.startswith(b"\xef\xbb\xbf"))
        self.assertTrue(out.endswith(b"}"))
        self.assertIn(b'"yaw": 180', out)


class TestKindPatchLF(TestKindPatch):
    """The same cases on LF files: line endings are taken from the file."""
    eol = b"\n"

    def test_sword_hanger_move_and_turn_changes_two_tokens(self):
        old = self.res.kind("sword_hanger").read_bytes()
        self.save([
            {"level": 1, "kind": "sword_hanger", "field": "seat", "seat": 0, "value": [0, 0.1875, -0.25]},
            {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"pitch": 0, "yaw": 105, "roll": 0, "scale": 0}},
        ], "sword_hanger")
        new = self.res.kind("sword_hanger").read_bytes()
        self.assertEqual(changed_lines(old, new), [(b"        -0.2812", b"        -0.25"),
                                                   (b'    "yaw": 90,', b'    "yaw": 105,')])
        self.assertNotIn(b"\r", new)

    def _lf(self, b):
        return b.replace(b"\r\n", b"\n").replace(b"\r", b"")

    def test_catch_board_compact_one_token_one_line(self):
        old = self.res.kind("catch_board").read_bytes()
        self.save([{"level": 1, "kind": "catch_board", "field": "pose", "value": {"yaw": 255}}], "catch_board")
        self.assertEqual(len(changed_lines(old, self.res.kind("catch_board").read_bytes())), 1)

    def test_catch_board_compact_seat(self):
        old = self.res.kind("catch_board").read_bytes()
        self.save([{"level": 1, "kind": "catch_board", "field": "seat", "seat": 0, "value": [0.95, 0.375, -0.12]}],
                  "catch_board")
        self.assertEqual(len(changed_lines(old, self.res.kind("catch_board").read_bytes())), 1)

    def test_tool_board_new_family_in_siblings_style(self):
        self.save([{"level": 1, "kind": "tool_board", "field": "poseByFamily", "family": "Axe",
                    "value": {"pitch": 0, "yaw": 45, "roll": 0, "scale": 0}}], "tool_board")
        new = self.res.kind("tool_board").read_bytes()
        self.assertNotIn(b"\r", new)
        self.assertIn(b'    "Axe": {\n      "pitch": 0,\n      "yaw": 45,', new)

    def test_keepsake_pose_inserted_after_seats(self):
        self.save([{"level": 1, "kind": "keepsake_mantel", "field": "pose", "value": {"scale": 0.5}}], "keepsake_mantel")
        new = self.res.kind("keepsake_mantel").read_bytes()
        self.assertNotIn(b"\r", new)
        self.assertIn(b'  ],\n  "pose": {\n    "pitch": 0,', new)

    def test_compact_pose_insert_is_one_line(self):
        full = fixture("catch_board", b"\n")
        data = full.replace(b'  "pose": {"pitch": 0, "yaw": 270, "roll": 0, "scale": 0.48},\n', b"")
        p = KindPatch(data)
        p.apply({"field": "pose", "value": {"pitch": 0, "yaw": 270, "roll": 0, "scale": 0.48}})
        self.assertEqual(p.result(), full)

    def test_missing_key_inserted_in_existing_pose(self):
        full = fixture("sword_hanger", b"\n")
        data = full.replace(b',\n    "scale": 0\n', b"\n")
        p = KindPatch(data)
        p.apply({"field": "pose", "value": {"scale": 1.25}})
        self.assertEqual(p.result(), full.replace(b'"scale": 0\n  }', b'"scale": 1.25\n  }'))

    def test_bare_array_seat_stays_bare(self):
        data = fixture("catch_board", b"\n").replace(b'[{"point": [0.95, 0.35, -0.12]}]', b"[[0.95, 0.35, -0.12]]")
        p = KindPatch(data)
        p.apply({"field": "seat", "seat": 0, "value": [1, 0.35, -0.12]})
        self.assertIn(b'"seats": [[1.0, 0.35, -0.12]]', p.result())

    def test_bom_and_missing_final_newline_kept(self):
        data = b"\xef\xbb\xbf" + fixture("catch_board", b"\n").rstrip(b"\n")
        p = KindPatch(data)
        p.apply({"field": "pose", "value": {"yaw": 180}})
        out = p.result()
        self.assertTrue(out.startswith(b"\xef\xbb\xbf") and out.endswith(b"}"))

    def test_decimal_kept_and_integer_kept(self):
        self.save([{"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": 90.5}}], "sword_hanger")
        self.assertIn(b'"yaw": 90.5,\n', self.res.kind("sword_hanger").read_bytes())

    def test_keepsake_zero_pose_is_a_no_op(self):
        old = self.res.kind("keepsake_mantel").read_bytes()
        self.save([{"level": 1, "kind": "keepsake_mantel", "field": "pose",
                    "value": {"pitch": 0, "yaw": 0, "roll": 0, "scale": 0}}], "keepsake_mantel")
        self.assertEqual(self.res.kind("keepsake_mantel").read_bytes(), old)


class TestAllRealKinds(unittest.TestCase):
    """Every kind file of the repo: saving its own values is a byte-for-byte no-op; one change moves one line."""

    def test_every_kind_round_trips_and_changes_one_line(self):
        files = sorted((REAL_MUSEUM / "Fixtures").glob("*.json"))
        self.assertEqual(len(files), 47)
        for f in files:
            raw = f.read_bytes()
            data = json.loads(raw)
            with self.subTest(kind=f.stem):
                p = KindPatch(raw)
                for i, pt in enumerate(seat_points(data)):
                    p.apply({"field": "seat", "seat": i, "value": list(pt)})
                p.apply({"field": "pose", "value": pose_for(data, None)})
                for fam in (data.get("poseByFamily") or {}):
                    p.apply({"field": "poseByFamily", "family": fam, "value": pose_for(data, fam)})
                self.assertEqual(p.result(), raw)
                self.assertEqual(p.numbers_changed, 0)
                # one changed number: exactly one line differs, everything else identical
                if not seat_points(data):
                    continue  # a kind without seats (a stage-only fixture) has no point to move
                p = KindPatch(raw)
                pt = list(seat_points(data)[0])
                pt[1] = pt[1] + 0.03125
                p.apply({"field": "seat", "seat": 0, "value": pt})
                new = p.result()
                self.assertEqual(len(changed_lines(raw, new)), 1)
                self.assertEqual(json.loads(new)["show"], data["show"])


class TestRefusals(WriterCase):
    def body(self, changes, base=None):
        return {"base": base if base is not None else self.res.base(*self.kinds), "changes": changes}

    def test_other_fields_refused(self):
        for field in ("cells", "show", "fallbackSeats", "fallbackShow", "accepts", "block", "sound", "seats"):
            with self.subTest(field=field):
                self.refused(self.body([{"level": 1, "kind": "sword_hanger", "field": field, "value": [0, 0, 0]}]))

    def test_unknown_or_hostile_kind_refused(self):
        for kind in ("nope", "../Rooms/core_forge", "..\\x", "SWORD_HANGER", "sword_hanger.json", ""):
            with self.subTest(kind=kind):
                self.refused(self.body([{"level": 1, "kind": kind, "field": "pose", "value": {"yaw": 1}}]))

    def test_base_outside_allow_list_refused(self):
        for f in ("Server/Aetherhaven/Museum/Rooms/core_forge.json", "Server/Aetherhaven/Museum/Fixtures/../x.json",
                  "C:/Windows/win.ini", "Server/Aetherhaven/Museum/Poses/other.json"):
            with self.subTest(f=f):
                base = self.res.base("sword_hanger")
                base[f] = "0" * 64
                self.refused(self.body([{"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": 1}}],
                                       base))

    def test_missing_base_refused(self):
        self.refused(self.body([{"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": 1}}],
                               self.res.base("catch_board")))

    def test_stale_hash_conflicts(self):
        base = self.res.base("sword_hanger")
        base[f"{FIX_REL}/sword_hanger.json"] = "0" * 64
        out = self.refused(self.body([{"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": 1}}],
                                     base), status=409)
        self.assertEqual(out["conflicts"][0]["file"], f"{FIX_REL}/sword_hanger.json")

    def test_seat_past_last_refused(self):
        self.refused(self.body([{"level": 1, "kind": "sword_hanger", "field": "seat", "seat": 1, "value": [0, 0, 0]}]))

    def test_bad_values_refused(self):
        bad = [
            {"level": 1, "kind": "sword_hanger", "field": "seat", "seat": 0, "value": [0, 0]},
            {"level": 1, "kind": "sword_hanger", "field": "seat", "seat": 0, "value": [0, 99, 0]},
            {"level": 1, "kind": "sword_hanger", "field": "seat", "seat": -1, "value": [0, 0, 0]},
            {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": 400}},
            {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"scale": 0.01}},
            {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"tilt": 3}},
            {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": "90"}},
            {"level": 1, "kind": "tool_board", "field": "poseByFamily", "family": "axe!", "value": {"yaw": 1}},
            {"level": 2, "kind": "sword_hanger", "itemId": "Not_An_Exhibit", "value": {"yaw": 1}},
            {"level": 2, "kind": "sword_hanger", "itemId": "Weapon_Sword_Iron", "value": {"offset": [0, 5, 0]}},
            {"level": 2, "kind": "sword_hanger", "itemId": "Weapon_Sword_Iron", "value": {"roll": -361}},
            {"level": 3, "kind": "sword_hanger"},
            "not an object",
        ]
        for ch in bad:
            with self.subTest(ch=ch):
                base = self.res.base(*self.kinds, poses=True)
                self.refused({"base": base, "changes": [ch]})

    def test_all_or_nothing_across_files(self):
        base = self.res.base(*self.kinds)
        self.refused({"base": base, "changes": [
            {"level": 1, "kind": "catch_board", "field": "pose", "value": {"yaw": 250}},
            {"level": 1, "kind": "sword_hanger", "field": "seat", "seat": 3, "value": [0, 0, 0]}]})

    def test_failed_swap_puts_back_the_files_already_swapped(self):
        import os
        from unittest import mock

        real = os.replace
        calls = []

        def flaky(src, dst):
            calls.append(dst)
            if len(calls) == 2:
                raise OSError("simulated: file held by another program")
            return real(src, dst)

        base = self.res.base(*self.kinds)
        before = self.res.snapshot()
        with mock.patch("exhibit_editor.writer.os.replace", side_effect=flaky):
            with self.assertRaises(SaveRefused) as cm:
                self.w.save({"base": base, "changes": [
                    {"level": 1, "kind": "catch_board", "field": "pose", "value": {"yaw": 250}},
                    {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": 100}}]})
        self.assertEqual(cm.exception.status, 500)
        self.assertIn("nothing changed", cm.exception.payload["errors"][0]["message"])
        self.assertGreaterEqual(len(calls), 3)  # two swaps tried, then the first file put back
        self.assertEqual(self.res.snapshot(), before)

    def test_allow_list(self):
        self.assertTrue(self.w.allowed(self.res.kind("sword_hanger")))
        self.assertTrue(self.w.allowed(self.res.museum / "Poses" / "core.json"))
        for p in (self.res.museum / "Rooms" / "x.json", self.res.fixtures / "missing.json",
                  self.res.fixtures / ".." / "Wings" / "test.json", self.res.tmp / "sword_hanger.json",
                  self.res.museum / "Poses" / "other.json"):
            with self.subTest(p=p):
                self.assertFalse(self.w.allowed(p))


class TestLevel2(WriterCase):
    def poses_file(self) -> Path:
        return self.res.museum / "Poses" / "core.json"

    def test_entry_written_in_owned_layout_then_removed(self):
        out = self.save([{"level": 2, "kind": "sword_hanger", "itemId": "Weapon_Sword_Mithril",
                          "value": {"offset": [0, 0.03125, 0], "pitch": 0, "yaw": 90, "roll": 12.5, "scale": 1.2}}],
                        poses=True)
        data = self.poses_file().read_bytes()
        self.assertEqual(data, b'{\r\n  "schema": 1,\r\n  "poses": [\r\n    {"kind": "sword_hanger", "itemId": '
                               b'"Weapon_Sword_Mithril", "offset": [0, 0.0312, 0], "pitch": 0, "yaw": 90, "roll": 12.5,'
                               b' "scale": 1.2}\r\n  ]\r\n}\r\n')
        self.assertEqual(out["files"][0]["inserted"], ["poses[sword_hanger/Weapon_Sword_Mithril]"])
        # the same values again: byte-for-byte no-op
        before = self.res.snapshot()
        out = self.save([{"level": 2, "kind": "sword_hanger", "itemId": "Weapon_Sword_Mithril",
                          "value": {"offset": [0, 0.03125, 0], "pitch": 0, "yaw": 90, "roll": 12.5, "scale": 1.2}}],
                        poses=True)
        self.assertEqual(self.res.snapshot(), before)
        self.assertFalse(out["files"][0]["written"])
        # sorted by kind then item; removal
        self.save([{"level": 2, "kind": "catch_board", "itemId": "Fish_Snapjaw_Item",
                    "value": {"offset": [0, 0, 0], "pitch": 0, "yaw": 200, "roll": 0, "scale": 0}}], poses=True)
        lines = self.poses_file().read_text(encoding="utf-8").splitlines()
        self.assertIn('"kind": "catch_board"', lines[3])
        self.assertIn('"kind": "sword_hanger"', lines[4])
        self.save([{"level": 2, "kind": "sword_hanger", "itemId": "Weapon_Sword_Mithril", "remove": True},
                   {"level": 2, "kind": "catch_board", "itemId": "Fish_Snapjaw_Item", "remove": True}], poses=True)
        self.assertEqual(self.poses_file().read_bytes(), b'{\r\n  "schema": 1,\r\n  "poses": []\r\n}\r\n')

    def test_entry_equal_to_seeds_is_removed(self):
        # posed sword hanger: seeds are poseFor(kind, Sword) = yaw 90; offset 0; scale 0
        self.save([{"level": 2, "kind": "sword_hanger", "itemId": "Weapon_Sword_Iron",
                    "value": {"offset": [0, 0, 0], "pitch": 0, "yaw": 90, "roll": 0, "scale": 0}}], poses=True)
        self.assertFalse(self.poses_file().exists(), "no core.json is created for an entry equal to its seeds")
        # specimen: seeds from kind pose (yaw 270)
        self.save([{"level": 2, "kind": "catch_board", "itemId": "Fish_Snapjaw_Item",
                    "value": {"offset": [0, 0, 0], "pitch": 0, "yaw": 270, "roll": 0, "scale": 0}}], poses=True)
        self.assertFalse(self.poses_file().exists())
        # item way: seeds are 0
        self.save([{"level": 2, "kind": "keepsake_mantel", "itemId": "Aetherhaven_Festival_Ticket_Spring",
                    "value": {"offset": [0, 0, 0], "pitch": 0, "yaw": 0, "roll": 0, "scale": 0}}], poses=True)
        self.assertFalse(self.poses_file().exists())

    def test_live_creature_size_entry_kept_then_removed_at_zero(self):
        # m2-scale: a habitat resident's size is a scale-only entry keyed by its Keeper's Hatch; the hatch kind's own
        # show is "habitat", so its seeds are all 0 and only a scale set keeps the entry
        res = TempResources({k: fixture(k, self.eol) for k in self.kinds + ("keepers_hatch",)})
        try:
            w = Writer(res.resources, lambda: {"Fish_Crab_Item", "Fish_Lobster_Item"})
            body = lambda ch: {"base": res.base(poses=True), "changes": ch}
            w.save(body([{"level": 2, "kind": "keepers_hatch", "itemId": "Fish_Crab_Item",
                          "value": {"offset": [0, 0, 0], "pitch": 0, "yaw": 0, "roll": 0, "scale": 0.5}},
                         {"level": 2, "kind": "keepers_hatch", "itemId": "Fish_Lobster_Item",
                          "value": {"offset": [0, 0, 0], "pitch": 0, "yaw": 0, "roll": 0, "scale": 0.5}}]))
            poses = res.museum / "Poses" / "core.json"
            self.assertEqual(poses.read_bytes(), b'{\r\n  "schema": 1,\r\n  "poses": [\r\n'
                             b'    {"kind": "keepers_hatch", "itemId": "Fish_Crab_Item", "offset": [0, 0, 0], "pitch": 0, "yaw": 0, "roll": 0, "scale": 0.5},\r\n'
                             b'    {"kind": "keepers_hatch", "itemId": "Fish_Lobster_Item", "offset": [0, 0, 0], "pitch": 0, "yaw": 0, "roll": 0, "scale": 0.5}\r\n'
                             b'  ]\r\n}\r\n')
            # the size typed back to 0: the entry equals its seeds and goes
            w.save(body([{"level": 2, "kind": "keepers_hatch", "itemId": "Fish_Crab_Item",
                          "value": {"offset": [0, 0, 0], "pitch": 0, "yaw": 0, "roll": 0, "scale": 0}}]))
            text = poses.read_text(encoding="utf-8")
            self.assertNotIn("Fish_Crab_Item", text)
            self.assertIn('"itemId": "Fish_Lobster_Item"', text)
        finally:
            res.close()

    def test_dry_run_returns_diff_and_writes_nothing(self):
        before = self.res.snapshot()
        out = self.save([
            {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": 105}},
            {"level": 2, "kind": "sword_hanger", "itemId": "Weapon_Sword_Mithril",
             "value": {"offset": [0, 0, 0], "pitch": 0, "yaw": 90, "roll": 12.5, "scale": 0}}],
            "sword_hanger", poses=True, dry=True)
        self.assertEqual(self.res.snapshot(), before)
        self.assertTrue(out["dryRun"])
        diffs = {f["file"]: f["diff"] for f in out["files"]}
        self.assertIn('-    "yaw": 90,\r\n+    "yaw": 105,\r\n', diffs[f"{FIX_REL}/sword_hanger.json"])
        self.assertIn('"roll": 12.5', diffs[POSES_REL])

    def test_hand_broken_core_json_left_alone(self):
        self.poses_file().parent.mkdir()
        self.poses_file().write_text('{"poses": 3}', encoding="utf-8")
        self.refused({"base": self.res.base(poses=True), "changes": [
            {"level": 2, "kind": "sword_hanger", "itemId": "Weapon_Sword_Iron", "value": {"yaw": 10}}]})


if __name__ == "__main__":
    unittest.main()
