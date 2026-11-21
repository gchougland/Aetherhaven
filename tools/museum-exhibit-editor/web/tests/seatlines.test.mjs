// G1 step 3 (design 7): the seat-line command against this checkout's resources.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { formatSeatLine } from '../museum_math.js';
import { loadMuseum, findMuseum } from '../seatlines.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const cli = path.join(here, '..', 'seatlines.mjs');
const vectors = JSON.parse(fs.readFileSync(path.join(here, 'fixtures', 'vectors.json'), 'utf8')).vectors;
const LINE = /^\{"id":"[a-z0-9_]+(#\d+)?\/[A-Za-z0-9_]+#\d+","way":"(item|posed|specimen|figure|block|stage)","kind":"[a-z0-9_]+","item":"[A-Za-z0-9_]+","origin":\[-?\d+,-?\d+,-?\d+\],"turn":[0-3],"pos":\[-?\d+\.\d{4},-?\d+\.\d{4},-?\d+\.\d{4}\],"rotDeg":(null|\[-?\d+\.\d{3},\d+\.\d{3},-?\d+\.\d{3}\]),"scale":(null|\d+\.\d{4}),"level2":(true|false)\}$/;
const run = args => execFileSync(process.execPath, [cli, ...args], { encoding: 'utf8' });

test('the mithril sword line has the exact form of 5.3', () => {
  const line = formatSeatLine({ id: 'core_high_forge/mithril_sword#0', way: 'posed', kind: 'sword_hanger', item: 'Weapon_Sword_Mithril',
    origin: [27, 128, -14], turn: 2, pos: [18.7812, 130.1875, -18.5], rotDeg: { pitch: 0, yaw: 180, roll: 0 }, scale: 1, level2: false });
  assert.equal(line, '{"id":"core_high_forge/mithril_sword#0","way":"posed","kind":"sword_hanger","item":"Weapon_Sword_Mithril","origin":[27,128,-14],"turn":2,"pos":[18.7812,130.1875,-18.5000],"rotDeg":[0.000,180.000,0.000],"scale":1.0000,"level2":false}');
  assert.equal(formatSeatLine({ id: 'a/b#0', way: 'posed', kind: 'k', item: 'i', origin: [0, 0, 0], turn: 0, pos: [-0.00001, 0, 0], rotDeg: { pitch: -0.0001, yaw: 359.9999, roll: 0 }, scale: 1, level2: false }),
    '{"id":"a/b#0","way":"posed","kind":"k","item":"i","origin":[0,0,0],"turn":0,"pos":[0.0000,0.0000,0.0000],"rotDeg":[0.000,0.000,0.000],"scale":1.0000,"level2":false}');
});

test('the command prints one valid, sorted line per explicit item line of the room files', () => {
  const lines = run([]).split('\n').filter(Boolean);
  // the expected count comes from the data (exhibits are added and removed as the museum grows; 240 on 2026-11-20)
  const { rooms } = loadMuseum(findMuseum());
  const expected = rooms.reduce((n, r) => n + (r.slots || []).filter(l => l && typeof l.itemId === 'string' && l.itemId.trim()).length, 0);
  console.log('seat lines printed: ' + lines.length + ' (item lines in the room files: ' + expected + ')');
  assert.ok(expected > 0);
  assert.equal(lines.length, expected);
  for (const l of lines) assert.match(l, LINE);
  const ids = lines.map(l => JSON.parse(l).id);
  const sorted = [...ids].sort((a, b) => (a < b ? -1 : a > b ? 1 : 0));
  assert.deepEqual(ids, sorted);
  assert.equal(new Set(ids).size, ids.length, 'ids are unique');
});

// The vectors were recorded from a server running the data of commit 79096515, before any pose was saved. The live
// Fixtures, Rooms and Poses change whenever the owner poses an exhibit, so this test reads a frozen copy of exactly
// the files the 15 vectors need, written byte for byte with `git show 79096515:<path>`: the 12 Fixtures kinds and the 8
// Rooms files they name (no Wings or Exhibits file then set a seatOffset or yawOffset, and that commit had no Poses).
const FROZEN = path.join(here, 'fixtures', 'museum_79096515');

test('the frozen museum holds every kind and room file the vectors name, and no Poses', () => {
  for (const v of vectors) {
    assert.ok(fs.existsSync(path.join(FROZEN, 'Fixtures', v.inputs.kindFile.kind + '.json')), 'frozen kind ' + v.inputs.kindFile.kind);
    assert.ok(fs.existsSync(path.join(FROZEN, 'Rooms', v.inputs.roomFile)), 'frozen room ' + v.inputs.roomFile);
  }
  assert.ok(!fs.existsSync(path.join(FROZEN, 'Poses')), 'the vectors predate every pose');
  assert.equal(findMuseum(FROZEN), path.resolve(FROZEN));
});

test('with --modules from the vectors, the 15 vector ids give the server positions to the printed precision', () => {
  const modules = {};
  for (const v of vectors) modules[v.id.split('/')[0]] = { origin: v.inputs.roomOrigin, turn: v.inputs.roomTurn };
  const f = path.join(os.tmpdir(), 'museum_modules_' + process.pid + '.json');
  fs.writeFileSync(f, JSON.stringify(modules));
  try {
    // --level2 off: the server that printed the vectors read no Poses file (nor does the frozen copy hold one).
    const byId = new Map(run(['--resources', FROZEN, '--modules', f, '--level2', 'off']).split('\n').filter(Boolean).map(l => { const o = JSON.parse(l); return [o.id, o]; }));
    let checked = 0;
    for (const v of vectors) {
      const o = byId.get(v.id);
      assert.ok(o, 'missing ' + v.id);
      for (let k = 0; k < 3; k++) assert.ok(Math.abs(o.pos[k] - v.serverOutput.position[k]) <= 1e-4 + 5e-5, `${v.id} pos[${k}] ${o.pos[k]} vs ${v.serverOutput.position[k]}`);
      const yaw = v.serverOutput.rotationRadians.yaw * 180 / Math.PI;
      const d = Math.abs(((o.rotDeg[1] - yaw) % 360 + 540) % 360 - 180);
      assert.ok(d <= 0.01, `${v.id} yaw ${o.rotDeg[1]} vs ${yaw}`);
      checked++;
    }
    assert.equal(checked, 15);
  } finally { fs.rmSync(f, { force: true }); }
});

test('--from-dump: the dump\'s way wins (design 5.4), so a prize-table trophy the server shows as a block prints its cell', () => {
  // Server line read from final.jar's museum_seats.jsonl (run _runs/v5/m2-poses/f-p), 2026-11-20.
  const server = '{"id":"core_festival_green/autumn_table#0","way":"block","kind":"prize_table","item":"Aetherhaven_Trophy_Hallows_Eve","origin":[18,128,27],"turn":1,"pos":[27.0000,130.0000,24.0000],"rotDeg":null,"scale":null,"level2":false}';
  const f = path.join(os.tmpdir(), 'museum_dump_' + process.pid + '.jsonl');
  fs.writeFileSync(f, '{"header":"museum_seats","schema":1}\n' + server + '\n');
  try {
    const lines = run(['--from-dump', f, '--level2', 'off']).split('\n').filter(Boolean);
    assert.ok(lines.includes(server), 'the trophy line equals the server\'s byte for byte');
    const other = lines.map(l => JSON.parse(l)).find(o => o.id === 'core_festival_green/autumn_table#1');
    assert.equal(other.way, 'posed', 'a seat the dump does not name keeps the kind\'s way');
  } finally { fs.unlinkSync(f); }
});
