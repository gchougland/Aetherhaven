import json
import unittest

from exhibit_editor import jsontext as jt


class TestNumberText(unittest.TestCase):
    def test_rules_of_4_7(self):
        cases = [
            (90, 2, False, "90"), (90, 2, True, "90.0"), (105.0, 2, False, "105"), (12.5, 2, False, "12.5"),
            (-0.25, 4, True, "-0.25"), (0.0, 4, True, "0.0"), (-0.0, 4, False, "0"), (-0.00001, 4, True, "0.0"),
            (0.03125, 4, False, "0.0312"), (-0.28125, 4, True, "-0.2812"), (0.1875, 4, True, "0.1875"),
            (1.23456, 2, False, "1.23"), (359.999, 2, False, "360"),
        ]
        for value, dec, keep, want in cases:
            with self.subTest(value=value, dec=dec, keep=keep):
                self.assertEqual(jt.number_text(value, dec, keep), want)

    def test_same_number(self):
        self.assertTrue(jt.same_number(-0.2812, -0.28125, 4))
        self.assertFalse(jt.same_number(-0.2812, -0.2813, 4))
        self.assertTrue(jt.same_number(90, 90.004, 2))


class TestSpans(unittest.TestCase):
    def test_spans_of_values(self):
        text = '{\r\n  "a": [1, -2.5e1, {"b": "x\\"y"}],\r\n  "c": true\r\n}'
        root = jt.parse(text)
        self.assertEqual(root.value, json.loads(text))
        n = jt.find(root, ["a", 1])
        self.assertEqual(text[n.start:n.end], "-2.5e1")
        s = jt.find(root, ["a", 2, "b"])
        self.assertEqual(text[s.start:s.end], '"x\\"y"')
        self.assertIsNone(jt.find(root, ["a", 9]))
        self.assertIsNone(jt.find(root, ["c", "d"]))
        self.assertEqual(jt.eol_of(text), "\r\n")

    def test_errors(self):
        for bad in ("{", '{"a" 1}', "[1,]", "01", '{"a":1} x'):
            with self.subTest(bad=bad):
                with self.assertRaises(jt.JsonTextError):
                    jt.parse(bad)


if __name__ == "__main__":
    unittest.main()
