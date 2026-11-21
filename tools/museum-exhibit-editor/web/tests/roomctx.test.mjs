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
  test(`rig of mount ${s.mount}: chain under the winch's beam, beams at y 5 either side of the seat`, () => {
    const got = M.contextBlocks(prefab, { cell: s.cell, facing: s.facing, kindCells: hoist.cells, points: M.seatPoints(hoist), radius: 6, hang: true });
    const byCell = new Map(got.blocks.map(e => [e.cellF.join(','), e.block.name]));
    for (let y = 1; y <= 4; y++) assert.equal(byCell.get(`0,${y},0`), 'Deco_Iron_Chains_Vertical', 'chain at y ' + y);
    assert.equal(byCell.get('0,5,0'), 'Metal_Iron_Decorative');
    // the darkwood beams lie across at y 5 over the winch (z 0) and beyond the seat (z 3); the seat (0,4,2) between,
    // under the chain sling at x -1 (z 1 and 2)
    const beams = got.blocks.filter(e => e.block.name === 'Wood_Darkwood_Beam' && e.cellF[1] === 5).map(e => e.cellF[2]);
    assert.ok(beams.includes(0) && beams.includes(3), 'beam z ' + JSON.stringify(beams));
    for (const z of [1, 2]) assert.ok([-1, 0, 1].some(x => byCell.get(`${x},5,${z}`) === 'Deco_Iron_Chains'), 'sling at z ' + z);
    // the whole rig layer is support (never cut away); the lantern beside the whale and the ceiling are not
    const sup = new Set(got.blocks.filter(e => e.support).map(e => e.cellF.join(',')));
    for (const e of got.blocks) if (e.cellF[1] === 5 && Math.abs(e.cellF[0]) <= 2 && e.cellF[2] >= 0 && e.cellF[2] <= 3) assert.ok(e.support, 'support ' + e.cellF);
    assert.ok(sup.has('0,5,0') && sup.has('0,5,3'));
    assert.ok(got.blocks.every(e => !e.support || e.cellF[1] === 5));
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

test('seatOutside: the hoist seat is 3 up and 1.5 out of its cell, a plinth seat is inside', () => {
  assert.ok(Math.abs(M.seatOutside(hoist) - Math.hypot(3, 1.5)) < 1e-9);
  assert.equal(M.seatOutside({ cells: [[0, 0, 0]], seats: [{ point: [0, 1, 0] }] }), 0);
});
