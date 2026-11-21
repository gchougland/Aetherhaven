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

test('pinned contract (feedback 1): item way tilts only by its entry; specimen by entry, else the kind pose', () => {
  const gem = vectors.find(v => v.id === 'core_seam/lapidary#1');
  const g0 = M.transformOf('item', M.fixtureCtx(ctxOf(gem)), {});
  assert.deepEqual([g0.rotDeg.pitch, g0.rotDeg.roll], [0, 0], 'no entry: the item way is never tilted');
  const g1 = M.transformOf('item', M.fixtureCtx({ ...ctxOf(gem), entry: { offset: [0, 0, 0], pitch: 20, yaw: 30, roll: -15, scale: 0 } }), {});
  assert.deepEqual([g1.rotDeg.pitch, g1.rotDeg.yaw, g1.rotDeg.roll], [20, 210, -15]);
  // a kind pose pitch/roll on an item-way kind is ignored
  const tilted = { ...ctxOf(gem).kind, pose: { pitch: 33, yaw: 44, roll: 55, scale: 0.28 } };
  const g2 = M.transformOf('item', M.fixtureCtx({ ...ctxOf(gem), kind: tilted }), {});
  assert.deepEqual([g2.rotDeg.pitch, g2.rotDeg.yaw, g2.rotDeg.roll], [0, 180, 0]);
  const fish = vectors.find(v => v.id === 'core_angler_rivers/catch_board#0');
  const kindTilt = { ...ctxOf(fish).kind, pose: { pitch: 10, yaw: 270, roll: 5, scale: 0.48 } };
  const s1 = M.transformOf('specimen', M.fixtureCtx({ ...ctxOf(fish), kind: kindTilt }), {});
  assert.deepEqual([s1.rotDeg.pitch, s1.rotDeg.yaw, s1.rotDeg.roll], [10, 90, 5], 'specimen: P = kind.pose, yaw = seatYaw 180 + 270');
  const s2 = M.transformOf('specimen', M.fixtureCtx({ ...ctxOf(fish), kind: kindTilt, entry: { pitch: -7, yaw: 0, roll: 3, scale: 0 } }), {});
  assert.deepEqual([s2.rotDeg.pitch, s2.rotDeg.yaw, s2.rotDeg.roll], [-7, 180, 3], 'specimen: the entry replaces the kind pose whole');
  // the figure stays yaw only
  const f = M.transformOf('figure', M.fixtureCtx({ kind: { seats: [[0, 0.5, 0]] }, seat: 0, entry: { pitch: 20, yaw: 15, roll: 9 } }), {});
  assert.deepEqual([f.rotDeg.pitch, f.rotDeg.yaw, f.rotDeg.roll], [0, 195, 0]);
});

test('handle table (feedback 1, 2): what each target offers, and a reason for every missing handle', () => {
  const k = { kind: 'k', seats: [{ point: [0, 0, 0] }], pose: { yaw: 0 } };
  const f = (lv, way) => M.targetOf(lv, way, k, null);
  const on = t => ['position', 'pitch', 'yaw', 'roll', 'scale'].filter(x => t.fields[x]).join(' ');
  assert.equal(on(f(1, 'posed')), 'position pitch yaw roll scale');
  assert.equal(on(f(2, 'posed')), 'position pitch yaw roll scale');
  assert.equal(on(f(1, 'item')), 'position scale');
  assert.equal(on(f(2, 'item')), 'position pitch yaw roll scale');
  assert.equal(on(f(1, 'specimen')), 'position pitch yaw roll scale');
  assert.equal(on(f(2, 'specimen')), 'position pitch yaw roll scale');
  assert.equal(on(f(1, 'figure')), 'position');
  assert.equal(on(f(2, 'figure')), 'position yaw');
  assert.ok(f(1, 'block').none.includes('This item'), 'block at Kind: none, and the line names the way out');
  assert.equal(on(f(2, 'block')), 'position pitch yaw roll scale');
  assert.equal(f(2, 'block').note, M.POSED_BLOCK_NOTE);
  for (const lv of [1, 2]) assert.ok(f(lv, 'stage').none, 'stage has no handle');
  // m2-scale: a live creature has no handle at Kind (the line names the way out) and only Scale under This item
  for (const w of ['habitat', 'creature']) {
    assert.ok(f(1, w).none.includes('This item'), w + ' at Kind: none, and the line names This item');
    assert.equal(on(f(2, w)), 'scale', w + ' under This item: scale only');
    assert.equal(f(2, w).file, M.POSES_FILE);
    assert.equal(f(2, w).reasons.position, M.LIVE_SIZE_ONLY);
    assert.equal(f(2, w).reasons.yaw, M.LIVE_SIZE_ONLY);
  }
  for (const lv of [1, 2]) for (const w of ['posed', 'item', 'specimen', 'figure', 'block', 'habitat', 'creature']) {
    const t = f(lv, w);
    if (t.none) continue;
    for (const x of ['pitch', 'yaw', 'roll', 'scale']) if (!t.fields[x]) assert.ok(t.reasons[x], `${w} L${lv} ${x}: missing handle without a reason`);
  }
});

test('live creatures (m2-scale): keyed by the hatch or gate, sized by the slot, then the entry, then the fit', () => {
  assert.equal(M.habitatKindOf({ use: { kind: 'keepers_hatch' }, board: { cell: [0, 0, 0] } }), 'keepers_hatch');
  assert.equal(M.habitatKindOf({ use: { kind: 'release_gate' }, mode: 'walk' }), 'release_gate');
  assert.equal(M.habitatKindOf({ board: { cell: [0, 0, 0] }, mode: 'swim' }), 'resident_board');
  assert.equal(M.habitatKindOf({ mode: 'swim' }), 'keepers_hatch');
  assert.equal(M.habitatKindOf({ mode: 'leash' }), 'release_gate');
  assert.equal(M.habitatKindOf({}), 'keepers_hatch');
  // the crab and lobster at half size in the tide pool
  const E = { offset: [0.25, 0.5, 0], pitch: 10, yaw: 45, roll: 0, scale: 0.5 };
  assert.equal(M.livingScale(0, E, 1), 0.5, 'the entry replaces the fit');
  assert.equal(M.livingScale(0, { ...E, scale: 0 }, 0.8), 0.8, 'scale 0 = not set: the fit of today');
  assert.equal(M.livingScale(0, null, 0.8), 0.8, 'no entry: the fit of today');
  assert.equal(M.livingScale(0.3, E, 0.8), 0.3, 'a room slot scale wins over both');
  assert.equal(M.livingScale(0, null, 0), 1);
});

test('posed block (feedback 2): a block seat with an entry is shown at the seat point plus offset, turned and scaled', () => {
  const kind = { kind: 'planter_bed', show: 'block', seats: [{ point: [0, 0.75, 0] }] };
  const base = M.fixtureCtx({ kind, seat: 0, slot: {}, exhibit: {}, itemId: 'Plant_Flower_Common_Red' });
  const b0 = M.transformOf('block', base, {});
  assert.deepEqual(b0.cell, [0, 0, 0]);
  assert.equal(b0.rotDeg, null);
  const E = { offset: [0.1, 0, -0.2], pitch: 10, yaw: 45, roll: 0, scale: 0.5 };
  const b1 = M.transformOf('block', { ...base, entry: E }, {});
  assert.ok(b1.posedBlock);
  assert.deepEqual(b1.pos.map(v => Math.round(v * 1e4) / 1e4), [0.1, 0.75, -0.2]);
  assert.deepEqual([b1.rotDeg.pitch, b1.rotDeg.yaw, b1.rotDeg.roll], [10, 225, 0]);
  assert.equal(b1.scale, 0.5);
  assert.equal(M.transformOf('block', { ...base, entry: { ...E, scale: 0 } }, {}).scale, 1, 'scale 0: 1 = the placed block\'s size');
  // m2-game2: only the entry's scale counts (the geode cradle's kind pose scale 0.6 and a slot scale do not)
  const geode = { ...base, kind: { ...kind, pose: { scale: 0.6 } }, slot: { scale: 0.75 }, entry: { ...E, scale: 0 } };
  assert.equal(M.transformOf('block', geode, {}).scale, 1);
  assert.equal(M.transformOf('block', { ...base, entry: E }, { itemScale: 1 }).scaleSent, 1, 'sent: s x 2 / Item.Scale');
  const rec = M.seatRecords({ id: 'r', slots: [{ mount: 'bed', cell: [0, 0, 0], kind: 'planter_bed', itemId: 'Plant_Flower_Common_Red' }] },
    { planter_bed: kind }, {}, new Map([['planter_bed|Plant_Flower_Common_Red', E]]))[0];
  assert.equal(rec.way, 'item', 'a posed block prints as the item way it is shown as');
  assert.ok(rec.level2);
  assert.match(M.formatSeatLine(rec), /"rotDeg":\[10\.000,225\.000,0\.000\],"scale":0\.5000,"level2":true/);
  // a seat dump prints such a seat as `item`; it must still be computed as a posed block (entry scale only, not the
  // kind pose scale 0.6 the item way would take)
  const geodeKind = { kind: 'geode_cradle', show: 'block', seats: [{ point: [0, 1, 0] }], pose: { scale: 0.6 } };
  const room = { id: 'r', slots: [{ mount: 'c', cell: [0, 0, 0], kind: 'geode_cradle', itemId: 'Ingredient_Crystal_Red' }] };
  const fromDump = M.seatRecords(room, { geode_cradle: geodeKind }, {}, new Map([['geode_cradle|Ingredient_Crystal_Red', { offset: [0, 0, 0], pitch: 0, yaw: 0, roll: 0, scale: 0 }]]),
    {}, {}, { 'r/c#0': 'item' })[0];
  assert.equal(fromDump.way, 'item');
  assert.equal(fromDump.scale, 1);
});

test('anchor state (ShowStage.wanted): count, full, statesByItem, base', () => {
  const shelf = { block: 'S', states: { empty: 'S', 1: 'S1', 2: 'S2', 3: 'S3', 4: 'S4', 5: 'S5', 6: 'S6' } };
  const seats = n => Array.from({ length: n }, (_, i) => ({ itemId: 'I' + i, shown: true }));
  assert.equal(M.stageBlockOf(shelf, seats(4)).block, 'S4');
  assert.equal(M.stageBlockOf(shelf, seats(2)).block, 'S2');
  assert.equal(M.stageBlockOf(shelf, []).block, 'S');
  assert.equal(M.stageBlockOf({ block: 'F', states: { empty: 'F', full: 'F_Lit' } }, seats(1)).block, 'F_Lit');
  assert.equal(M.stageBlockOf({ block: 'F', states: { empty: 'F', full: 'F_Lit' } }, [{ itemId: 'a', shown: true }, { itemId: 'b', shown: false }]).block, 'F');
  const hide = { block: 'H', states: { empty: 'H' }, statesByItem: { Light: 'H_L' } };
  assert.equal(M.stageBlockOf(hide, [{ itemId: 'Light', shown: true }]).block, 'H_L');
  assert.equal(M.stageBlockOf(hide, [{ itemId: 'Soft', shown: true }]).block, 'H', 'an item with no state of its own: the empty frame');
  assert.equal(M.stageBlockOf({ block: 'X' }, seats(1)), null);
});

test('room cells into a mount\'s fixture frame invert the seat loop for every facing', () => {
  for (const facing of M.FACINGS) {
    const cell = [5, 2, 7], p = [0.3, 0.5, -0.4];
    const st = M.seat({ origin: [0, 0, 0], turn: 0, cell, facing, kind: { seats: [p] }, seat: 0 });
    const back = M.roomToFixture([st.x, st.y, st.z], cell, facing);
    for (let i = 0; i < 3; i++) assert.ok(Math.abs(back[i] - p[i]) < 1e-9, facing + ' ' + back);
  }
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
