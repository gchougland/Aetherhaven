// Aetherhaven Museum Exhibit Editor: the ONE copy of the museum's transform math (design section 5).
// Pure functions on plain objects. No DOM, no three.js, no fetch: the page imports it, and Node imports it in
// web/tests/*.test.mjs and web/seatlines.mjs. Angles are degrees in and out, except rotRad.
// Source of every rule: _notes/v5/tuner/transforms.md section 2 (MuseumPlanGenerator, MuseumDisplayService, ShowSpecimen).

// ---- frames -----------------------------------------------------------------------------------------------------
// Hytale world: +X east, +Y up, +Z south. A facing names where the fixture's front looks.
export const FACINGS = ['south', 'east', 'north', 'west'];                     // index = quarter turns from south
export const FRONT = { south: [0, 1], east: [1, 0], north: [0, -1], west: [-1, 0] };   // {dx, dz}
export const RIGHT = { south: [1, 0], east: [0, -1], north: [-1, 0], west: [0, 1] };   // the viewer's right
export const BASE_YAW = { north: 0, west: 90, south: 180, east: 270 };         // entity yaw 0 looks north (-Z)

// Blockymodels face +Z while an entity at yaw 0 faces -Z, so the DRAWING turns every entity model half round first.
// Inferred (render.md 3.2), not read from the client. If the first in-game look says otherwise, this is the one line.
export const ENTITY_HALF_TURN_DEG = 180;

const DEG = Math.PI / 180;
const rad = d => d * DEG;
const deg = r => r / DEG;
const num = (v, d = 0) => (typeof v === 'number' && Number.isFinite(v) ? v : d);
export const norm360 = d => ((d % 360) + 360) % 360;

export function turnCell(r, x, z) {
  return [[x, z], [z, -x], [-x, -z], [-z, x]][((r % 4) + 4) % 4];
}
export function turnFacing(r, facing) {
  const i = FACINGS.indexOf(facing);
  return FACINGS[(((i < 0 ? 0 : i) + r) % 4 + 4) % 4];
}

/** The word after Weapon_ or Tool_ (MuseumDisplayService.familyOf), else null. */
export function familyOf(itemId) {
  if (typeof itemId !== 'string') return null;
  const p = itemId.split('_');
  return p.length >= 2 && (p[0] === 'Weapon' || p[0] === 'Tool') ? p[1] : null;
}

function isTriple(a) {
  return Array.isArray(a) && a.length >= 3 && a.slice(0, 3).every(v => typeof v === 'number' && Number.isFinite(v));
}
/** A kind's seat points: {point:[r,u,f]} or a bare [r,u,f]; a malformed one -> [0,1,0]; none -> [[0,1,0]]. */
export function seatPoints(kind) {
  const seats = kind && Array.isArray(kind.seats) ? kind.seats : [];
  if (!seats.length) return [[0, 1, 0]];
  return seats.map(q => {
    const p = Array.isArray(q) ? q : q && q.point;
    return isTriple(p) ? [p[0], p[1], p[2]] : [0, 1, 0];
  });
}

function poseObject(p) {
  return { pitch: num(p && p.pitch), yaw: num(p && p.yaw), roll: num(p && p.roll), scale: num(p && p.scale) };
}
/** poseByFamily[family] REPLACES pose whole; a missing key inside a pose reads as 0. */
export function poseFor(kind, family) {
  const byFam = kind && kind.poseByFamily && family ? kind.poseByFamily[family] : null;
  if (byFam && typeof byFam === 'object') return poseObject(byFam);
  if (kind && kind.pose && typeof kind.pose === 'object') return poseObject(kind.pose);
  return { pitch: 0, yaw: 0, roll: 0, scale: 0 };
}
/** Which store poseFor reads: 'poseByFamily.<F>', 'pose', or null when the kind has neither. */
export function poseSourceOf(kind, family) {
  if (kind && kind.poseByFamily && family && kind.poseByFamily[family] && typeof kind.poseByFamily[family] === 'object') return 'poseByFamily.' + family;
  if (kind && kind.pose && typeof kind.pose === 'object') return 'pose';
  return null;
}

/** First value > 0, else 1. "scale 0 (or missing, or negative) means not set, take the next source". */
export function pick(...values) {
  for (const v of values) if (typeof v === 'number' && v > 0) return v;
  return 1;
}
/** Java's % on floats: the sign of a is kept. */
export function javaFloatMod(a, b) {
  const f = Math.fround;
  const r = f(a) % f(b);
  return f(r);
}

// ---- the seat loop (design 4.4) ----------------------------------------------------------------------------------
/**
 * ctx = {origin:[x,y,z], turn:r, cell:[x,y,z], facing, kind, seat:s, slot:{scale,turn,lift},
 *        exhibit:{scale,seatOffset,yawOffset}, entry:E|null}
 * cell and facing are room-local; origin and turn place the room in the world.
 */
export function seat(ctx) {
  const r = num(ctx.turn);
  const facing = turnFacing(r, ctx.facing || 'south');
  const cell = ctx.cell || [0, 0, 0];
  const [tx, tz] = turnCell(r, Math.floor(cell[0]), Math.floor(cell[2]));
  const o = ctx.origin || [0, 0, 0];
  const mx = o[0] + tx, my = o[1] + Math.floor(cell[1]), mz = o[2] + tz;
  const pts = seatPoints(ctx.kind);
  const s = Math.max(0, num(ctx.seat));
  let p = pts[Math.min(s, pts.length - 1)].slice();
  const ex = ctx.exhibit || {};
  if (isTriple(ex.seatOffset)) p = [p[0] + ex.seatOffset[0], p[1] + ex.seatOffset[1], p[2] + ex.seatOffset[2]];
  const E = ctx.entry || null;
  if (E && isTriple(E.offset)) p = [p[0] + E.offset[0], p[1] + E.offset[1], p[2] + E.offset[2]];
  const slot = ctx.slot || {};
  const R = RIGHT[facing], F = FRONT[facing];
  const x = mx + 0.5 + p[0] * R[0] + p[2] * F[0];
  const z = mz + 0.5 + p[0] * R[1] + p[2] * F[1];
  const y = my + p[1] + num(slot.lift);
  const seatYaw = javaFloatMod(BASE_YAW[facing] + num(slot.turn) + num(ex.yawOffset), 360);
  return { x, y, z, seatYaw, facing, point: p, anchor: [mx, my, mz] };
}

function rotPack(pitch, yaw, roll) {
  const y = norm360(yaw);
  return {
    rotDeg: { pitch, yaw: y, roll },
    rotRad: { pitch: rad(pitch), yaw: rad(y), roll: rad(roll) },
  };
}

/**
 * The server's transform for one seat. way in item|posed|specimen|figure|block|stage.
 * facts = {itemScale, plainBlock} from the resolver (missing -> 1, false).
 * For figure, ctx must be seat 0's context (seat 0, its slot, its exhibit, the entry for seat 0's item).
 */
export function transformOf(way, ctx, facts = {}) {
  const k = ctx.kind || {};
  const E = ctx.entry || null;
  const slot = ctx.slot || {};
  const ex = ctx.exhibit || {};
  const fam = familyOf(ctx.itemId);
  if (way === 'block' && E) {
    // A block seat with a Level 2 entry is shown by the game as an item-way display of that block (m2-game2 point 2):
    // at the seat point plus the entry's offset, turned and tilted by the entry. Its scale is the entry's alone
    // (s = E.scale > 0 ? E.scale : 1; slot, exhibit and kind scales are not used); s 1 = the placed block's size. The
    // game sends s x 2 / Item.Scale (an item entity draws at 1/64, a placed block at 1/32); the page draws the block
    // model at 32 units a block times s.
    const st = seat(ctx);
    const scale = num(E.scale) > 0 ? num(E.scale) : 1;
    const is = num(facts.itemScale, 1);
    return { pos: [st.x, st.y, st.z], ...rotPack(num(E.pitch), st.seatYaw + num(E.yaw), num(E.roll)), scale,
             scaleSent: scale * 2 / (is > 0 ? is : 1), seatYaw: st.seatYaw, posedBlock: true };
  }
  if (way === 'block' || way === 'stage') {
    const st = seat(ctx);
    const cell = way === 'stage' ? st.anchor.slice() : [Math.floor(st.x), Math.floor(st.y), Math.floor(st.z)];
    return { cell, pos: cell.slice(), rotDeg: null, rotRad: null, scale: null, scaleSent: null, seatYaw: st.seatYaw };
  }
  if (way === 'figure') {
    const st = seat({ ...ctx, seat: 0 });
    const yaw = st.seatYaw + (E ? num(E.yaw) : 0);
    return { pos: [st.x, st.y, st.z], ...rotPack(0, yaw, 0), scale: 1, scaleSent: 1, seatYaw: st.seatYaw };
  }
  const st = seat(ctx);
  const pos = [st.x, st.y, st.z];
  const famPose = poseFor(k, fam);
  if (way === 'item') {
    // item way: turning AND tilting come only from the Level 2 entry (the kind's pose angles are not used by this way)
    const scale = pick(num(slot.scale), E ? num(E.scale) : 0, num(ex.scale), famPose.scale);
    const yaw = st.seatYaw + (E ? num(E.yaw) : 0);
    return { pos, ...rotPack(E ? num(E.pitch) : 0, yaw, E ? num(E.roll) : 0), scale, scaleSent: scale * (facts.plainBlock ? 0.6 : 1), seatYaw: st.seatYaw };
  }
  if (way === 'posed') {
    const P = E ? poseObject(E) : famPose;
    const scale = pick(num(slot.scale), E ? num(E.scale) : 0, num(ex.scale), famPose.scale);
    const is = num(facts.itemScale, 1);
    return { pos, ...rotPack(P.pitch, st.seatYaw + P.yaw, P.roll), scale, scaleSent: scale * (is > 0 ? is : 1), seatYaw: st.seatYaw };
  }
  if (way === 'specimen') {
    const P = E ? poseObject(E) : (k.pose && typeof k.pose === 'object' ? poseObject(k.pose) : null);
    const kindScale = k.pose && typeof k.pose === 'object' ? num(k.pose.scale) : 0;
    const scale = pick(num(slot.scale), E ? num(E.scale) : 0, num(ex.scale), kindScale);
    return { pos, ...rotPack(P ? P.pitch : 0, st.seatYaw + (P ? P.yaw : 0), P ? P.roll : 0), scale, scaleSent: scale, seatYaw: st.seatYaw };
  }
  throw new Error('transformOf: unknown way ' + way);
}

/** The editor's frame (4.1): the mount as if facing south in an unturned room, origin at the anchor cell's bottom centre. */
export function fixtureCtx(exhibitCtx) {
  return { ...exhibitCtx, origin: [-0.5, 0, -0.5], turn: 0, cell: [0, 0, 0], facing: 'south' };
}

// ---- quaternions and Euler angles, order Ry(yaw) * Rx(pitch) * Rz(roll) ------------------------------------------
function qmul(a, b) {
  const [ax, ay, az, aw] = a, [bx, by, bz, bw] = b;
  return [aw * bx + ax * bw + ay * bz - az * by,
          aw * by - ax * bz + ay * bw + az * bx,
          aw * bz + ax * by - ay * bx + az * bw,
          aw * bw - ax * bx - ay * by - az * bz];
}
/** {pitch,yaw,roll} degrees -> [x,y,z,w] for R = Ry(yaw) Rx(pitch) Rz(roll) (three.js Euler order 'YXZ'). */
export function quatFromEulerYXZ(e) {
  const hy = rad(num(e.yaw)) / 2, hx = rad(num(e.pitch)) / 2, hz = rad(num(e.roll)) / 2;
  const qy = [0, Math.sin(hy), 0, Math.cos(hy)];
  const qx = [Math.sin(hx), 0, 0, Math.cos(hx)];
  const qz = [0, 0, Math.sin(hz), Math.cos(hz)];
  return qmul(qmul(qy, qx), qz);
}
function matFromQuat(q) {
  const [x, y, z, w] = q;
  const n = Math.hypot(x, y, z, w) || 1;
  const X = x / n, Y = y / n, Z = z / n, W = w / n;
  return [
    [1 - 2 * (Y * Y + Z * Z), 2 * (X * Y - Z * W), 2 * (X * Z + Y * W)],
    [2 * (X * Y + Z * W), 1 - 2 * (X * X + Z * Z), 2 * (Y * Z - X * W)],
    [2 * (X * Z - Y * W), 2 * (Y * Z + X * W), 1 - 2 * (X * X + Y * Y)],
  ];
}
/** Both YXZ solutions, degrees: (p, y, r) and (180 - p, y + 180, r + 180). */
export function eulerYXZFromQuat(q) {
  const m = matFromQuat(q);
  const m23 = Math.max(-1, Math.min(1, m[1][2]));
  const p = Math.asin(-m23);
  let y, r;
  if (Math.abs(m23) < 0.9999999) {
    y = Math.atan2(m[0][2], m[2][2]);
    r = Math.atan2(m[1][0], m[1][1]);
  } else {
    y = Math.atan2(-m[2][0], m[0][0]);
    r = 0;
  }
  const a = { pitch: deg(p), yaw: deg(y), roll: deg(r) };
  const b = { pitch: 180 - a.pitch, yaw: a.yaw + 180, roll: a.roll + 180 };
  return [a, b];
}
function unwrapNear(v, ref) {
  return v + 360 * Math.round((ref - v) / 360);
}
function angDist(a, b) {
  const d = Math.abs(norm360(a - b));
  return Math.min(d, 360 - d);
}
/** The solution nearest `previous` by the sum of shortest angular distances, each angle unwrapped to previous +-180. */
export function nearestEuler(q, previous) {
  const prev = { pitch: num(previous && previous.pitch), yaw: num(previous && previous.yaw), roll: num(previous && previous.roll) };
  const sols = eulerYXZFromQuat(q).map(s => ({
    pitch: unwrapNear(s.pitch, prev.pitch), yaw: unwrapNear(s.yaw, prev.yaw), roll: unwrapNear(s.roll, prev.roll),
  }));
  const cost = s => angDist(s.pitch, prev.pitch) + angDist(s.yaw, prev.yaw) + angDist(s.roll, prev.roll);
  return cost(sols[1]) < cost(sols[0]) ? sols[1] : sols[0];
}
function rotateVec(q, v) {
  const m = matFromQuat(q);
  return [0, 1, 2].map(i => m[i][0] * v[0] + m[i][1] * v[1] + m[i][2] * v[2]);
}
/** Fixture-frame directions of model +X and +Z after Ry(yaw) Rx(pitch) Rz(roll) Ry(ENTITY_HALF_TURN_DEG). */
export function drawnAxes(rotDeg) {
  const q = qmul(quatFromEulerYXZ(rotDeg), quatFromEulerYXZ({ pitch: 0, yaw: ENTITY_HALF_TURN_DEG, roll: 0 }));
  const clean = v => v.map(c => (Math.abs(c) < 1e-12 ? 0 : c));
  return { x: clean(rotateVec(q, [1, 0, 0])), z: clean(rotateVec(q, [0, 0, 1])) };
}

// ---- which store a handle writes (design section 3) ---------------------------------------------------------------
export const NO_HANDLE = {
  block: 'a placed block fills its whole cell; nothing to pose',
  stage: 'the fixture itself changes; nothing to pose',
  // m2-scale: live creatures are sized per item (This item, scale only); see LIVE_AT_KIND and LIVE_SIZE_ONLY
  habitat: 'live creatures that swim or walk; the game places them; only their size is set, per item',
  creature: 'a live caged creature; the game places it; only its size is set, per item',
};
export const POSES_FILE = 'Server/Aetherhaven/Museum/Poses/core.json';
export const kindFile = kind => 'Server/Aetherhaven/Museum/Fixtures/' + kind + '.json';

/**
 * level 'kind' (1) or 'item' (2). Returns {file, path, pointPath, fields, reasons} or {none: reason}.
 * fields = {position, pitch, yaw, roll, scale}: true where the way sends the number AND this level stores it.
 * reasons gives, per missing field the way could otherwise have, the one-line reason shown in its place.
 */
export const POSED_BLOCK_NOTE = 'a posed block is shown as a model, not a real block';
/** Kind target of a block seat: no handle, and why (the reason names the way out). */
export const BLOCK_AT_KIND = 'a placed block fills its whole cell, so the kind has nothing to pose; choose This item to pose this one as a model';
/** m2-scale: the one line a live creature shows beside Move and Turn under This item (the game places and turns it). */
export const LIVE_SIZE_ONLY = 'live creatures that swim or walk; the game places and turns them';
/** m2-scale: why a live creature has no handle at Kind (its size is set per item). */
export const LIVE_AT_KIND = 'live creatures that swim or walk; the game places them. Their size is set per item: choose This item';
export function targetOf(level, way, kind, family, seatIndex = 0) {
  const L = level === 2 || level === 'item' ? 2 : 1;
  if (way === 'block' && L === 1) return { none: BLOCK_AT_KIND };
  const kindId = kind && (kind.kind || kind.id);
  if (way === 'habitat' || way === 'creature') {
    // m2-scale: a live creature reads only the scale of its Level 2 entry (ShowHabitat.scaleFor, ShowCreature.scaleFor)
    if (L === 1) return { none: LIVE_AT_KIND };
    const reasons = { position: LIVE_SIZE_ONLY, pitch: LIVE_SIZE_ONLY, yaw: LIVE_SIZE_ONLY, roll: LIVE_SIZE_ONLY };
    return { level: 2, file: POSES_FILE, path: 'poses[' + kindId + ']', pointPath: null,
             fields: { position: false, pitch: false, yaw: false, roll: false, scale: true }, reasons, sizeOnly: true };
  }
  if (way !== 'block' && NO_HANDLE[way]) return { none: NO_HANDLE[way] };
  if (L === 2) {
    // Level 2: every way but the figure is moved, turned, tilted and scaled per item (m2-game2 points 1 and 2).
    const fig = way === 'figure';
    const fields = { position: true, yaw: true, pitch: !fig, roll: !fig, scale: !fig };
    const reasons = {};
    if (fig) {
      reasons.pitch = reasons.roll = 'figure: the game turns a figure only about the vertical; it is never tilted';
      reasons.scale = 'figure: the game shows it at scale 1';
    }
    const t = { level: 2, file: POSES_FILE, path: 'poses[' + kindId + ']', pointPath: 'offset', fields, reasons };
    if (way === 'block') t.note = POSED_BLOCK_NOTE;
    return t;
  }
  const s = way === 'figure' ? 0 : seatIndex;
  const bare = kind && Array.isArray(kind.seats) && Array.isArray(kind.seats[Math.min(s, kind.seats.length - 1)]);
  const pointPath = 'seats[' + s + ']' + (bare ? '' : '.point');
  const famStore = poseSourceOf(kind, way === 'specimen' ? null : family);
  const posePath = way === 'specimen' ? 'pose' : (famStore && famStore.startsWith('poseByFamily') ? famStore : 'pose');
  const reasons = {};
  let fields;
  if (way === 'posed') fields = { position: true, pitch: true, yaw: true, roll: true, scale: true };
  else if (way === 'item') {
    fields = { position: true, pitch: false, yaw: false, roll: false, scale: true };
    reasons.yaw = reasons.pitch = reasons.roll = 'item way: the game ignores the kind pose angles; turning and tilting are stored per item (This item)';
  } else if (way === 'specimen') fields = { position: true, pitch: true, yaw: true, roll: true, scale: true };
  else if (way === 'figure') {
    fields = { position: true, pitch: false, yaw: false, roll: false, scale: false };
    reasons.yaw = 'figure: turning is stored only per item (This item)';
    reasons.pitch = reasons.roll = 'figure: the game turns a figure only about the vertical; it is never tilted';
    reasons.scale = 'figure: the game shows it at scale 1';
  } else return { none: 'unknown way ' + way };
  return { level: 1, file: kindFile(kindId), path: posePath, pointPath, fields, reasons };
}

// ---- the block a mount's anchor holds (ShowStage.wanted, java:60-94) --------------------------------------------
/**
 * kind: kind data; seats: [{itemId, shown}] for the mount's bound seats (itemId set), in seat order.
 * statesByItem (the given item's state) first; then the highest numbered state at or under the count shown; then
 * `full` when every bound seat is shown; else the base (`states.empty`, else `block`). null when the kind has no states.
 */
export function stageBlockOf(kind, seats) {
  if (!kind) return null;
  const states = kind.states && typeof kind.states === 'object' ? kind.states : {};
  const byItem = kind.statesByItem && typeof kind.statesByItem === 'object' ? kind.statesByItem : {};
  if (!Object.keys(states).length && !Object.keys(byItem).length) return null;
  const base = states.empty || kind.block || null;
  let bound = 0, shown = 0, item = null;
  for (const s of seats || []) {
    if (!s || !s.itemId) continue;
    bound++;
    if (s.shown === false) continue;
    shown++;
    if (item == null && byItem[s.itemId]) item = byItem[s.itemId];
  }
  if (item) return { block: item, why: 'statesByItem' };
  for (let c = shown; c >= 1; c--) if (states[String(c)]) return { block: states[String(c)], why: 'count ' + c + ' of ' + bound };
  if (bound > 0 && shown === bound && states.full) return { block: states.full, why: 'full' };
  return { block: base, why: 'empty' };
}

// ---- live creatures (m2-scale) ----------------------------------------------------------------------------------
/**
 * The fixture kind a habitat's Level 2 entries are keyed by (ShowHabitat.kindOf): its Keeper's Hatch or Release Gate,
 * else `resident_board` when it has only a board, else the kind a habitat of its mode is given at.
 */
export function habitatKindOf(h) {
  if (h && h.use && typeof h.use.kind === 'string' && h.use.kind) return h.use.kind;
  if (h && h.board) return 'resident_board';
  return !h || !h.mode || h.mode === 'swim' ? 'keepers_hatch' : 'release_gate';
}
/**
 * The size a live creature is spawned at (ShowHabitat.scaleFor, ShowCreature.scaleFor): the room slot's scale, else
 * the Level 2 entry's, else the fit of its box or tank (`fit`, the game's own; the page measures it from the mesh).
 * Offset and angles of the entry are never used for a live creature.
 */
export function livingScale(slotScale, entry, fit) {
  if (num(slotScale) > 0) return num(slotScale);
  if (entry && num(entry.scale) > 0) return num(entry.scale);
  return num(fit) > 0 ? num(fit) : 1;
}

// ---- room cells -> a mount's fixture frame (for habitat boxes and home points) -----------------------------------
/** A room-local point [x,y,z] (blocks) in the fixture frame of a mount at `cell` facing `facing` (4.1). */
export function roomToFixture(p, cell, facing) {
  const R = RIGHT[facing] || RIGHT.south, F = FRONT[facing] || FRONT.south;
  const dx = p[0] - (cell[0] + 0.5), dz = p[2] - (cell[2] + 0.5);
  return [dx * R[0] + dz * R[1], p[1] - cell[1], dx * F[0] + dz * F[1]];
}

// ---- room context: the room prefab's blocks in a mount's fixture frame --------------------------------------------
// A room prefab's block coordinates ARE the room's cells (anchor 0,0,0; every mount's kind block sits at its slot cell
// with rotation = its facing's quarter turns, checked for all 192 mounts). The rotation index the server stores is
// roll x 16 + pitch x 4 + yaw, applied as R = Ry(yaw) Rx(pitch) Rz(roll), quarter turns (prefab-builder.mjs matrix()).

/** 3x3 row-major matrix of a block rotation index (0..63). Yaw 1 turns a block's front (+Z) to east (+X). */
export function blockRotation(index) {
  const c = [1, 0, -1, 0], s = [0, 1, 0, -1];
  const i = ((Math.floor(num(index)) % 64) + 64) % 64;
  const y = i % 4, p = Math.floor(i / 4) % 4, r = Math.floor(i / 16) % 4;
  const cy = c[y], sy = s[y], cp = c[p], sp = s[p], cr = c[r], sr = s[r];
  return [cy * cr + sy * sp * sr, -cy * sr + sy * sp * cr, sy * cp, cp * sr, cp * cr, -sp, -sy * cr + cy * sp * sr, sy * sr + cy * sp * cr, cy * cp];
}
const mul3 = (a, b) => { const o = new Array(9).fill(0); for (let r = 0; r < 3; r++) for (let k = 0; k < 3; k++) for (let j = 0; j < 3; j++) o[r * 3 + j] += a[r * 3 + k] * b[k * 3 + j]; return o; };
const ROT_INDEX = new Map();
for (let i = 0; i < 64; i++) { const k = blockRotation(i).join(','); if (!ROT_INDEX.has(k)) ROT_INDEX.set(k, i); }
/** A rotation index turned `turns` quarter turns about the vertical after its own rotation (a room placed turned). */
export function turnRotation(index, turns) {
  const t = ((Math.floor(num(turns)) % 4) + 4) % 4;
  return t ? ROT_INDEX.get(mul3(blockRotation(t), blockRotation(index)).join(',')) : index;
}

/**
 * The affine map room-local -> fixture frame of a mount at `cell` facing `facing`, as a 3x4 row-major matrix
 * [a b c tx; d e f ty; g h i tz]. It is roomToFixture written as a matrix (same R and F rows), so a point and a block
 * go through exactly the same rule.
 */
export function roomToFixtureMatrix(cell, facing) {
  const R = RIGHT[facing] || RIGHT.south, F = FRONT[facing] || FRONT.south;
  const cx = cell[0] + 0.5, cz = cell[2] + 0.5;
  return [R[0], 0, R[1], -(cx * R[0] + cz * R[1]),
          0, 1, 0, -cell[1],
          F[0], 0, F[1], -(cx * F[0] + cz * F[1])];
}
/** Apply a 3x4 matrix to a point. */
export function applyAffine(m, p) {
  return [m[0] * p[0] + m[1] * p[1] + m[2] * p[2] + m[3], m[4] * p[0] + m[5] * p[1] + m[6] * p[2] + m[7], m[8] * p[0] + m[9] * p[1] + m[10] * p[2] + m[11]];
}
/**
 * One prefab block -> where its model goes in the fixture frame. A block model is authored with its origin at the
 * bottom centre of its cell and turns about the cell's centre (y + 0.5). Returns {matrix (3x4: block-model units in
 * blocks -> fixture frame), base: the bottom centre in the fixture frame (unturned block), centre, rot (3x3 in the
 * fixture frame)}. The page multiplies by the model scale (1/32 x CustomModelScale) itself.
 */
export function blockToFixture(block, cell, facing) {
  const A = roomToFixtureMatrix(cell, facing);
  const L = [A[0], A[1], A[2], A[4], A[5], A[6], A[8], A[9], A[10]];
  const rot = mul3(L, blockRotation(block.rotation || 0));
  const centre = applyAffine(A, [block.x + 0.5, block.y + 0.5, block.z + 0.5]);
  // model point q (blocks, origin bottom centre) -> centre + rot (q - [0, 0.5, 0])
  const t = [centre[0] - rot[1] * 0.5, centre[1] - rot[4] * 0.5, centre[2] - rot[7] * 0.5];
  const matrix = [rot[0], rot[1], rot[2], t[0], rot[3], rot[4], rot[5], t[1], rot[6], rot[7], rot[8], t[2]].map(v => (Math.abs(v) < 1e-12 ? 0 : v));
  return { matrix, rot: rot.map(v => v + 0), centre, base: applyAffine(A, [block.x + 0.5, block.y, block.z + 0.5]) };
}

/** How far (blocks) the kind's farthest seat lies outside its own cells; 0 when every seat is inside. */
export function seatOutside(kind) {
  const cells = kind && Array.isArray(kind.cells) && kind.cells.length ? kind.cells : [[0, 0, 0]];
  let worst = 0;
  for (const p of seatPoints(kind)) {
    let best = Infinity;
    for (const c of cells) {
      const dx = Math.max(0, Math.abs(p[0] - c[0]) - 0.5), dz = Math.max(0, Math.abs(p[2] - c[2]) - 0.5);
      const dy = Math.max(0, c[1] - p[1], p[1] - (c[1] + 1));
      best = Math.min(best, Math.hypot(dx, dy, dz));
    }
    worst = Math.max(worst, best);
  }
  return worst;
}

/**
 * The room blocks to draw around a mount, in its fixture frame.
 * prefab = {blocks:[{x,y,z,name,rotation,filler}], fluids:[{x,y,z,name,level}]}; o = {cell, facing, kindCells,
 * points: fixture-frame points of interest (seats, homes, box corners), radius (blocks, default 6), hang, seats}.
 * Kept: non-filler blocks whose cell centre lies within `radius` of the box around the points and the kind's cells,
 * and not one of the kind's own cells (the editor draws the fixture itself). (The page cuts away what stands between
 * the camera and the exhibit with a clip plane that follows the camera; see roomctx.js.)
 * o.hang (a kind whose seat hangs away from it, the Hoist Winch): blocks of the rig the exhibit hangs from are marked
 * `support`, so the cutaway never takes them: cells whose centre lies over the seats and the kind's cells (2 blocks
 * round them, seen from above, but not behind the kind's cells) and from 0.75 to 2 blocks above the highest seat, plus
 * chain blocks over that plan from 1.5 blocks below the highest seat up (the slings that cradle the exhibit).
 * Returns {blocks:[{block, cellF, support, ...blockToFixture}], fluids:[...], box, supportBox, skipped:{filler, own}}.
 */
export function contextBlocks(prefab, o) {
  const r = num(o.radius, 6);
  const kc = Array.isArray(o.kindCells) && o.kindCells.length ? o.kindCells : [[0, 0, 0]];
  const pts = kc.map(c => [c[0], c[1] + 0.5, c[2]]).concat((o.points || []).filter(isTriple));
  const lo = [0, 1, 2].map(i => Math.min(...pts.map(p => p[i])) - r);
  const hi = [0, 1, 2].map(i => Math.max(...pts.map(p => p[i])) + r);
  const own = new Set(kc.map(c => c[0] + ',' + c[1] + ',' + c[2]));
  const A = roomToFixtureMatrix(o.cell, o.facing);
  const skipped = { filler: 0, own: 0 };
  const inside = c => c[0] >= lo[0] && c[0] <= hi[0] && c[1] >= lo[1] && c[1] <= hi[1] && c[2] >= lo[2] && c[2] <= hi[2];
  let supportBox = null;
  if (o.hang) {
    const seats = (o.seats || o.points || []).filter(isTriple), sp = kc.map(c => [c[0], c[1], c[2]]).concat(seats);
    const top = Math.max(...seats.map(p => p[1]), ...kc.map(c => c[1] + 1));
    // (it stops half a block behind the kind's cells: the tank glass behind a winch is room, not rig)
    const back = Math.min(Math.min(...kc.map(c => c[2])) - 0.5, ...seats.map(p => p[2] - 2));
    supportBox = { min: [Math.min(...sp.map(p => p[0])) - 2, top + 0.75, back],
                   max: [Math.max(...sp.map(p => p[0])) + 2, top + 2, Math.max(...sp.map(p => p[2])) + 2] };
  }
  const inBox = c => !!supportBox && [0, 1, 2].every(i => c[i] >= supportBox.min[i] - 1e-9 && c[i] <= supportBox.max[i] + 1e-9);
  // chain slings hang below the rig layer, round the exhibit: a chain block over the same plan, down to 1.5 blocks
  // under the highest seat, is rig too
  const slingBox = supportBox && { min: [supportBox.min[0], supportBox.min[1] - 2.25, supportBox.min[2]], max: supportBox.max };
  const inSupport = (c, name) => (inBox(c) && name !== 'Deco_Lantern_Ceiling') || (!!slingBox && /Chain|Sling/i.test(name || '')
    && [0, 1, 2].every(i => c[i] >= slingBox.min[i] - 1e-9 && c[i] <= slingBox.max[i] + 1e-9));
  const blocks = [];
  for (const b of prefab && Array.isArray(prefab.blocks) ? prefab.blocks : []) {
    if (!b || typeof b.name !== 'string') continue;
    const c = applyAffine(A, [b.x + 0.5, b.y + 0.5, b.z + 0.5]);
    if (!inside(c)) continue;
    if (b.filler) { skipped.filler++; continue; }
    const fc = [Math.round(c[0]), Math.round(c[1] - 0.5), Math.round(c[2])];
    if (own.has(fc.join(','))) { skipped.own++; continue; }
    blocks.push({ block: b, cellF: fc, support: inSupport(c, b.name), ...blockToFixture(b, o.cell, o.facing) });
  }
  const fluids = [];
  for (const f of prefab && Array.isArray(prefab.fluids) ? prefab.fluids : []) {
    if (!f) continue;
    const c = applyAffine(A, [f.x + 0.5, f.y + 0.5, f.z + 0.5]);
    if (!inside(c)) continue;
    fluids.push({ fluid: f, centre: c });
  }
  return { blocks, fluids, box: { min: lo, max: hi }, supportBox, skipped };
}

// ---- rooms -> mounts -> seat records -----------------------------------------------------------------------------
const floor3 = c => (isTriple(c) ? [Math.floor(c[0]), Math.floor(c[1]), Math.floor(c[2])] : [0, 0, 0]);
/** The first line with a given mount creates it; every line with a non-blank itemId adds a seat line. */
export function mountsOfRoom(room) {
  const mounts = new Map();
  const slots = room && Array.isArray(room.slots) ? room.slots : [];
  slots.forEach((line, i) => {
    if (!line || typeof line !== 'object') return;
    const name = typeof line.mount === 'string' && line.mount ? line.mount : 'slot' + i;
    let m = mounts.get(name);
    if (!m) {
      m = { mount: name, cell: floor3(line.cell), kind: line.kind || 'plinth', facing: line.facing || 'south',
            pose: line.pose || null, poseComplete: line.poseComplete || null, lines: [] };
      mounts.set(name, m);
    }
    if (typeof line.itemId === 'string' && line.itemId.trim()) {
      const seatNo = Number.isInteger(line.seat) ? line.seat : m.lines.length;
      m.lines.push({ itemId: line.itemId, seat: seatNo, slot: { scale: num(line.scale), turn: num(line.turn), lift: num(line.lift) }, lineIndex: i });
    }
  });
  return [...mounts.values()];
}

/**
 * One record per explicit item line of a room.
 * kinds: {kindId: kindData}; exhibitsByItem: {itemId: {scale, seatOffset, yawOffset}}; entries: Map or object keyed
 * 'kind|itemId' -> Level 2 entry (pass null/empty to ignore Level 2); facts: {itemId: {itemScale, plainBlock}};
 * modules: {roomId: {origin, turn}}. Records carry {id, way, kind, item, origin, turn, pos, rotDeg, scale, level2, t}.
 */
export function seatRecords(room, kinds, exhibitsByItem = {}, entries = null, facts = {}, modules = {}, waysById = null) {
  const getEntry = (kind, item) => {
    if (!entries) return null;
    const key = kind + '|' + item;
    return (entries instanceof Map ? entries.get(key) : entries[key]) || null;
  };
  const mod = (modules && modules[room.id]) || {};
  const origin = isTriple(mod.origin) ? mod.origin.slice(0, 3) : [0, 0, 0];
  const turn = num(mod.turn);
  const out = [];
  for (const m of mountsOfRoom(room)) {
    const k = kinds[m.kind] || { kind: m.kind };
    const way = k.show || 'plinth';
    const seat0 = m.lines.find(l => l.seat === 0) || m.lines[0];
    for (const line of m.lines) {
      const id = room.id + '/' + m.mount + '#' + line.seat;
      // A seat dump's way wins (design 5.4): the server's Java-only fallback shows a posed exhibit with no item model
      // as a block (the prize-table trophies), which the files alone cannot tell.
      // ...except a block seat the dump prints as `item` because it has a Level 2 entry (a posed block): it stays a
      // block seat here, so transformOf gives the posed block's own numbers (scale from the entry alone)
      const dumpWay = waysById && typeof waysById[id] === 'string' ? waysById[id] : null;
      const lineWay = dumpWay === 'item' && way === 'block' && getEntry(m.kind, line.itemId) ? 'block' : (dumpWay || way);
      const forFigure = lineWay === 'figure' ? seat0 : line;
      const E = getEntry(m.kind, forFigure.itemId);
      const ctx = { origin, turn, cell: m.cell, facing: m.facing, kind: k, seat: lineWay === 'figure' ? 0 : line.seat,
                    slot: forFigure.slot, exhibit: exhibitsByItem[forFigure.itemId] || {}, entry: E, itemId: forFigure.itemId };
      const f = facts[line.itemId] || {};
      let t;
      try { t = transformOf(lineWay, ctx, f); } catch { t = null; }
      // a posed block (block seat with a Level 2 entry) is shown as an item-way display, so it prints as the item way
      out.push({ id, way: t && t.posedBlock ? 'item' : lineWay, kind: m.kind, item: line.itemId, origin, turn,
                 pos: t ? t.pos : null, rotDeg: t ? t.rotDeg : null, scale: t ? t.scale : null, level2: !!E, t,
                 room: room.id, mount: m.mount, seat: line.seat });
    }
  }
  return out;
}

// ---- the seat line (design 5.3) ----------------------------------------------------------------------------------
function fixed(v, d) {
  let s = Number(v).toFixed(d);
  if (/^-0(\.0+)?$/.test(s)) s = s.slice(1);
  return s;
}
export function formatSeatLine(rec) {
  const blockish = (rec.way === 'block' || rec.way === 'stage') && !(rec.t && rec.t.posedBlock);
  const pos = rec.pos ? '[' + rec.pos.map(v => fixed(v, 4)).join(',') + ']' : 'null';
  let rot = 'null';
  if (!blockish && rec.rotDeg) {
    let y = fixed(norm360(rec.rotDeg.yaw), 3);
    if (y === '360.000') y = '0.000';
    rot = '[' + fixed(rec.rotDeg.pitch, 3) + ',' + y + ',' + fixed(rec.rotDeg.roll, 3) + ']';
  }
  const scale = blockish || rec.scale == null ? 'null' : fixed(rec.scale, 4);
  const origin = '[' + (rec.origin || [0, 0, 0]).map(v => fixed(v, 0) === '-0' ? '0' : String(v === 0 ? 0 : v)).join(',') + ']';
  return '{"id":' + JSON.stringify(rec.id) + ',"way":' + JSON.stringify(rec.way) + ',"kind":' + JSON.stringify(rec.kind) +
    ',"item":' + JSON.stringify(rec.item) + ',"origin":' + origin + ',"turn":' + (rec.turn || 0) + ',"pos":' + pos +
    ',"rotDeg":' + rot + ',"scale":' + scale + ',"level2":' + (rec.level2 ? 'true' : 'false') + '}';
}
/** Ordinal (code unit) order, as 5.3 asks. */
export function byId(a, b) {
  return a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
}
