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
- which handles each way of showing has: a posed item can be moved, turned, tilted and scaled; an item-way piece
  can be moved and scaled at Kind (turning it is per item only); a specimen moved, turned and scaled; a figure moved
  (at Kind through its first seat's point, or per item) and turned per item only, never scaled; blocks, stages and
  habitats have no handle, and the editor says why;
- the order in which the numbers are combined (room file, per-item pose, exhibit, family pose, kind pose), checked
  against 15 seats whose numbers were read from a real server's saves.

Inferred, and labelled in the editor:
- **"sent, not yet seen in the client"**: tilt (pitch and roll) reaches the client, but nobody has yet seen the client
  turn a model by it.
- **"moves in game"**: item-way weapons lean, turn and bob in game; the editor draws them still.
- **"Idle frame 0"**: specimens play their Idle in game; the editor draws its first frame.
- The picture itself is a reconstruction of the client from its files: model units (32 a block for fixtures, 64 for
  entities), the half turn of entities, and that a posed item is drawn as its model are inferred, not read from the
  client.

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
festival trophies) stands as its block, and the editor offers no handle for it.

## For developers

```powershell
cd tools\museum-exhibit-editor
$env:PYTHONPATH = "src"; python -m unittest discover -s tests -v      # standard library only
node --test "web/tests/*.test.mjs"                                      # the page's math against the server
```

`py -m pytest` also works where pytest is installed (`pytest.ini`). The Python tests never write inside the repo:
they work on temporary copies of real kind files.
