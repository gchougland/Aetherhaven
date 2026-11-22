# Museum Exhibit Editor

A small 3D editor for the museum. Pick an exhibit, see it on its own fixture model, move, turn or scale it with
the gizmo or by typing numbers, then save. Saving changes only the numbers you moved.

## Start it

```powershell
tools\museum-exhibit-editor\run.ps1
```

It opens its own window: Edge in app mode, or Chrome, or your default browser if neither is found. Nothing to
install: it uses Python's standard library and a copy of three.js (r170, MIT) kept in `web\vendor\three\`. It is a
browser window rather than PySide6 like the other editors, because a PySide6 3D view would need installs.

The window keeps its own profile in `%LOCALAPPDATA%\Aetherhaven\museum-exhibit-editor\edge-profile`, so it never
touches your normal Edge. Closing the window stops the editor. Ctrl+C in the console stops it too.

Options (all optional):

| Option | What it does |
|---|---|
| `--port N` | the port on 127.0.0.1 (default: a free one) |
| `--resources DIR` | the mod's `src\main\resources` (default: this checkout; env `AETHERHAVEN_MUSEUM_RESOURCES`) |
| `--assets ZIP` | the game's `Assets.zip` (default: the release install under `%APPDATA%\Hytale`; env `AETHERHAVEN_HYTALE_ASSETS`). Without it, vanilla models show as grey boxes |
| `--seat-dump FILE` | a `museum_seats.jsonl` written by the server, to see the server's own numbers and the spare seats (env `AETHERHAVEN_MUSEUM_SEAT_DUMP`) |
| `--packs DIR;DIR` | extra resource roots whose `Poses` files are shown, never written (env `AETHERHAVEN_MUSEUM_PACKS`) |
| `--no-browser` | start only the server, with no window; it then runs until stopped (for scripts and tests) |

The first console line is always `Museum Exhibit Editor on http://127.0.0.1:<port>/`.

## The room around the fixture

**Room** in the toolbar (key G) draws the real room around the selected fixture, read from the room's prefab
(`Server/Prefabs/...`, named by the room file): every block within the chosen distance (3, 6, 9 or 12 blocks, 6 by
default) of the fixture and its seats, with its own model or cube textures, slightly darker so the exhibit stands out.
It is only for lining things up: it cannot be selected and is never written.

- It is on by default for fixtures whose exhibit sits outside the fixture itself (the Hoist Winch, the Keepers Hatch,
  the Picture Frame) and off for the rest. Turning it on or off is remembered for that kind of fixture, and the distance
  is remembered too (in `exhibit_editor_config.json`).
- Whatever stands between the camera and the exhibit (walls, tanks, lamps) is cut away as the camera moves; the floor
  always stays. Walls are drawn from the inside only, so from outside the room you see in.
- For the Hoist Winch the beams and chains the whale and the shark hang from stay at nearly full colour, are never cut
  away, and the first camera stands back so the winch, the exhibit and the rig are all in view.
- Not drawn: set pieces that the game adds later (the whale lamps, festival dressing) and live water in the tanks.

## What it writes

Only two kinds of file, and nothing else ever:

1. **Kind files** `src\main\resources\Server\Aetherhaven\Museum\Fixtures\<kind>.json`: a seat's `point`, and `pose`
   or `poseByFamily.<Family>` (pitch, yaw, roll, scale). The game reads these today. One kind number moves every
   exhibit that shares it, and the editor shows you how many before you save.
2. **`src\main\resources\Server\Aetherhaven\Museum\Poses\core.json`**: a pose for one item on one kind of fixture.
   The game does not read this file until its loader `MuseumPoses.java` exists in the repository. Until then such
   poses are marked "not read by the game yet"; the mark goes away by itself once that file is there.

How a save behaves:
- In a kind file only the number tokens you changed are replaced. The layout, spacing, line endings and key order
  stay as they were. A key or a `pose` / family pose is added only when you set something the game currently reads
  as 0, and it is written in the style of its neighbours. Saving with nothing changed leaves the file byte for byte
  the same.
- `Poses\core.json` belongs to the editor: it is rewritten whole, sorted, one entry per line. A pose you set back
  to what the item would inherit is removed.
- Every file is checked before anything is written, and either all files of a save are written or none.
- If a file changed on disk since the editor read it (you edited it by hand, or another window saved), the save is
  refused and nothing is written. Reload and try again.
- It never writes room, wing or exhibit files, the game's `Assets.zip`, packs or the jar. Its own settings go to
  `exhibit_editor_config.json` beside this README (git-ignored; not game data).

## What is exact and what is inferred

Exact, read from the files and the server's code:
- which handles each way of showing has: a posed item and a specimen can be moved, turned, tilted and scaled at both
  levels; an item-way piece can be moved and scaled at Kind, and turned and tilted per item ("This item"); a figure
  is moved (at Kind through its first seat's point, or per item) and turned per item only, never tilted or scaled; a
  block (a flower in a planter bed, an ore, a crystal) has no handle at Kind, but per item it can be moved, turned,
  tilted and scaled, and is then shown as a model instead of a real block; a habitat resident (a fish in its tank, a
  critter in its pen) has only a size, set per item ("This item", the scale handle or the Scale field; saved in
  `Poses/core.json` under its habitat's Keeper's Hatch or Release Gate), never moved or turned, because the game
  places it and it swims or walks; stages have no handle. Wherever a handle is missing, a line beside it says why;
- what a stage shows: the fixture's state block for the number of exhibits on it (the Series Shelf's spines), or
  for the item given (the Hide Frame's hide), as the server's rule picks it, with every exhibit of the mount placed;
- the order in which the numbers are combined (room file, per-item pose, exhibit, family pose, kind pose), checked
  against 15 seats whose numbers were read from a real server's saves.

Inferred, and labelled in the editor:
- **"sent, not yet seen in the client"**: tilt (pitch and roll) reaches the client, but nobody has yet seen the client
  turn a model by it.
- **"moves in game"**: item-way weapons lean, turn and bob in game; the editor draws them still.
- **Specimens are still**: the game sends the static model and folds the turn that frame 0 of its Idle gives the body
  (the fish lie on their side there) into the pose it sends; the editor draws the same (the body as at Idle frame 0,
  limbs in their rest pose), so the stored pose numbers mean the same picture in both.
- The picture itself is a reconstruction of the client from its files: model units (32 a block for fixtures, 64 for
  entities), the half turn of entities, and that a posed item is drawn as its model are inferred, not read from the
  client.
- Glass (partly transparent texels: the bell jar, the tank, the pen, display cases) is drawn see-through, so what
  stands inside shows. Whether the game blends it the same way was not checked in the client.
- Armour on a figure hangs on the figure's rig by the armour model's own node names; the client's armour path was
  not read.
- Habitat residents are drawn at their home point (or the middle of the first box's floor, spread along it when
  several share it) at their set size, else fitted to the box; every resident of the habitat is drawn, the selected
  one in full. In game they swim or walk, and the planner may seat them elsewhere in the box. An unset size is the
  game's fit rule worked out from the model's hitbox (a model without one is fitted by its mesh, approximate).

Compare these four in game first (type the name in the search box):

1. **Mithril Sword** on the Sword Hanger (`core_high_forge/mithril_sword#0`): give it a roll in the editor, save, and
   see whether the game tilts it the same way. On a wall hanger the sword is turned yaw 90, so "roll" leans the blade
   toward or away from the wall and "pitch" tilts it in the wall's plane. That is the server's order of turns.
2. **Ruby** on the Lapidary Tray (`core_seam/lapidary#1`): an item-way gem. Its size is the tray's pose scale (0.28);
   the dropped-item bob is not drawn.
3. **Snapjaw** on the Catch Board (`core_angler_rivers/catch_board#0`): head to the left, fins up, scale 0.48.
4. **Iron Shield** on the Shield Boss (`core_forge_line/iron_shield#0`): by the reconstructed rules its face points at
   the wall. If the game shows its face to the room, the half-turn rule is wrong, not your data.

Shown differently from the plan, by the server's own rule: a posed seat whose item has no model of its own (the
festival trophies) stands as its block, and the editor offers no handle for it at Kind.

## For developers

```powershell
cd tools\museum-exhibit-editor
$env:PYTHONPATH = "src"; python -m unittest discover -s tests -v      # standard library only
node --test "web/tests/*.test.mjs"                                      # the page's math against the server
```

Page self-tests (run the server with `--no-browser --port N --resources <a copy>`, because some save): open
`?exhibit=<id>&selftest=kind-move-turn`, `item-tilt-scale`, `undo` or `block-drag` (a block seat with no entry yet); `?selftest=draw-all` selects every row and
fails on any row that draws no fixture, no exhibit, a grey placeholder, an armour piece without a model, or an empty
room (or a room block it cannot find) where the room is on. `?room=1` / `?room=0` and `?radius=N` set the room for one
visit without saving the choice. The page
title becomes `selftest pass` or `selftest fail: ...`.

`py -m pytest` also works where pytest is installed (`pytest.ini`). The Python tests never write inside the repo:
they work on temporary copies of real kind files.
