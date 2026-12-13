"""Checks an Aetherhaven Museum pack before a server ever sees it.

Usage:
    python museum_pack_check.py <pack folder or .zip> [--core <Aetherhaven jar or resources folder>]
                                [--overlay <folder>]... [--prefix <id prefix>] [--self] [--zip <out.zip>]

A pack is a folder (or zip) with manifest.json at its root and the Museum files under
Server/Aetherhaven/Museum/{Wings,Exhibits,Rooms,Fixtures,SetPieces}. The guide is docs/museum_packs.md.

--core   the Aetherhaven jar (or a src/main/resources folder). The core's wings, exhibits and fixture kinds are
         read from it, so the duplicate rule and the core kinds are checked against the version you run. Without
         it the checker uses the fixture kinds built in below and cannot check duplicates against core wings.
--overlay a second pack root laid over the first, as a server that registers both packs sees them (for example
         an addon's Aetherhaven-only pack kept in its own folder in the jar). Repeatable; later overlays win. Its
         root manifest.json and asset-pack.json are not read; the pack's own manifest is checked. Files of the first
         pack that lie inside the overlay folder are not read twice. A file at the same path in both is reported.
--prefix the prefix every id of the pack must start with. Default: the first word of the manifest's Name in lower
         case plus an underscore (MachinariaMuseum -> machinaria_).
--self   the folder IS the core (or a core room role's checkout): skip the prefix, duplicate and
         replaced-file rules. Room roles can check their own rooms this way.
--zip    write the pack as a zip with forward-slash paths, only when no ERROR was found.

Prints one line per finding, "ERROR <file>: ..." or "WARN <file>: ...", then a last line
"museum_pack_check: PASS ..." or "museum_pack_check: FAIL ...". Exit code 0 on PASS, 1 on FAIL, 2 on bad usage.
Nothing here needs a server. What only a server can check (that every item id exists, the plan, the entity
budget in a real interior) is printed by /ah test museumplan.
"""
import argparse
import fnmatch
import io
import json
import os
import re
import sys
import zipfile

MUSEUM = "Server/Aetherhaven/Museum/"
SCHEMA = 1
FACINGS = ["south", "east", "north", "west"]  # block rotation 0..3, measured by the modular spike
ARMS = {"life", "arms", "town"}
SHOWS = {"item", "posed", "figure", "creature", "habitat", "block", "stage", "specimen"}
HABITAT_TAGS = {"brook", "river", "jungle", "tidepool", "reef", "jelly", "deep", "vent", "pond", "burrow",
                "rockery", "frost", "tub", "lawn", "oak"}
MODES = {"swim", "walk", "leash"}
TEMPLATES = {"Template_Aetherhaven_Museum_Swim": "Swim", "Template_Aetherhaven_Museum_Habitat": "Habitat",
             "Template_Aetherhaven_Museum_Habitat_Fly": "Habitat", "Template_Aetherhaven_Museum_Leashed": "Leashed", "Template_Aetherhaven_Museum_Caged": "Caged"}
SPINE_ROOMS = {"rotunda", "hall", "end"}
WHEN_KINDS = {"museumFraction", "wingFraction", "wingComplete", "setComplete", "mountComplete", "habitatCount",
              "allOf", "bossDefeated"}
OFF_PALETTE = re.compile(r"(Aqua|Shale|Cyan|Teal|Turquoise)", re.IGNORECASE)
# Blocks that do not fill their cell: in the outer shell the void shows round them.
THIN = re.compile(r"(_Beam$|_Bars|_Chains|Lantern|Candle|Fence|_Glass|_Pane|_Half$|_Stairs$|Door|Plant_|Deco_)")
ROOM_ALONG, ROOM_DEEP, ROOM_TALL = 13, 15, 8
# An end room ("placement": "end") stands at the far end of its arm's hall in place of the end wall
# (MuseumPlanGenerator.END_*): 10 to 33 along its doorway wall, 5 to 33 deep, 13 to 24 tall, and its doorway wall may
# stand open 4 cells either side of the doorway's centre up to y 11, where it looks into the hall's mouth.
END_MIN_ALONG, END_MAX_ALONG, END_MAX_DEEP, END_MIN_TALL, END_MAX_TALL = 10, 33, 33, 13, 24
END_MOUTH_HALF, END_MOUTH_TOP = 4, 11
ROOM_EXHIBITS, ROOM_CREATURES = 40, 12

# The core fixture kinds (contract 4.3): kind -> (block, cells [r,u,f], show, seats, extra state blocks).
# Read again from the core's Fixtures/*.json when --core has them.
CORE_KINDS = {}


def _k(kind, block, cells, show, seats, states=()):
    CORE_KINDS[kind] = {"block": block, "cells": [list(c) for c in cells], "show": show, "seats": seats,
                        "blocks": {block, *states}}


_A = "Aetherhaven_Museum_"
_1 = [(0, 0, 0)]
_V2 = [(0, 0, 0), (0, 1, 0)]
_V3 = [(0, 0, 0), (0, 1, 0), (0, 2, 0)]
_H2 = [(0, 0, 0), (1, 0, 0)]
_H3 = [(0, 0, 0), (1, 0, 0), (2, 0, 0)]
_Q = [(0, 0, 0), (1, 0, 0), (0, 1, 0), (1, 1, 0)]
for _kind, _cells, _show, _seats, _states in [
    ("figure_dais", _1, "figure", 4, ()), ("tailor_form", _1, "figure", 4, ()),
    ("sword_hanger", _V2, "posed", 1, ()), ("great_rest", _V3, "posed", 1, ()),
    ("dagger_brackets", _1, "posed", 1, ()), ("haft_cradle", _V2, "posed", 1, ()),
    ("bow_pegs", _V2, "posed", 1, ()), ("shield_boss", _1, "posed", 1, ()),
    ("pole_rest", _V3, "posed", 1, ()), ("crossbow_cradle", _1, "posed", 1, ()),
    ("pell", _V2, "posed", 1, ()), ("arms_trophy", _Q, "posed", 3, ()), ("book_lectern", _V2, "posed", 1, ()),
    ("keepers_hatch", _1, "habitat", 1, ("Keepers_Hatch_Open",)),
    ("release_gate", _V2, "habitat", 1, ("Release_Gate_Open",)),
    ("resident_board", _V2, "stage", 1, tuple("Resident_Board_%d" % i for i in range(1, 5))),
    ("catch_board", _H3, "specimen", 1, ()), ("hoist_winch", _1, "specimen", 1, ()),
    ("strand_tray", _H2, "item", 6, ()), ("seam_frame", _1, "block", 1, ("Seam_Frame_Lit",)),
    ("lapidary_tray", _H2, "item", 5, ()), ("geode_cradle", _1, "block", 1, ()),
    ("planter_bed", _1, "block", 1, ()), ("harvest_trug", _1, "item", 1, ()), ("hide_frame", _V2, "stage", 1, ()),
    ("shadow_box", _1, "item", 1, ()), ("bell_jar", _1, "item", 1, ()),
    ("find_square", _1, "posed", 1, ("Find_Square_Flagged",)), ("ingot_mould", _1, "item", 1, ()),
    ("tool_board", _Q, "posed", 4, ()), ("anvil", _1, "posed", 1, ()), ("bolt_rack", _Q, "item", 5, ()),
    ("feast_setting", _1, "item", 1, ("Feast_Setting_Served",)), ("larder_dresser", _Q, "item", 4, ()),
    ("prize_table", _H2, "posed", 2, ()), ("keepsake_mantel", _Q, "item", 7, ()), ("founders_desk", _Q, "item", 3, ()),
    ("floor_roundel", _1, "block", 1, ()),
    ("series_shelf", _H2, "stage", 6, tuple("Series_Shelf_%d" % i for i in range(1, 7))),
    ("picture_frame", _Q, "block", 1, ("Picture_Frame_Lit",)), ("packing_crate", _1, "item", 1, ()),
]:
    _k(_kind, _A + "_".join(w.capitalize() for w in _kind.split("_")), _cells, _show, _seats, tuple(_A + s for s in _states))
# Legacy kinds of the first museum: an older pack room still loads, no core room uses them.
for _kind, _block, _cells, _show in [("plinth", "Plinth", _1, "item"), ("case", "Display_Case", _V2, "item"),
                                     ("wall", "Wall_Mount", _1, "item"), ("tank", "Vivarium_Tank", _V2, "creature"),
                                     ("shelf", "Trophy_Shelf", _Q, "item")]:
    _k(_kind, _A + _block, _cells, _show, 1)
    CORE_KINDS[_kind]["legacy"] = True
# Seat point of a block show when its Fixtures file does not say otherwise: one above the anchor.
BLOCK_SEAT_DEFAULT = [0, 1.0, 0]
CORE_KINDS["picture_frame"]["blockSeat"] = [0, 0.5, 1.0]


class Source:
    """A pack or core tree, read from a folder or a zip, with forward-slash relative paths.

    `overlays` are further folders laid over it (see --overlay); `overlapped` lists the paths they replaced.
    """

    def __init__(self, path, overlays=()):
        self.path = path
        self.files = {}
        self.disk = {}
        self.overlapped = []
        if os.path.isdir(path):
            for root, _, names in os.walk(path):
                for name in names:
                    full = os.path.join(root, name)
                    self.files[os.path.relpath(full, path).replace(os.sep, "/")] = full
            self.zip = None
        elif zipfile.is_zipfile(path):
            self.zip = zipfile.ZipFile(path)
            for name in self.zip.namelist():
                if not name.endswith("/"):
                    self.files[name.replace("\\", "/")] = name
        else:
            raise SystemExit("Not a folder or a zip: %s" % path)
        for overlay in overlays:
            if not os.path.isdir(overlay):
                raise SystemExit("Not a folder: %s" % overlay)
            if os.path.isdir(path):
                inside = os.path.relpath(os.path.abspath(overlay), os.path.abspath(path)).replace(os.sep, "/")
                if not inside.startswith(".."):
                    for rel in [r for r in self.files if r.startswith(inside.rstrip("/") + "/")]:
                        del self.files[rel]
            for root, _, names in os.walk(overlay):
                for name in names:
                    full = os.path.join(root, name)
                    rel = os.path.relpath(full, overlay).replace(os.sep, "/")
                    if rel in ("manifest.json", "asset-pack.json"):
                        continue
                    if rel in self.files:
                        self.overlapped.append(rel)
                    self.files[rel] = full
                    self.disk[rel] = full

    def read(self, rel):
        if rel in self.disk:
            with open(self.disk[rel], "rb") as handle:
                return handle.read()
        if self.zip is not None:
            return self.zip.read(self.files[rel])
        with open(self.files[rel], "rb") as handle:
            return handle.read()

    def text(self, rel):
        return self.read(rel).decode("utf-8-sig")

    def under(self, prefix, suffix=".json"):
        return sorted(rel for rel in self.files if rel.startswith(prefix) and rel.endswith(suffix))


class Report:
    def __init__(self):
        self.lines = []
        self.errors = 0
        self.warnings = 0

    def error(self, where, text):
        self.errors += 1
        self.lines.append("ERROR %s: %s" % (where, text))

    def warn(self, where, text):
        self.warnings += 1
        self.lines.append("WARN %s: %s" % (where, text))


def load_json(src, rel, report):
    try:
        return json.loads(src.text(rel))
    except (ValueError, UnicodeDecodeError) as error:
        report.error(rel, "is not valid JSON (%s)" % error)
        return None


def check_schema(data, rel, report):
    if not isinstance(data, dict):
        report.error(rel, "must be one JSON object")
        return False
    if "schema" not in data:
        report.warn(rel, 'starts without "schema": 1 (read as 1)')
    elif not isinstance(data["schema"], int) or data["schema"] < 1:
        report.error(rel, '"schema" must be a whole number, 1')
        return False
    elif data["schema"] > SCHEMA:
        report.error(rel, "is schema %d, this Aetherhaven reads up to %d; left out" % (data["schema"], SCHEMA))
        return False
    return True


def read_core(path):
    """Core wings, claimed item ids and fixture kinds from the Aetherhaven jar or a resources folder."""
    # "added": wing id -> item ids that Exhibits files add to it (a room of that wing may seat them).
    # "pending": item ids the server drops at parse (a seat for one stays empty until it is released).
    core = {"wings": {}, "claims": {}, "kinds": {}, "files": set(), "langs": {}, "added": {}, "pending": set()}
    if not path:
        return core
    src = Source(path)
    report = Report()
    core["files"] = set(src.files)
    core["langs"] = lang_tables(src)
    for rel in src.under(MUSEUM + "Wings/"):
        data = load_json(src, rel, report)
        if isinstance(data, dict) and data.get("id"):
            core["wings"][data["id"]] = data
            for exhibit in data.get("exhibits") or []:
                # a wing switched off with "disabled": true is left out whole by the server: it claims nothing
                if exhibit.get("pending") or data.get("disabled") is True:
                    if exhibit.get("itemId"):
                        core["pending"].add(exhibit["itemId"])
                    continue
                for item in [exhibit.get("itemId")] + list(exhibit.get("alsoAccepts") or []):
                    if item:
                        core["claims"].setdefault(item, data["id"])
    for rel in src.under(MUSEUM + "Exhibits/"):
        data = load_json(src, rel, report)
        if isinstance(data, dict):
            wing = data.get("wing") or data.get("wingId")
            for exhibit in data.get("exhibits") or []:
                if exhibit.get("pending"):
                    if exhibit.get("itemId"):
                        core["pending"].add(exhibit["itemId"])
                    continue
                if exhibit.get("itemId") and wing:
                    core["added"].setdefault(wing, set()).add(exhibit["itemId"])
                for item in [exhibit.get("itemId")] + list(exhibit.get("alsoAccepts") or []):
                    if item:
                        core["claims"].setdefault(item, wing)
    for rel in src.under(MUSEUM + "Fixtures/"):
        data = load_json(src, rel, report)
        if isinstance(data, dict) and data.get("kind"):
            core["kinds"][data["kind"]] = data
    core["rooms"] = set()
    for rel in src.under(MUSEUM + "Rooms/"):
        data = load_json(src, rel, report)
        if isinstance(data, dict) and data.get("id"):
            core["rooms"].add(data["id"])
    return core


def kind_table(core):
    table = {k: dict(v) for k, v in CORE_KINDS.items()}
    for kind, data in core["kinds"].items():
        table[kind] = merge_kind(table.get(kind), data)
    return table


def merge_kind(base, data):
    entry = dict(base or {})
    entry["block"] = data.get("block") or entry.get("block")
    entry["cells"] = data.get("cells") or entry.get("cells") or [[0, 0, 0]]
    entry["show"] = data.get("show") or entry.get("show")
    seats = data.get("seats")
    if isinstance(seats, list) and seats:
        entry["seats"] = len(seats)
        if entry.get("show") == "block" and isinstance(seats[0], dict) and seats[0].get("point"):
            entry["blockSeat"] = seats[0]["point"]
    blocks = set(entry.get("blocks") or set())
    blocks.add(entry["block"])
    for value in (data.get("states") or {}).values():
        blocks.add(value)
    for value in (data.get("statesByItem") or {}).values():
        blocks.add(value)
    entry["blocks"] = blocks
    return entry


def turn(rotation, r, f):
    """A fixture cell {right, front} as a room offset {dx, dz} for a block turned `rotation` quarter turns.

    Rotation 0 faces south: right is +x, front is +z. Same turn as MuseumPlanGenerator.turnCell.
    """
    x, z = r, f
    rotation %= 4
    if rotation == 1:
        return z, -x
    if rotation == 2:
        return -x, -z
    if rotation == 3:
        return -z, x
    return x, z


LANGUAGES = "Server/Languages/"


def lang_prefix(rel):
    """The key prefix the server gives a .lang file (I18nModule.getPrefix, 0.8): its folder path under the locale,
    dotted, then its file name. Server/Languages/en-US/games/skywars.lang -> games.skywars"""
    inner = rel[len(LANGUAGES):].split("/", 1)[1]
    return inner[:-len(".lang")].replace("/", ".")


def lang_tables(src, report=None):
    """{locale: {full key: (text, file)}} over every .lang file, subfolders included. Within one tree the first file
    read keeps a key, as the server does."""
    tables = {}
    for rel in src.under(LANGUAGES, ".lang"):
        parts = rel[len(LANGUAGES):].split("/")
        if len(parts) < 2:
            continue
        table = tables.setdefault(parts[0], {})
        prefix = lang_prefix(rel)
        for number, line in enumerate(src.text(rel).splitlines(), 1):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            if "=" not in line:
                if report is not None:
                    report.warn(rel, "line %d has no '=': %s" % (number, line[:60]))
                continue
            key, value = line.split("=", 1)
            table.setdefault(prefix + "." + key.strip(), (value.strip(), rel))
    return tables


def lang_keys(src, report):
    return {key: text for key, (text, _) in lang_tables(src, report).get("en-US", {}).items()}


def check_lang_against_core(tables, core_tables, report):
    """Language files never replace each other: every pack's lines go into one table per language, and a key that
    is already there keeps its first text (the first pack loaded). So a shared path is fine; a shared KEY with a
    different text is not, because one of the two texts is never shown."""
    by_file = {}
    for locale, table in tables.items():
        core = core_tables.get(locale, {})
        for key, (text, rel) in table.items():
            if key in core and core[key][0] != text:
                by_file.setdefault(rel, []).append((key, core[key][1]))
    for rel, clashes in sorted(by_file.items()):
        names = ", ".join(key for key, _ in clashes[:8]) + (" and %d more" % (len(clashes) - 8) if len(clashes) > 8 else "")
        report.error(rel, "%d key(s) are also in Aetherhaven's language files with a different text (%s, first in %s); "
                          ".lang files merge by key and the first pack loaded keeps its text, so one of the two is never "
                          "shown. Use keys of your own: lines in Server/Languages/<locale>/<folder>/<name>.lang get keys "
                          "<folder>.<name>.<key>" % (len(clashes), names, clashes[0][1]))


class Prefab:
    def __init__(self, data):
        self.cells = {}
        # An "Empty" fluid entry holds nothing (the server reads it as fluid 0), so it is not a fluid cell.
        self.fluids = [f for f in data.get("fluids") or [] if isinstance(f, dict) and f.get("name") not in (None, "", "Empty")]
        ax, ay, az = data.get("anchorX", 0), data.get("anchorY", 0), data.get("anchorZ", 0)
        for block in data.get("blocks") or []:
            name = block.get("name")
            if not name or name == "Empty":
                continue
            cell = (block["x"] - ax, block["y"] - ay, block["z"] - az)
            self.cells[cell] = block
        if self.cells:
            xs, ys, zs = zip(*self.cells)
            self.min = (min(xs), min(ys), min(zs))
            self.max = (max(xs), max(ys), max(zs))
        else:
            self.min = self.max = (0, 0, 0)

    def name(self, x, y, z):
        block = self.cells.get((x, y, z))
        return block["name"] if block else None

    def rotation(self, x, y, z):
        block = self.cells.get((x, y, z))
        return int(block.get("rotation", 0)) if block else 0

    def solid(self, x, y, z):
        return (x, y, z) in self.cells


def where_cell(cell):
    return ",".join(str(int(c)) if float(c).is_integer() else str(c) for c in cell)


def check_pack(pack_path, core_path=None, prefix=None, self_mode=False, overlays=()):
    report = Report()
    src = Source(pack_path, overlays)
    for rel in sorted(set(src.overlapped)):
        if rel.startswith("Server/"):
            report.warn(rel, "is in the pack and in an overlay; the overlay's file is the one checked")
    core = read_core(core_path)
    kinds = kind_table(core)

    # ---- manifest
    manifest = None
    if self_mode:
        pass
    elif "manifest.json" not in src.files:
        report.error("manifest.json", "missing at the root of the pack (the zip must not have an extra top folder)")
    else:
        manifest = load_json(src, "manifest.json", report)
        if isinstance(manifest, dict):
            for field in ("Group", "Name", "Version"):
                if not manifest.get(field):
                    report.error("manifest.json", "has no %s" % field)
            if manifest.get("IncludesAssetPack") is not True:
                report.error("manifest.json", '"IncludesAssetPack" must be true or the server reads none of the files')
    # The pack's name as the server logs it ("Group:Name"), so the lines below read as the server's.
    pack_name = "%s:%s" % (manifest.get("Group"), manifest.get("Name")) if isinstance(manifest, dict) else "?"
    if prefix is None and isinstance(manifest, dict) and manifest.get("Name"):
        words = re.findall(r"[A-Z]?[a-z0-9]+|[A-Z]+(?![a-z])", manifest["Name"])
        prefix = (words[0] if words else manifest["Name"]).lower() + "_"
    if self_mode:
        prefix = None

    def prefixed(rel, what, value):
        if prefix and isinstance(value, str) and not value.lower().startswith(prefix):
            report.error(rel, "%s %s must start with your pack's prefix %s" % (what, value, prefix))

    # ---- never replace a core file
    if not self_mode:
        museum_dirs = ("Server/Aetherhaven/Museum/Wings/", "Server/Aetherhaven/Museum/Exhibits/",
                       "Server/Aetherhaven/Museum/Rooms/", "Server/Aetherhaven/Museum/SetPieces/")
        for rel in sorted(src.files):
            if rel in core["files"] and rel.startswith("Server/") and rel != "manifest.json":
                if rel.startswith(LANGUAGES) and rel.endswith(".lang"):
                    continue  # language files merge by key; shared keys are checked below
                if rel.startswith(museum_dirs):
                    # The server's own words, and like the server the file is then left out of every other check.
                    report.error(rel, "%s of pack %s has the same path as a file of Aetherhaven and would replace it; rename it (left out)"
                                 % (rel, pack_name))
                    del src.files[rel]
                else:
                    report.error(rel, "has the same path as a file of Aetherhaven and would replace it; rename it")

    langs = lang_keys(src, report)
    if not self_mode:
        check_lang_against_core(lang_tables(src), core["langs"], report)

    def lang(rel, key, what, needs_key=False):
        if not key:
            return
        if not isinstance(key, str):
            report.error(rel, "%s must be a text key" % what)
            return
        own = prefix and key.lower().startswith(prefix.rstrip("_"))
        if own and key not in langs:
            report.error(rel, "%s %s is not in any of your Server/Languages/en-US/*.lang files" % (what, key))
        if needs_key and key in langs and "{key}" not in langs[key]:
            report.error(rel, "%s %s must contain {key} so the player sees which key to press" % (what, key))

    # ---- fixture kinds of the pack
    item_files = {rel.rsplit("/", 1)[1][:-5]: rel for rel in src.under("Server/Item/Items/")}
    for rel in src.under(MUSEUM + "Fixtures/"):
        data = load_json(src, rel, report)
        if data is None or not check_schema(data, rel, report):
            continue
        kind = data.get("kind")
        if not kind:
            report.error(rel, 'has no "kind"')
            continue
        if kind in CORE_KINDS and not self_mode:
            report.error(rel, "kind %s is a core kind; a pack may not redefine it, give yours its own id" % kind)
            continue
        prefixed(rel, "kind", kind)
        if data.get("show") not in SHOWS:
            report.error(rel, "show %r is not one of %s" % (data.get("show"), ", ".join(sorted(SHOWS))))
        if data.get("fallbackShow") and data["fallbackShow"] not in SHOWS:
            report.error(rel, "fallbackShow %r is not one of the eight ways of showing" % data["fallbackShow"])
        cells = data.get("cells") or [[0, 0, 0]]
        if [0, 0, 0] not in [list(c) for c in cells]:
            report.error(rel, "cells must contain the anchor [0, 0, 0]")
        for cell in cells:
            if len(cell) != 3 or min(cell) < 0 or cell[2] != 0:
                report.error(rel, "cell %s must be [right, up, 0] with right and up 0 or more (one cell deep)" % cell)
        for number, seat in enumerate(data.get("seats") or []):
            point = seat.get("point") if isinstance(seat, dict) else None
            if not (isinstance(point, list) and len(point) == 3):
                report.error(rel, "seat %d needs a point [right, up, front]" % number)
        if not data.get("seats") and data.get("show") not in ("habitat",):
            report.error(rel, "has no seats: nothing could ever be shown on it")
        block = data.get("block")
        if not block:
            report.error(rel, 'has no "block"')
        elif block not in item_files and not self_mode:
            report.error(rel, "block %s has no item file Server/Item/Items/**/%s.json in this pack" % (block, block))
        elif block in item_files:
            item = load_json(src, item_files[block], report) or {}
            block_type = item.get("BlockType") or {}
            uses = (((block_type.get("Interactions") or {}).get("Use") or {}).get("Interactions")) or []
            if not any(isinstance(u, dict) and u.get("Type") == "AetherhavenMuseumDisplayUse" for u in uses):
                report.error(item_files[block], "the Use interaction of a fixture block must be AetherhavenMuseumDisplayUse")
            hint = block_type.get("InteractionHint")
            if not hint:
                report.error(item_files[block], "needs an InteractionHint whose text contains {key}")
            else:
                lang(item_files[block], hint, "InteractionHint", needs_key=True)
            for state in (data.get("states") or {}).values():
                if state not in item_files and not self_mode:
                    report.error(rel, "state block %s has no item file in this pack" % state)
        kinds[kind] = merge_kind(None, data)
        kinds[kind]["pack"] = True

    # ---- wings and exhibits
    wings = dict(core["wings"])
    pack_wings = {}
    claims = dict(core["claims"]) if not self_mode else {}
    added = {wing: set(items) for wing, items in core["added"].items()}
    pending = set(core["pending"])
    role_files = {rel.rsplit("/", 1)[1][:-5]: rel for rel in src.under("Server/NPC/Roles/")}

    def check_exhibit(rel, wing_id, exhibit, sets, seen):
        item = exhibit.get("itemId") if isinstance(exhibit, dict) else None
        if not item:
            report.error(rel, "an exhibit has no itemId")
            return
        if exhibit.get("pending"):
            return
        label = "%s of pack %s" % (rel.rsplit("/", 1)[1], pack_name)
        for alias in [item] + list(exhibit.get("alsoAccepts") or []):
            if alias in seen:
                report.error(rel, "item %s is listed twice in this pack" % alias)
            seen.add(alias)
            # The core's files claim first, then the packs' (the server's order, hunt2_saves 5): a core item is the
            # core's. The words are the server's claim line.
            if alias in claims and not self_mode and (claims[alias] != wing_id or wing_id in core["wings"]):
                if alias == item:
                    report.error(rel, "exhibit %s:%s of %s is left out, wing %s already shows or takes that item" % (wing_id, item, label, claims[alias]))
                else:
                    report.error(rel, "exhibit %s:%s of %s does not take %s, wing %s already shows or takes that item" % (wing_id, item, label, alias, claims[alias]))
        fixture = exhibit.get("fixture")
        if fixture and fixture != "habitat" and fixture not in kinds:
            report.error(rel, "exhibit %s wants fixture %s, which is no core kind and no kind of this pack" % (item, fixture))
        if fixture and fixture in kinds and kinds[fixture].get("legacy"):
            report.warn(rel, "exhibit %s wants the old %s; no core room has one, it will go to a Packing Crate" % (item, fixture))
        if exhibit.get("habitat") and exhibit["habitat"] not in HABITAT_TAGS:
            report.error(rel, "exhibit %s habitat %r is not one of %s" % (item, exhibit["habitat"], ", ".join(sorted(HABITAT_TAGS))))
        if fixture == "habitat" and not exhibit.get("habitat"):
            report.error(rel, "exhibit %s has fixture habitat but no habitat tag" % item)
        creature = exhibit.get("creature")
        if creature:
            if creature not in role_files and not self_mode:
                report.error(rel, "exhibit %s names creature %s but this pack has no Server/NPC/Roles/**/%s.json" % (item, creature, creature))
            if not exhibit.get("habitat"):
                report.warn(rel, "exhibit %s has a creature but no habitat tag; it will be shown as a specimen or its item" % item)
        if exhibit.get("set") and sets is not None and exhibit["set"] not in sets:
            report.error(rel, "exhibit %s is in set %s, which the wing does not define" % (item, exhibit["set"]))
        lang(rel, exhibit.get("hintLangKey"), "hintLangKey")
        lang(rel, exhibit.get("noteLangKey"), "noteLangKey")

    pack_seen = set()
    wing_files = src.under(MUSEUM + "Wings/")
    for rel in wing_files:
        data = load_json(src, rel, report)
        if data is None or not check_schema(data, rel, report):
            continue
        wing_id = data.get("id")
        if not wing_id:
            report.error(rel, 'has no "id"')
            continue
        if wing_id in core["wings"] and not self_mode:
            report.error(rel, "wing %s is a core wing; add exhibits to it with an Exhibits file, never a second Wings file" % wing_id)
            continue
        prefixed(rel, "wing id", wing_id)
        if wing_id in pack_wings:
            report.error(rel, "wing %s is defined twice" % wing_id)
        pack_wings[wing_id] = data
        wings[wing_id] = data
        if data.get("arm") and data["arm"] not in ARMS:
            report.error(rel, "arm %r is not life, arms or town" % data["arm"])
        if not data.get("arm"):
            report.warn(rel, "has no arm; it goes to town")
        if not isinstance(data.get("order"), int):
            report.warn(rel, 'has no whole-number "order"; packs walk after the core, so use 500 or more')
        elif data["order"] < 500 and not self_mode:
            report.warn(rel, "order %d is among the core's; packs come after the core anyway, use 500 or more" % data["order"])
        lang(rel, data.get("nameLangKey"), "nameLangKey")
        if not data.get("nameLangKey"):
            report.error(rel, "has no nameLangKey")
        lang(rel, data.get("descriptionLangKey"), "descriptionLangKey")
        if not data.get("iconItemId"):
            report.error(rel, "has no iconItemId")
        sets = {}
        for entry in data.get("sets") or []:
            if not entry.get("id"):
                report.error(rel, "a set has no id")
                continue
            sets[entry["id"]] = entry
            lang(rel, entry.get("nameLangKey"), "set nameLangKey")
        exhibits = [e for e in data.get("exhibits") or [] if not (isinstance(e, dict) and e.get("pending"))]
        if not exhibits:
            report.error(rel, "has no exhibits; a wing with none is left out")
        for exhibit in data.get("exhibits") or []:
            check_exhibit(rel, wing_id, exhibit, sets, pack_seen)
        for set_id in sets:
            if not any(e.get("set") == set_id for e in exhibits):
                report.error(rel, "set %s has no exhibits and could never be finished" % set_id)
        if data.get("iconItemId") and exhibits and data["iconItemId"] not in [e.get("itemId") for e in exhibits]:
            report.warn(rel, "iconItemId %s is not one of the wing's exhibits" % data["iconItemId"])
        for reward in data.get("rewards") or []:
            count, fraction = reward.get("atCount", 0), reward.get("atFraction", 0)
            if not count and not fraction:
                report.error(rel, "a reward step has neither atCount nor atFraction")
            if fraction and not (0 < fraction <= 1):
                report.error(rel, "atFraction %s must be above 0 and at most 1" % fraction)
            if count and count > len(exhibits):
                report.error(rel, "a reward at %d can never be reached: the wing has %d exhibits" % (count, len(exhibits)))
            if reward.get("goldCoins", 0) % 5:
                report.warn(rel, "goldCoins %s is not a multiple of five (the core's rule)" % reward.get("goldCoins"))

    for rel in src.under(MUSEUM + "Exhibits/"):
        data = load_json(src, rel, report)
        if data is None or not check_schema(data, rel, report):
            continue
        wing_id = data.get("wing") or data.get("wingId")
        if data.get("wing") and data.get("wingId") and data["wing"] != data["wingId"]:
            report.error(rel, '"wing" %s and "wingId" %s disagree' % (data["wing"], data["wingId"]))
        if not wing_id:
            report.error(rel, 'names no "wing"')
            continue
        if wing_id not in wings:
            if core_path:
                report.error(rel, "wing %s is not a core wing or a wing of this pack; the file would be ignored" % wing_id)
            else:
                report.warn(rel, "wing %s is not in this pack; run with --core <Aetherhaven jar> to check it is a core wing" % wing_id)
        sets = {s.get("id") for s in (wings.get(wing_id) or {}).get("sets") or []} if wing_id in wings else None
        for exhibit in data.get("exhibits") or []:
            if isinstance(exhibit, dict) and exhibit.get("itemId"):
                if exhibit.get("pending"):
                    pending.add(exhibit["itemId"])
                else:
                    added.setdefault(wing_id, set()).add(exhibit["itemId"])
            if isinstance(exhibit, dict) and exhibit.get("set") and sets is not None and exhibit["set"] not in sets:
                report.error(rel, "exhibit %s is in set %s, which wing %s does not define" % (exhibit.get("itemId"), exhibit["set"], wing_id))
            check_exhibit(rel, wing_id, exhibit, None, pack_seen)
        if not data.get("exhibits"):
            report.error(rel, "has no exhibits")

    # ---- NPC roles
    for name, rel in role_files.items():
        if "_Museum_" not in name or name.startswith("Template_"):
            continue
        data = load_json(src, rel, report)
        if not isinstance(data, dict):
            continue
        reference = data.get("Reference")
        if data.get("Type") != "Variant" or reference not in TEMPLATES:
            report.error(rel, "a museum creature must be a Variant of %s" % ", ".join(sorted(TEMPLATES)))
            continue
        word = TEMPLATES[reference]
        if not re.fullmatch(r"[A-Z][A-Za-z0-9]*_Museum_%s_[A-Za-z0-9_]+" % word, name):
            report.error(rel, "role %s should be named <Pack>_Museum_%s_<Model>" % (name, word))
        allowed = {"Appearance", "NameTranslationKey"}
        if reference in {"Template_Aetherhaven_Museum_Leashed", "Template_Aetherhaven_Museum_Habitat_Fly"}:
            allowed.update({"WanderRadius", "ReturnRange"})
        if reference == "Template_Aetherhaven_Museum_Habitat_Fly":
            allowed.update({"MinHeightOverGround", "MaxHeightOverGround"})
        changed = set((data.get("Modify") or {}).keys()) - allowed
        if changed:
            report.error(rel, "unsupported museum creature overrides: %s" % ", ".join(sorted(changed)))
        if not (data.get("Modify") or {}).get("Appearance"):
            report.error(rel, "has no Appearance")
        key = (((data.get("Parameters") or {}).get("NameTranslationKey")) or {}).get("Value")
        lang(rel, key, "NameTranslationKey")

    # ---- rooms
    room_ids = set(SPINE_ROOMS)
    room_files = src.under(MUSEUM + "Rooms/")
    room_prefabs = {}
    for rel in room_files:
        data = load_json(src, rel, report)
        if data is None or not check_schema(data, rel, report):
            continue
        rid = data.get("id")
        if not rid:
            report.error(rel, 'has no "id"')
            continue
        prefixed(rel, "room id", rid)
        if rid in room_ids:
            report.error(rel, "room id %s is used twice" % rid)
        room_ids.add(rid)
        check_room(src, rel, data, wings, added, pending, kinds, report, room_prefabs, lang, self_mode)

    # ---- set pieces
    for rel in src.under(MUSEUM + "SetPieces/"):
        data = load_json(src, rel, report)
        if data is None or not check_schema(data, rel, report):
            continue
        check_set_piece(rel, data, room_ids, room_prefabs, wings, report, prefixed, pack_name, core.get("rooms") or set(), self_mode)

    if not (wing_files or src.under(MUSEUM + "Exhibits/") or room_files):
        report.error(pack_path, "has no Server/Aetherhaven/Museum/Wings, Exhibits or Rooms files")
    return report


def check_room(src, rel, data, wings, added, pending, kinds, report, room_prefabs, lang, self_mode):
    rid = data["id"]
    wing_id = data.get("wing")
    if not wing_id:
        report.error(rel, 'room %s names no "wing"' % rid)
    elif wing_id == "*" and not self_mode:
        report.error(rel, 'room %s: wing "*" is the core\'s Receiving Room only' % rid)
    elif wing_id != "*" and wing_id not in wings:
        report.error(rel, "room %s: wing %s is not a core wing or a wing of this pack; the room would be left out" % (rid, wing_id))
    if data.get("arm") and data["arm"] not in ARMS:
        report.error(rel, "room %s: arm %r is not life, arms or town" % (rid, data["arm"]))
    lang(rel, data.get("nameLangKey"), "nameLangKey")
    if not data.get("nameLangKey"):
        report.warn(rel, "room %s has no nameLangKey (the Directory and the HUD name the room by it)" % rid)
    size = data.get("size")
    if not (isinstance(size, list) and len(size) == 3 and all(isinstance(v, int) for v in size)):
        report.error(rel, "room %s: size must be [deep, tall, along] in whole cells" % rid)
        return
    sx, sy, sz = size
    placement = data.get("placement", "bay")
    at_end = placement == "end"
    door = data.get("doorway") or {}
    if placement not in ("bay", "end"):
        report.error(rel, "room %s: placement %r is not bay or end" % (rid, placement))
    if at_end:
        if not END_MIN_ALONG <= sz <= END_MAX_ALONG:
            report.error(rel, "room %s: an end room's size along its doorway wall (the third number) must be %d to %d, not %d"
                         % (rid, END_MIN_ALONG, END_MAX_ALONG, sz))
        if not 5 <= sx <= END_MAX_DEEP:
            report.error(rel, "room %s: an end room's depth (the first number) must be 5 to %d, not %d" % (rid, END_MAX_DEEP, sx))
        if not END_MIN_TALL <= sy <= END_MAX_TALL:
            report.error(rel, "room %s: an end room's height (the second number) must be %d to %d, not %d" % (rid, END_MIN_TALL, END_MAX_TALL, sy))
        door_z = door.get("offset")
        if door.get("side") != "east" or not isinstance(door_z, int) or not END_MOUTH_HALF + 1 <= door_z <= sz - END_MOUTH_HALF - 2:
            report.error(rel, 'room %s: build an end room as a west room with "doorway": {"side": "east", "offset": %d to %d}'
                         % (rid, END_MOUTH_HALF + 1, sz - END_MOUTH_HALF - 2))
            door_z = sz // 2
    else:
        if sz != ROOM_ALONG:
            report.error(rel, "room %s: size along the hall (the third number) must be %d, not %d" % (rid, ROOM_ALONG, sz))
        if sx > ROOM_DEEP or sx < 5:
            report.error(rel, "room %s: depth (the first number) must be 5 to %d, not %d" % (rid, ROOM_DEEP, sx))
        if sy != ROOM_TALL:
            report.error(rel, "room %s: height (the second number) must be %d, not %d" % (rid, ROOM_TALL, sy))
        if door.get("side") != "east" or door.get("offset") != 6:
            report.error(rel, 'room %s: build it as a west room with "doorway": {"side": "east", "offset": 6}' % rid)
        door_z = 6
    # Where the east wall may stand open: the doorway, or an end room's mouth.
    open_half, open_top = (END_MOUTH_HALF, END_MOUTH_TOP) if at_end else (1, 3)
    prefab_path = data.get("prefab")
    rel_prefab = "Server/Prefabs/" + prefab_path if prefab_path else None
    if not prefab_path:
        report.error(rel, "room %s has no prefab" % rid)
        return
    if rel_prefab not in src.files:
        report.error(rel, "room %s: prefab %s is not in this pack (looked for %s)" % (rid, prefab_path, rel_prefab))
        return
    try:
        prefab = Prefab(json.loads(src.text(rel_prefab)))
    except (ValueError, KeyError, TypeError) as error:
        report.error(rel_prefab, "cannot be read as a prefab (%s)" % error)
        return
    room_prefabs[rid] = (prefab, size)
    # Every "refused:" line below is word for word the line the server logs ("Museum: room <id> refused: ...") when it
    # leaves the room out (MuseumPlanGenerator.refusalOf, m2-fix-packs). Keep the two in step.
    refuse = "room %s refused: " % rid
    if prefab.min[1] < 0:
        report.error(rel_prefab, refuse + "a block lies below y 0")
    if prefab.min != (0, 0, 0) or prefab.max != (sx - 1, sy - 1, sz - 1):
        report.error(rel_prefab, refuse + "size says %d,%d,%d but its prefab covers %s to %s (it must start at 0,0,0 and be exactly that size)"
                     % (sx, sy, sz, where_cell(prefab.min), where_cell(prefab.max)))
    if prefab.fluids:
        report.error(rel_prefab, refuse + "it holds %d fluid cells; water is written by code from a habitat's boxes, never by the prefab" % len(prefab.fluids))
    for cell, block in prefab.cells.items():
        if re.match(r"(Water|Lava|Fluid)", block["name"]):
            report.error(rel_prefab, refuse + "%s at %s: no water or lava in a room prefab" % (block["name"], where_cell(cell)))
        elif "_Water" in block["name"]:
            report.warn(rel_prefab, "%s at %s grows in water, and a room prefab holds none (a habitat's water comes later, from code)" % (block["name"], where_cell(cell)))
        if OFF_PALETTE.search(block["name"]):
            report.warn(rel_prefab, "%s at %s is teal or cyan; the museum's rooms keep away from it" % (block["name"], where_cell(cell)))
    # the doorway: 3 wide, 3 high from y 1, centred on its offset, in the east wall (x = depth - 1) and the layer inside it
    for x in (sx - 1, sx - 2):
        for z in (door_z - 1, door_z, door_z + 1):
            for y in (1, 2, 3):
                if prefab.solid(x, y, z):
                    report.error(rel_prefab, refuse + "doorway cell %d,%d,%d holds %s, it must be open (3 wide, 3 high from y 1, centred on offset %d of the east wall)"
                                 % (x, y, z, prefab.name(x, y, z), door_z))
    # closed on every side but the doorway (the room stands in a void)
    holes = []
    for x in range(sx):
        for z in range(sz):
            for y in (0, sy - 1):
                if not prefab.solid(x, y, z):
                    holes.append((x, y, z))
    for y in range(1, sy - 1):
        for x in range(sx):
            for z in (0, sz - 1):
                if not prefab.solid(x, y, z):
                    holes.append((x, y, z))
        for z in range(1, sz - 1):
            if not prefab.solid(0, y, z):
                holes.append((0, y, z))
            if not prefab.solid(sx - 1, y, z) and not (abs(z - door_z) <= open_half and 1 <= y <= open_top):
                holes.append((sx - 1, y, z))
    if holes:
        report.error(rel_prefab, refuse + "%d holes in the shell, first %s" % (len(holes), ", ".join(where_cell(h) for h in holes[:4])))
    thin = []
    for (x, y, z), block in prefab.cells.items():
        on_shell = x in (0, sx - 1) or z in (0, sz - 1) or y in (0, sy - 1)
        if on_shell and THIN.search(block["name"]):
            thin.append("%s at %s" % (block["name"], where_cell((x, y, z))))
    if thin:
        report.warn(rel_prefab, "%d thin blocks in the outer shell, the void shows round them: %s" % (len(thin), ", ".join(thin[:4])))

    # mounts
    wing = wings.get(wing_id) or {}
    wing_items = {}
    for exhibit in wing.get("exhibits") or []:
        if isinstance(exhibit, dict) and exhibit.get("itemId"):
            if exhibit.get("pending"):
                pending.add(exhibit["itemId"])
            else:
                wing_items[exhibit["itemId"]] = exhibit
    # Exhibits files (the core's and this pack's) add to a wing too: an annex room of "arms" seats the pack's blade.
    for item in added.get(wing_id) or ():
        wing_items.setdefault(item, {"itemId": item})
    mounts = {}
    used_cells = {}
    shown = 0
    named = set()
    for number, slot in enumerate(data.get("slots") or []):
        if not isinstance(slot, dict):
            report.error(rel, "slot %d is not an object" % number)
            continue
        mount = slot.get("mount") or "slot%d" % number
        if "cell" in slot or mount not in mounts:
            if mount in mounts:
                report.error(rel, refuse + "mount %s has its cell twice" % mount)
                continue
            cell, kind_id, facing = slot.get("cell"), slot.get("kind"), slot.get("facing")
            if not (isinstance(cell, list) and len(cell) == 3):
                report.error(rel, refuse + "the first line of mount %s needs cell, kind and facing" % mount)
                continue
            kind = kinds.get(kind_id)
            if kind is None:
                report.error(rel, refuse + "mount %s: kind %s is no core kind and no kind of this pack" % (mount, kind_id))
                continue
            if kind.get("legacy") and not self_mode:
                report.warn(rel, "mount %s uses the old %s; new rooms use a fixture made for what they hold" % (mount, kind_id))
            if facing not in FACINGS:
                report.error(rel, refuse + "mount %s: facing %r is not south, east, north or west" % (mount, facing))
                continue
            rotation = FACINGS.index(facing)
            x, y, z = cell
            mounts[mount] = {"kind": kind, "kind_id": kind_id, "seats": 0, "numbers": [], "spare": int(slot.get("seats") or 0)}
            held = prefab.name(x, y, z)
            if held not in kind["blocks"]:
                report.error(rel, refuse + "slot %s at %s holds %s, wanted %s" % (mount, where_cell(cell), held or "nothing", kind["block"]))
            elif prefab.rotation(x, y, z) != rotation:
                turned = prefab.rotation(x, y, z)
                report.error(rel, refuse + "slot %s at %s holds %s turned %s, wanted %s facing %s"
                             % (mount, where_cell(cell), held, FACINGS[turned] if 0 <= turned < 4 else "turn %d" % turned, kind["block"], facing))
            for r, u, f in kind.get("cells") or [[0, 0, 0]]:
                dx, dz = turn(rotation, r, f)
                at = (x + dx, y + u, z + dz)
                if at in used_cells and used_cells[at] != mount:
                    report.error(rel, refuse + "mount %s and mount %s share the cell %s" % (mount, used_cells[at], where_cell(at)))
                used_cells.setdefault(at, mount)
                if (r, u, f) != (0, 0, 0) and prefab.solid(*at) and prefab.name(*at) not in kind["blocks"]:
                    report.error(rel, refuse + "mount %s needs %s free for its fixture, it holds %s" % (mount, where_cell(at), prefab.name(*at)))
                # Inside the room's box: a Find Square or Floor Roundel is set into the floor, a Picture Frame into a wall.
                if not (0 <= at[0] < sx and 0 <= at[1] < sy and 0 <= at[2] < sz):
                    report.error(rel, refuse + "mount %s reaches outside the room at %s" % (mount, where_cell(at)))
            if kind.get("show") == "block":
                # The exhibit cell exactly as the server finds it: floor of the seat point from the anchor's floor centre.
                import math
                point = kind.get("blockSeat") or BLOCK_SEAT_DEFAULT
                dx, dz = turn(rotation, point[0], point[2])
                at = (int(math.floor(x + 0.5 + dx)), int(math.floor(y + point[1])), int(math.floor(z + 0.5 + dz)))
                if prefab.solid(*at):
                    report.error(rel, refuse + "mount %s shows a real block at %s, which must be air; it holds %s" % (mount, where_cell(at), prefab.name(*at)))
                if point[2] >= 1:
                    # A block shown in FRONT (the Picture Frame): the room leaves every cell in front of the fixture air.
                    for r, u, f in kind.get("cells") or [[0, 0, 0]]:
                        fdx, fdz = turn(rotation, r, f + 1)
                        front = (x + fdx, y + u, z + fdz)
                        if front != at and prefab.solid(*front):
                            report.error(rel, refuse + "mount %s needs the cell %s in front of it free, it holds %s" % (mount, where_cell(front), prefab.name(*front)))
            if kind.get("show") in ("figure",):
                for up in (1, 2):
                    if prefab.solid(x, y + up, z):
                        report.error(rel, refuse + "the figure on mount %s needs %d,%d,%d free" % (mount, x, y + up, z))
            for use in slot.get("use") or []:
                if not (isinstance(use, list) and len(use) == 3) or not prefab.solid(*use):
                    report.error(rel, refuse + "mount %s: use cell %s holds no block" % (mount, use))
        item = slot.get("itemId")
        if mount not in mounts:
            continue
        entry = mounts[mount]
        if item:
            if item in named:
                report.error(rel, "item %s has two seats in this room" % item)
            named.add(item)
            number = slot.get("seat")
            entry["numbers"].append(number if isinstance(number, int) else entry["seats"])
            entry["seats"] += 1
            shown += 1
            if item in pending and item not in wing_items:
                report.warn(rel, "mount %s seats %s, which is pending (left out by the server); the seat stays empty until it is released" % (mount, item))
            elif wing_items and item not in wing_items:
                report.error(rel, "mount %s seats %s, which is not an exhibit of wing %s" % (mount, item, wing_id))
        elif "seats" in slot:
            shown += int(slot["seats"])
        if slot.get("pose") and slot.get("pose") not in ("Rest", "Proud", "Tailor", "Bow"):
            report.error(rel, "mount %s: pose %r is not Rest, Proud, Tailor or Bow" % (mount, slot["pose"]))
    for mount, entry in mounts.items():
        # Seat numbers of a mount's bound lines go 0, 1, 2 with none twice and no gap (hunt2_saves 4).
        seen_numbers = set()
        for number in entry["numbers"]:
            if number in seen_numbers:
                report.error(rel, refuse + "mount %s uses seat %d twice" % (mount, number))
                break
            seen_numbers.add(number)
        else:
            if seen_numbers != set(range(len(entry["numbers"]))):
                report.error(rel, refuse + "mount %s has seats %s; seat numbers go 0, 1, 2 with no gap" % (mount, sorted(entry["numbers"])))
        # Bound seats plus the spare seats of its first line, against the seat points of its kind.
        cap = max(1, entry["kind"].get("seats", 1))
        used = entry["seats"] + entry["spare"]
        if used > cap:
            report.error(rel, refuse + "mount %s has %d seats, kind %s holds %d" % (mount, used, entry["kind_id"], cap))
    creatures = 0
    for habitat in data.get("habitats") or []:
        hid = habitat.get("id", "?")
        if habitat.get("tag") not in HABITAT_TAGS:
            report.error(rel, "habitat %s: tag %r is not one of the fourteen" % (hid, habitat.get("tag")))
        if habitat.get("mode") not in MODES:
            report.error(rel, "habitat %s: mode %r is not swim, walk or leash" % (hid, habitat.get("mode")))
        creatures += int(habitat.get("capacity") or 0)
        boxes = []
        for box in habitat.get("boxes") or []:
            a, b = box
            boxes.append(([min(a[i], b[i]) for i in range(3)], [max(a[i], b[i]) for i in range(3)]))
        if not boxes:
            report.error(rel, "habitat %s has no boxes" % hid)

        def in_union(cx, cy, cz):
            return any(lo[0] <= cx <= hi[0] and lo[1] <= cy <= hi[1] and lo[2] <= cz <= hi[2] for lo, hi in boxes)

        walled = True
        for lo, hi in boxes:
            for axis, limit in enumerate((sx, sy, sz)):
                if lo[axis] < 1 or hi[axis] > limit - 2:
                    report.error(rel, refuse + "habitat %s box %s to %s is not inside the room's walls" % (hid, lo, hi))
                    walled = False
                    break
        if walled and habitat.get("mode") == "walk":
            # The server's own walk (ShowHabitat.refusal): every cell of the bottom layer, its four sides outside the union.
            open_at = None
            for lo, hi in boxes:
                for bx in range(lo[0], hi[0] + 1):
                    for bz in range(lo[2], hi[2] + 1):
                        for ox, oz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                            nx, nz = bx + ox, bz + oz
                            if open_at or in_union(nx, lo[1], nz):
                                continue
                            for up in (0, 1):
                                if not prefab.solid(nx, lo[1] + up, nz):
                                    open_at = (nx, lo[1] + up, nz)
                                    break
            if open_at:
                report.error(rel, refuse + "habitat %s: walk habitat %s needs a wall 2 high: %s is open" % (hid, hid, where_cell(open_at)))
        if walled and habitat.get("mode") == "leash":
            for item, home in (habitat.get("homes") or {}).items():
                margin = max([min(home[0] - lo[0], hi[0] + 1 - home[0], home[2] - lo[2], hi[2] + 1 - home[2]) for lo, hi in boxes] or [0])
                if margin < 1.5:
                    report.error(rel, refuse + "habitat %s: leash habitat %s: home of %s is %.2f from the edge, needs 1.5" % (hid, hid, item, max(0, margin)))
                    break
        use = habitat.get("use") or {}
        if use.get("cell") and use.get("kind"):
            kind = kinds.get(use["kind"])
            held = prefab.name(*use["cell"])
            if kind is not None and held not in kind["blocks"]:
                report.error(rel, refuse + "habitat %s use at %s holds %s, wanted %s" % (hid, where_cell(use["cell"]), held or "nothing", kind["block"]))
            elif kind is None:
                report.error(rel, "habitat %s: its use kind %s is no core kind and no kind of this pack" % (hid, use.get("kind")))
        else:
            report.error(rel, "habitat %s has no use cell (a Keeper's Hatch or Release Gate)" % hid)
        if habitat.get("fillAt", 0) < 0 or (habitat.get("capacity") or 0) < 1:
            report.error(rel, "habitat %s needs a capacity of 1 or more" % hid)
    if shown > ROOM_EXHIBITS:
        (report.warn if self_mode else report.error)(rel, "room %s shows %d exhibits, the budget is %d" % (rid, shown, ROOM_EXHIBITS))
    if creatures > ROOM_CREATURES:
        (report.warn if self_mode else report.error)(rel, "room %s has room for %d live creatures, the budget is %d (a pack room; the core's own rooms are allowed more)" % (rid, creatures, ROOM_CREATURES))
    for cell in data.get("patrons") or []:
        if not (isinstance(cell, list) and len(cell) == 3) or prefab.solid(*cell) or not prefab.solid(cell[0], cell[1] - 1, cell[2]):
            report.warn(rel, "patron cell %s is not a free cell on a floor" % (cell,))


# The spine pieces a pack's set piece may name, with the size of the box the server keeps its writes in (x, y, z):
# the rotunda, the first hall bay of an arm and an arm's end wall (MuseumPlanGenerator: pivot 17, hall x 5 to 12,
# bays 13 long, 10 tall).
SPINE_BOXES = {"rotunda": (18, 10, 19), "hall": (8, 10, 13), "end": (8, 10, 1)}
for _arm in ARMS:
    SPINE_BOXES["hall:" + _arm] = SPINE_BOXES["hall"]
    SPINE_BOXES["end:" + _arm] = SPINE_BOXES["end"]


def check_set_piece(rel, data, room_ids, room_prefabs, wings, report, prefixed, pack_name="?", core_rooms=(), self_mode=False):
    sid = data.get("id")
    if not sid:
        report.error(rel, 'has no "id"')
        return
    prefixed(rel, "set piece id", sid)
    room = data.get("room")
    # The server's lines for a pack's piece (MuseumFixtures.packPieceRefusal / packPieceDrops, m2-fix-packs).
    head = "set piece %s of pack %s" % (sid, pack_name)
    if self_mode:
        pass
    elif room == "*":
        report.error(rel, head + " is left out: a pack's set piece stands in that pack's own rooms or the spine (rotunda, hall, end), never in every room")
    elif room in core_rooms and room not in room_ids:
        report.error(rel, head + " is left out: room %s is not a room of that pack (a pack's set piece stands in its own rooms or the spine)" % room)
    elif room not in room_ids and room not in SPINE_BOXES:
        report.error(rel, "set piece %s: room %s is not a room of this pack or rotunda, hall, end" % (sid, room))
    when = data.get("when") or {}
    used = [k for k in when if k in WHEN_KINDS]
    unknown = [k for k in when if k not in WHEN_KINDS]
    if unknown:
        report.error(rel, "set piece %s: unknown condition %s" % (sid, ", ".join(unknown)))
    if len(used) != 1:
        report.error(rel, "set piece %s needs exactly one condition of %s" % (sid, ", ".join(sorted(WHEN_KINDS))))
        return
    condition = used[0]
    value = when[condition]
    stages = None
    if condition in ("museumFraction", "wingFraction"):
        if not isinstance(value, list) or not value or any(not (0 <= v <= 1) for v in value) or value != sorted(value):
            report.error(rel, "set piece %s: %s must be fractions from 0 to 1, rising" % (sid, condition))
        else:
            stages = len(value)
        if condition == "wingFraction" and data.get("wing") and data["wing"] not in wings:
            report.error(rel, "set piece %s: wing %s does not exist" % (sid, data["wing"]))
        if condition == "wingFraction" and not data.get("wing"):
            report.error(rel, "set piece %s: wingFraction needs a \"wing\"" % sid)
    elif condition == "habitatCount":
        if isinstance(value, dict) and len(value) == 1:
            stages = len(list(value.values())[0])
        else:
            report.error(rel, "set piece %s: habitatCount names one habitat id and its counts" % sid)
    elif condition == "bossDefeated":
        ids = value if isinstance(value, list) else [value]
        if not ids or not all(isinstance(i, str) and i.strip() and "|" not in i for i in ids):
            report.error(rel, "set piece %s: bossDefeated names a boss's memory id, or a list of them (any one counts), "
                              "e.g. Goblin_Gobliterator" % sid)
        stages = 1
    else:
        stages = 1
    blocks, writes = data.get("blocks"), data.get("writes")
    if not blocks and not writes and not data.get("specimen"):
        report.error(rel, "set piece %s changes nothing: give blocks, writes or a specimen" % sid)
    if blocks and stages and len(blocks) != stages:
        report.error(rel, "set piece %s has %d stages in its condition and %d blocks" % (sid, stages, len(blocks)))
    if blocks and not data.get("cell"):
        report.error(rel, "set piece %s has blocks but no cell" % sid)
    if writes and stages and len(writes) != stages:
        report.error(rel, "set piece %s has %d stages in its condition and %d lists of writes" % (sid, stages, len(writes)))
    box = room_prefabs[room][1] if room in room_prefabs else SPINE_BOXES.get(room)
    prefab = room_prefabs[room][0] if room in room_prefabs else None
    if box is not None:
        def outside(c):
            return not all(0 <= c[i] < box[i] for i in range(3))

        if data.get("cell") and blocks and outside(data["cell"][:3]) and not self_mode:
            report.error(rel, head + " is left out: its cell %s lies outside room %s" % (where_cell(data["cell"][:3]), room))
        for stage in writes or []:
            for write in stage:
                if not (isinstance(write, list) and len(write) in (4, 5) and isinstance(write[3], str)):
                    report.error(rel, "set piece %s: a write is [x, y, z, \"Block_Id\"] or [x, y, z, \"Block_Id\", \"facing\"], got %s" % (sid, write))
                    continue
                cell = write[:3]
                if OFF_PALETTE.search(write[3]):
                    report.warn(rel, "set piece %s writes %s, which is teal or cyan" % (sid, write[3]))
                if outside(cell):
                    if not self_mode:
                        report.error(rel, head + ": the write of %s at %s lies outside room %s and is dropped" % (write[3], where_cell(cell), room))
                    continue
                if prefab is not None and not all(0 < cell[i] < box[i] - 1 for i in range(3)):
                    report.warn(rel, "set piece %s writes %s into the shell of room %s at %s; keep the room closed to the void" % (sid, write[3], room, where_cell(cell)))
                elif prefab is not None and prefab.solid(*cell):
                    report.warn(rel, "set piece %s overwrites %s at %s; a stage is clearer on an air cell" % (sid, prefab.name(*cell), where_cell(cell)))


def write_zip(pack_path, out):
    src = Source(pack_path)
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as target:
        for rel in sorted(src.files):
            target.writestr(rel, src.read(rel))
    return len(src.files)


def main(argv=None):
    parser = argparse.ArgumentParser(description="Check an Aetherhaven Museum pack (no server needed).")
    parser.add_argument("pack")
    parser.add_argument("--core")
    parser.add_argument("--overlay", action="append", default=[])
    parser.add_argument("--prefix")
    parser.add_argument("--self", action="store_true", dest="self_mode")
    parser.add_argument("--zip")
    args = parser.parse_args(argv)
    if not os.path.exists(args.pack):
        print("No such pack: %s" % args.pack)
        return 2
    if args.core and not os.path.exists(args.core):
        print("No such core: %s" % args.core)
        return 2
    for overlay in args.overlay:
        if not os.path.isdir(overlay):
            print("No such overlay folder: %s" % overlay)
            return 2
    report = check_pack(args.pack, args.core, args.prefix.lower() if args.prefix else None, args.self_mode, args.overlay)
    for line in report.lines:
        print(line)
    if not args.core:
        print("NOTE: no --core given; core kinds are the built-in list, and duplicates against core wings, files that "
              "would replace core files and language keys shared with core were not checked.")
    if report.errors:
        print("museum_pack_check: FAIL, %d errors, %d warnings" % (report.errors, report.warnings))
        return 1
    if args.zip:
        count = write_zip(args.pack, args.zip)
        print("wrote %s (%d files)" % (args.zip, count))
    print("museum_pack_check: PASS, 0 errors, %d warnings" % report.warnings)
    return 0


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main())
