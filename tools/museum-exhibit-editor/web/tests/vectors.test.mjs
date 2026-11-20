// G1 steps 1 and 2 (design 7): museum_math.js against the 15 seats read from a real server's save, and the angle
// round trip of 4.6. Run: node --test tools/museum-exhibit-editor/web/tests/
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import * as M from '../museum_math.js';

const here = path.dirname(fileURLToPath(import.meta.url));
const vectors = JSON.parse(fs.readFileSync(path.join(here, 'fixtures', 'vectors.json'), 'utf8')).vectors;

function ctxOf(v) {
  const i = v.inputs;
  const mount = M.mountsOfRoom({ id: v.id.split('/')[0], slots: i.slotLines })[0];
  const s = v.way === 'figure' ? 0 : i.seat;
  const line = mount.lines.find(l => l.seat === s) || mount.lines[0];
  return {
    origin: i.roomOrigin, turn: i.roomTurn, cell: mount.cell, facing: mount.facing, kind: i.kindFile, seat: s,
    slot: line.slot, exhibit: { scale: i.exhibitScale, seatOffset: i.exhibitSeatOffset, yawOffset: i.exhibitYawOffset },
    entry: null, itemId: line.itemId,
  };
}
const angleDiff = (a, b) => { const d = Math.abs(((a - b) % (2 * Math.PI) + 3 * Math.PI) % (2 * Math.PI) - Math.PI); return d; };

test('there are 15 vectors', () => assert.equal(vectors.length, 15));

for (const v of vectors) {
  test('vector ' + v.id + ' (' + v.way + ')', () => {
    const ctx = ctxOf(v);
    assert.equal(M.familyOf(v.inputs.item), v.inputs.itemFamily ?? null, 'family');
    const t = M.transformOf(v.way, ctx, { itemScale: v.inputs.itemScaleFromAssets ?? 1, plainBlock: false });
    const out = v.serverOutput;
    for (let k = 0; k < 3; k++) assert.ok(Math.abs(t.pos[k] - out.position[k]) <= 1e-4, `pos[${k}] ${t.pos[k]} vs ${out.position[k]}`);
    for (const a of ['pitch', 'yaw', 'roll']) assert.ok(angleDiff(t.rotRad[a], out.rotationRadians[a]) <= 1e-4, `${a} ${t.rotRad[a]} vs ${out.rotationRadians[a]}`);
    assert.ok(Math.abs(t.scaleSent - out.scale) <= 1e-4, `scaleSent ${t.scaleSent} vs ${out.scale}`);
  });
}

test('every way of the vectors is present', () => {
  assert.deepEqual([...new Set(vectors.map(v => v.way))].sort(), ['figure', 'item', 'posed', 'specimen']);
});

test('drawn axes pin the half turn (4.2): shield +X -> (0,0,-1), snapjaw +Z -> (-1,0,0)', () => {
  const near = (a, b) => a.every((c, i) => Math.abs(c - b[i]) <= 1e-6);
  const shield = vectors.find(v => v.id === 'core_forge_line/iron_shield#0');
  const ts = M.transformOf('posed', M.fixtureCtx(ctxOf(shield)), {});
  assert.ok(near(M.drawnAxes(ts.rotDeg).x, [0, 0, -1]), JSON.stringify(M.drawnAxes(ts.rotDeg)));
  const snap = vectors.find(v => v.id === 'core_angler_rivers/catch_board#0');
  const tf = M.transformOf('specimen', M.fixtureCtx(ctxOf(snap)), {});
  assert.ok(near(M.drawnAxes(tf.rotDeg).z, [-1, 0, 0]), JSON.stringify(M.drawnAxes(tf.rotDeg)));
  assert.equal(M.ENTITY_HALF_TURN_DEG, 180);
});

test('the fixture frame: a seat point is drawn at itself, sword hanger seat yaw 180 + pose 90', () => {
  const sw = vectors.find(v => v.id === 'core_high_forge/mithril_sword#0');
  const t = M.transformOf('posed', M.fixtureCtx(ctxOf(sw)), {});
  assert.deepEqual(t.pos.map(x => +x.toFixed(6)), [0, 0.1875, -0.2812]);
  assert.equal(t.rotDeg.yaw, 270);
});

test('Level 2 entry adds its offset once and replaces the pose whole', () => {
  const sw = vectors.find(v => v.id === 'core_high_forge/mithril_sword#0');
  const E = { kind: 'sword_hanger', itemId: 'Weapon_Sword_Mithril', offset: [0, 0.0313, 0], pitch: 0, yaw: 90, roll: 12.5, scale: 1.2 };
  const t = M.transformOf('posed', M.fixtureCtx({ ...ctxOf(sw), entry: E }), {});
  assert.ok(Math.abs(t.pos[1] - (0.1875 + 0.0313)) < 1e-9);
  assert.equal(t.rotDeg.roll, 12.5);
  assert.equal(t.scale, 1.2);
  // item way: pose yaw is ignored at Level 1, the entry's yaw counts
  const gem = vectors.find(v => v.id === 'core_seam/lapidary#1');
  const g0 = M.transformOf('item', M.fixtureCtx(ctxOf(gem)), {});
  assert.equal(g0.rotDeg.yaw, 180);
  const g1 = M.transformOf('item', M.fixtureCtx({ ...ctxOf(gem), entry: { yaw: 30, scale: 0 } }), {});
  assert.equal(g1.rotDeg.yaw, 210);
  assert.equal(g1.scale, 0.28, 'scale 0 in the entry inherits the kind pose');
});

test('targetOf offers only what the way sends', () => {
  const k = { kind: 'tool_board', seats: [{ point: [0, 0, 0] }], pose: { yaw: 90 }, poseByFamily: { Shovel: {} } };
  assert.equal(M.targetOf(1, 'posed', k, 'Shovel').path, 'poseByFamily.Shovel');
  assert.equal(M.targetOf(1, 'posed', k, 'Hoe').path, 'pose');
  assert.equal(M.targetOf(1, 'item', k, null).fields.yaw, false);
  assert.equal(M.targetOf(2, 'item', k, null).fields.yaw, true);
  assert.equal(M.targetOf(1, 'figure', k, null).fields.yaw, false);
  assert.ok(M.targetOf(1, 'block', k, null).none);
  assert.equal(M.targetOf(1, 'posed', { kind: 'x', seats: [[0, 1, 0]] }, null).pointPath, 'seats[0]');
});

test('angle round trip (4.6): nearestEuler(quatFromEulerYXZ(e), e) == e for 10,000 seeded triples', () => {
  let s = 0x5eed1234;
  const rnd = () => { s |= 0; s = (s + 0x6d2b79f5) | 0; let t = Math.imul(s ^ (s >>> 15), 1 | s); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
  let worst = 0;
  for (let i = 0; i < 10000; i++) {
    const e = { pitch: -89 + 178 * rnd(), yaw: -360 + 720 * rnd(), roll: -360 + 720 * rnd() };
    if (Math.abs(e.pitch) >= 89) continue;
    const back = M.nearestEuler(M.quatFromEulerYXZ(e), e);
    for (const a of ['pitch', 'yaw', 'roll']) worst = Math.max(worst, Math.abs(back[a] - e[a]));
  }
  assert.ok(worst <= 1e-6, 'worst ' + worst);
  console.log('round trip worst error (deg): ' + worst.toExponential(2));
});

test('nearestEuler keeps 350 near 350 and picks the flipped solution when it is nearer', () => {
  const q = M.quatFromEulerYXZ({ pitch: 0, yaw: -10, roll: 0 });
  assert.ok(Math.abs(M.nearestEuler(q, { pitch: 0, yaw: 350, roll: 0 }).yaw - 350) < 1e-9);
  const q2 = M.quatFromEulerYXZ({ pitch: 170, yaw: 0, roll: 0 });
  const r = M.nearestEuler(q2, { pitch: 170, yaw: 0, roll: 0 });
  assert.ok(Math.abs(r.pitch - 170) < 1e-6 && Math.abs(r.yaw) < 1e-6 && Math.abs(r.roll) < 1e-6, JSON.stringify(r));
});
