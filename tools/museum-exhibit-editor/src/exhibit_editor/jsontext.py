"""JSON text with positions: the span of every value, so a save can replace one number token and nothing else.

The parser keeps character offsets into the decoded text. Values are plain Python objects as json.loads gives them;
the tree of Node objects carries where each one sits.
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass, field
from decimal import ROUND_HALF_EVEN, Decimal
from typing import Any

_NUMBER = re.compile(r"-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?")
_WS = " \t\r\n"


class JsonTextError(ValueError):
    pass


@dataclass
class Node:
    kind: str  # object | array | number | string | literal
    start: int
    end: int  # exclusive
    value: Any = None
    # object: list of (key, key_start, node); array: list of node
    members: list = field(default_factory=list)

    def get(self, key: str) -> "Node | None":
        for k, _, n in self.members:
            if k == key:
                return n
        return None

    def keys(self) -> list[str]:
        return [k for k, _, _ in self.members]

    def key_start(self, key: str) -> int:
        for k, ks, _ in self.members:
            if k == key:
                return ks
        raise KeyError(key)


def parse(text: str) -> Node:
    p = _Parser(text)
    p.ws()
    try:
        node = p.value()
    except IndexError as e:
        raise JsonTextError("unexpected end") from e
    p.ws()
    if p.i != len(text):
        raise JsonTextError(f"trailing text at {p.i}")
    return node


class _Parser:
    def __init__(self, text: str) -> None:
        self.t = text
        self.i = 0

    def ws(self) -> None:
        t, i = self.t, self.i
        while i < len(t) and t[i] in _WS:
            i += 1
        self.i = i

    def value(self) -> Node:
        t, i = self.t, self.i
        if i >= len(t):
            raise JsonTextError("unexpected end")
        c = t[i]
        if c == "{":
            return self.obj()
        if c == "[":
            return self.arr()
        if c == '"':
            s, e = self.string()
            return Node("string", s, e, json.loads(t[s:e]))
        for lit, val in (("true", True), ("false", False), ("null", None)):
            if t.startswith(lit, i):
                self.i = i + len(lit)
                return Node("literal", i, self.i, val)
        m = _NUMBER.match(t, i)
        if not m:
            raise JsonTextError(f"bad value at {i}")
        self.i = m.end()
        return Node("number", i, m.end(), json.loads(m.group(0)))

    def string(self) -> tuple[int, int]:
        t, i = self.t, self.i
        s = i
        i += 1
        while i < len(t):
            c = t[i]
            if c == "\\":
                i += 2
                continue
            if c == '"':
                self.i = i + 1
                return s, i + 1
            i += 1
        raise JsonTextError("unterminated string")

    def obj(self) -> Node:
        s = self.i
        self.i += 1
        node = Node("object", s, s, {})
        self.ws()
        if self.t[self.i] == "}":
            self.i += 1
            node.end = self.i
            return node
        while True:
            self.ws()
            if self.t[self.i] != '"':
                raise JsonTextError(f"expected key at {self.i}")
            ks, ke = self.string()
            key = json.loads(self.t[ks:ke])
            self.ws()
            if self.t[self.i] != ":":
                raise JsonTextError(f"expected ':' at {self.i}")
            self.i += 1
            self.ws()
            child = self.value()
            node.members.append((key, ks, child))
            node.value[key] = child.value
            self.ws()
            c = self.t[self.i]
            self.i += 1
            if c == "}":
                node.end = self.i
                return node
            if c != ",":
                raise JsonTextError(f"expected ',' or '}}' at {self.i - 1}")

    def arr(self) -> Node:
        s = self.i
        self.i += 1
        node = Node("array", s, s, [])
        self.ws()
        if self.t[self.i] == "]":
            self.i += 1
            node.end = self.i
            return node
        while True:
            self.ws()
            child = self.value()
            node.members.append(child)
            node.value.append(child.value)
            self.ws()
            c = self.t[self.i]
            self.i += 1
            if c == "]":
                node.end = self.i
                return node
            if c != ",":
                raise JsonTextError(f"expected ',' or ']' at {self.i - 1}")


def find(root: Node, path: list) -> Node | None:
    """Node at a path of keys (str) and indexes (int), or None."""
    node = root
    for part in path:
        if isinstance(part, int):
            if node.kind != "array" or part >= len(node.members):
                return None
            node = node.members[part]
        else:
            if node.kind != "object":
                return None
            node = node.get(part)
            if node is None:
                return None
    return node


# ---------------------------------------------------------------- number text (design 4.7)

DECIMALS = {"position": 4, "angle": 2, "scale": 4}


def quantize(value: float, decimals: int) -> Decimal:
    """Round half to even on the shortest decimal form of the float (so -0.28125 -> -0.2812)."""
    d = Decimal(repr(float(value))).quantize(Decimal(1).scaleb(-decimals), rounding=ROUND_HALF_EVEN)
    if d == 0:
        d = Decimal(0).quantize(Decimal(1).scaleb(-decimals))
    return d


def same_number(old: float, new: float, decimals: int) -> bool:
    """True when the new value equals the old one after rounding: the token is then left as it is."""
    return quantize(old, decimals) == quantize(new, decimals)


def number_text(value: float, decimals: int, keep_decimal: bool) -> str:
    """The text written for a number: rounded, trailing zeros stripped, at least one decimal when the replaced token
    had a '.', otherwise the integer form when whole. -0 is written as 0."""
    d = quantize(value, decimals)
    s = format(d, "f")
    if "." in s:
        s = s.rstrip("0").rstrip(".")
    if s in ("-0", ""):
        s = "0"
    if keep_decimal and "." not in s:
        s += ".0"
    return s


def number_value(text: str) -> float | int:
    return json.loads(text)


# ---------------------------------------------------------------- layout helpers


def line_start(text: str, pos: int) -> int:
    return text.rfind("\n", 0, pos) + 1


def indent_at(text: str, pos: int) -> str:
    ls = line_start(text, pos)
    i = ls
    while i < len(text) and text[i] in " \t":
        i += 1
    return text[ls:i]


def single_line(text: str, node: Node) -> bool:
    return "\n" not in text[node.start:node.end]


def eol_of(text: str) -> str:
    return "\r\n" if "\r\n" in text else "\n"
