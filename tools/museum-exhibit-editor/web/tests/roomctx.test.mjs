// Room context: a room prefab's blocks in a mount's fixture frame (museum_math.js blockToFixture / contextBlocks),
// checked on the shipped Reef room around both Hoist Winches, and for every placement turn of a room.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import * as M from '../museum_math.js';

const here = path.dirname(fileURLToPath(import.meta.url));
const RES = path.resolve(here, '..', '..', '..', '..', 'src', 'main', 'resources', 'Server');
const readJson = p => JSON.parse(fs.readFileSync(p, 'utf8').replace(/^﻿/, ''));
const room = readJson(path.join(RES, 'Aetherhaven', 'Museum', 'Rooms', 'core_angler_reef.json'));
const prefab = readJson(path.join(RES, 'Prefabs', room.prefab));
const hoist = readJson(path.join(RES, 'Aetherhaven', 'Museum', 'Fixtures', 'hoist_winch.json'));
const hoists = room.slots.filter(s => s.kind === 'hoist_winch');
const at = new Map(prefab.blocks.map(b => [b.x + ',' + b.y + ',' + b.z, b]));
const near = (a, b, msg) => a.forEach((v, i) => assert.ok(Math.abs(v - b[i]) < 1e-9, `${msg}: ${JSON.stringify(a)} != ${JSON.stringify(b)}`));
const IDENTITY = [1, 0, 0, 0, 1, 0, 0, 0, 1];

test('the Reef room has two hoist winches, and its prefab holds the winch block at each cell', () => {
  assert.equal(hoists.length, 2);
  for (const s of hoists) assert.equal(at.get(s.cell.join(','))?.name, hoist.block);
});

for (const s of hoists) {
  test(`winch block of mount ${s.mount} lands at the fixture origin, unturned, front to +Z`, () => {
    const b = at.get(s.cell.join(','));
    const f = M.blockToFixture(b, s.cell, s.facing);
    near(f.base, [0, 0, 0], 'bottom centre');
    near(f.centre, [0, 0.5, 0], 'centre');
    near(f.rot, IDENTITY, 'rotation');
    near(M.applyAffine(f.matrix, [0, 0, 1]), [0, 0, 1], 'model front');
  });
  test(`rig of mount ${s.mount}: small chain under the winch's iron block, a V sling of small chain under the rig layer`, () => {
    // Read from the shipped room, relative to the winch: no rig cell is pinned, so the prefab may move a layer or a
    // station and still pass, but a broken column or a sling without its partner or joints fails.
    const shape = M.contextBlocks(prefab, { cell: s.cell, facing: s.facing, kindCells: hoist.cells, points: M.seatPoints(hoist), radius: 6 });
    const byCell = new Map(shape.blocks.map(e => [e.cellF.join(','), e.block]));
    const name = (x, y, z) => byCell.get(`${x},${y},${z}`)?.name;
    // the winch's own small chain runs straight up from the winch to an iron pulley in the rig layer B
    let B = 1;
    while (name(0, B, 0) === 'Deco_Iron_Chain_Small') B++;
    assert.ok(B >= 3, `small chain above the winch, up to y ${B}: ${name(0, 1, 0)}`);
    assert.equal(name(0, B, 0), 'Metal_Iron_Decorative', 'iron pulley over the chain');
    assert.ok(shape.blocks.some(e => e.block.name === 'Wood_Darkwood_Beam' && e.cellF[1] === B), 'darkwood beams in the rig layer');
    // every sling chain near the hoist is half of a V: two slanted links side by side one layer under the rig layer,
    // turned opposite ways, each hanging from an iron joint in the rig layer
    const slings = shape.blocks.filter(e => e.block.name === 'Aetherhaven_Museum_Sling_Chain');
    const vees = [];
    for (const e of slings) {
      const [x, y, z] = e.cellF;
      assert.equal(y, B - 1, `sling at ${e.cellF} hangs one layer under the rig layer`);
      const left = byCell.get(`${x},${y},${z - 1}`)?.name === e.block.name, right = byCell.get(`${x},${y},${z + 1}`)?.name === e.block.name;
      assert.ok(left !== right, `sling at ${e.cellF} has exactly one partner beside it`);
      if (!right) continue;
      const other = byCell.get(`${x},${y},${z + 1}`);
      assert.notEqual(other.rotation || 0, e.block.rotation || 0, `V at ${e.cellF}: the two links slant opposite ways`);
      assert.equal(name(x, B, z - 1), 'Metal_Iron_Decorative', `V at ${e.cellF}: iron joint over its outer end`);
      assert.equal(name(x, B, z + 2), 'Metal_Iron_Decorative', `V at ${e.cellF}: iron joint over its other end`);
      vees.push([x, z + 0.5]);
    }
    const own = vees.find(v => v[0] === 0);
    assert.ok(own, 'a V sling in the winch\'s own line: ' + JSON.stringify(vees));
    assert.equal(shape.blocks.filter(e => e.block.name === 'Deco_Iron_Chains' || e.block.name === 'Deco_Iron_Chains_Vertical').length, 0, 'no large chain left');
    // Support (never cut away), with a seat this test controls (cradled in that V), not the saved one: the owner moves
    // the hoist seat in the editor, and the band follows it.
    const seat = [0, B - 0.75, own[1]];
    const got = M.contextBlocks(prefab, { cell: s.cell, facing: s.facing, kindCells: hoist.cells, points: [seat], seats: [seat], radius: 6, hang: true });
    const sup = new Set(got.blocks.filter(e => e.support).map(e => e.cellF.join(',')));
    const rigMembers = got.blocks.filter(e => e.block.name === 'Metal_Iron_Decorative' || e.block.name === 'Wood_Darkwood_Beam');
    for (const e of rigMembers) if (e.cellF[1] === B && Math.abs(e.cellF[0]) <= 2 && e.cellF[2] >= 0 && e.cellF[2] <= own[1] + 1.5) assert.ok(e.support, 'rig layer support ' + e.cellF);
    // The other exhibit can be visible behind this rig. Check both V slings on this pair of rails.
    const ownSlings = vees.filter(([x, z]) => Math.abs(x) <= 2 && z === own[1]);
    assert.equal(ownSlings.length, 2, 'two V slings cradle the specimen');
    for (const [x, z] of ownSlings) {
      for (const link of [z - 0.5, z + 0.5]) {
        assert.ok(sup.has([x, B - 1, link].join(',')), 'sling support ' + [x, B - 1, link]);
      }
    }
    for (let y = B - 2; y < B; y++) assert.ok(sup.has(`0,${y},0`), 'winch chain support at y ' + y);
    // under the rig layer only chain is rig: the lantern, the tank rims and hatches beside it are room
    assert.ok(got.blocks.every(e => !e.support || e.cellF[1] >= B || /Chain|Sling/.test(e.block.name)),
      'room under the rig layer marked support: ' + got.blocks.filter(e => e.support && e.cellF[1] < B && !/Chain|Sling/.test(e.block.name)).map(e => e.block.name + ' ' + e.cellF));
    assert.ok(got.blocks.filter(e => e.block.name === 'Deco_Lantern_Ceiling').every(e => !e.support), 'the lantern is room');
    assert.ok(got.blocks.filter(e => e.cellF[2] < 0).every(e => !e.support), 'nothing behind the winch is rig');
    // the own cell is left to the editor's fixture drawing
    assert.equal(byCell.get('0,0,0'), undefined);
    assert.equal(got.skipped.own, 1);
    // a beam (rotation 4, along room z) turns about its cell's centre: it stays inside its cell
    const beam = got.blocks.find(e => e.block.name === 'Wood_Darkwood_Beam' && e.block.rotation === 4);
    near(M.applyAffine(beam.matrix, [0, 0.5, 0]), beam.centre, 'beam pivot');
  });
}

test('every placement turn of the room gives the same fixture frame (both hoists, every block nearby)', () => {
  const origin = [100, 64, -40];
  for (const s of hoists) {
    const base = M.contextBlocks(prefab, { cell: s.cell, facing: s.facing, kindCells: hoist.cells, points: M.seatPoints(hoist), radius: 4 });
    for (let turn = 0; turn < 4; turn++) {
      const st = M.seat({ origin, turn, cell: s.cell, facing: s.facing, kind: hoist });
      const wFacing = M.turnFacing(turn, s.facing);
      for (const e of base.blocks) {
        const b = e.block;
        const [tx, tz] = M.turnCell(turn, b.x, b.z);
        const wb = { x: origin[0] + tx, y: origin[1] + b.y, z: origin[2] + tz, rotation: M.turnRotation(b.rotation || 0, turn) };
        const w = M.blockToFixture(wb, st.anchor, wFacing);
        near(w.matrix, e.matrix, `turn ${turn} ${b.name} at ${b.x},${b.y},${b.z}`);
      }
      // and the winch itself, placed turned, still lands at the origin with no turn
      const wb = at.get(s.cell.join(','));
      const [tx, tz] = M.turnCell(turn, wb.x, wb.z);
      const w = M.blockToFixture({ x: origin[0] + tx, y: origin[1] + wb.y, z: origin[2] + tz, rotation: M.turnRotation(wb.rotation, turn) }, st.anchor, wFacing);
      near(w.base, [0, 0, 0], 'turn ' + turn + ' winch base');
      near(w.rot, IDENTITY, 'turn ' + turn + ' winch rotation');
    }
  }
});

test('every facing: a kind block placed with rotation = facing lands unturned at the origin', () => {
  M.FACINGS.forEach((facing, i) => {
    const f = M.blockToFixture({ x: 3, y: 2, z: 5, rotation: i }, [3, 2, 5], facing);
    near(f.base, [0, 0, 0], facing);
    near(f.rot, IDENTITY, facing);
  });
});

test('roomToFixtureMatrix agrees with roomToFixture', () => {
  for (const facing of M.FACINGS) for (const p of [[0, 0, 0], [7.5, 5, 4.5], [-3.25, 1, 9]]) near(M.applyAffine(M.roomToFixtureMatrix([7, 1, 4], facing), p), M.roomToFixture(p, [7, 1, 4], facing), facing);
});

test('blockRotation: yaw 1 turns the front (+Z) east, pitch 1 lays an upright beam along z', () => {
  near(M.applyAffine([...M.blockRotation(1).slice(0, 3), 0, ...M.blockRotation(1).slice(3, 6), 0, ...M.blockRotation(1).slice(6), 0], [0, 0, 1]), [1, 0, 0], 'yaw 1');
  const p = M.blockRotation(4);
  near([p[1], p[4], p[7]], [0, 0, 1], 'pitch 1: model up -> +z');
  for (let i = 0; i < 64; i++) for (let t = 0; t < 4; t++) assert.ok(Number.isInteger(M.turnRotation(i, t)));
});

test('fluids are kept in the box and drawn; fillers are skipped', () => {
  const pf = { blocks: [{ x: 7, y: 1, z: 4, name: 'X', rotation: 3 }, { x: 6, y: 1, z: 4, name: 'X', filler: 1 }],
    fluids: [{ x: 7, y: 1, z: 5, name: 'Water_Source', level: 1 }, { x: 40, y: 1, z: 5, name: 'Water_Source', level: 1 }] };
  const got = M.contextBlocks(pf, { cell: [7, 1, 4], facing: 'west', kindCells: [[0, 0, 0]], points: [[0, 4, 2]], radius: 6 });
  assert.equal(got.fluids.length, 1);
  near(got.fluids[0].centre, [1, 0.5, 0], 'fluid cell');
  assert.equal(got.skipped.filler, 1);
  assert.equal(got.blocks.length, 0);
});

test('seatOutside: a hoist seat hangs well above and out of its cell, a plinth seat is inside', () => {
  // (a seat this test owns: the shipped hoist seat is the owner's to move in the editor)
  const kind = { cells: [[0, 0, 0]], seats: [{ point: [0.5, 3.7, 1.4] }] };
  const [r, u, f] = M.seatPoints(kind)[0];
  assert.ok(Math.abs(M.seatOutside(kind) - Math.hypot(Math.max(0, Math.abs(r) - 0.5), u - 1, Math.max(0, Math.abs(f) - 0.5))) < 1e-9);
  assert.ok(M.seatOutside(kind) >= 1.5, 'the hoist frames the room');
  assert.ok(M.seatPoints(hoist).length >= 1, 'the shipped hoist has a seat');
  assert.equal(M.seatOutside({ cells: [[0, 0, 0]], seats: [{ point: [0, 1, 0] }] }), 0);
});
