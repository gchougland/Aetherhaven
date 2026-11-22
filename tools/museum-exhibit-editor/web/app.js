// Wiring: data, the core loop (pick, see, change, save, reload), address parameters and the self-test (design 2, 7).
import * as THREE from 'three';
import * as M from './museum_math.js';
import { View } from './scene.js';
import { loadModel, fetchJson, cubeObject, setOpacity } from './model.js';
import { renderList, renderInspector, renderStatus, wayGlyph } from './panels.js';
import { buildRoomContext } from './roomctx.js';

const Q = new URLSearchParams(location.search);
const TOKEN = document.querySelector('meta[name="exhibit-token"]')?.content || '';
const stateEl = document.getElementById('state');
const APP = 'Aetherhaven Museum Exhibit Editor';
const clone = v => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));
const eq = (a, b) => JSON.stringify(a ?? null) === JSON.stringify(b ?? null);
const r4 = v => Math.round(v * 1e4) / 1e4 + 0;
const r2 = v => Math.round(v * 100) / 100 + 0;
const snapTo = (v, step) => Math.round(v / step) * step + 0;

export const S = {
  session: null, cat: null, kindsWork: {}, kindsSaved: {}, entriesWork: new Map(), entriesSaved: new Map(), entryFrom: new Map(),
  exhibits: [], byId: new Map(), facts: new Map(), sel: null, level: 1, mode: 'translate', view: 'visitor',
  snap: { on: true, move: 1 / 32, turn: 15, scale: 0.05 }, undo: [], redo: [], touched: new Set(), lastSave: null,
  saveNote: null, filter: { q: '', ways: new Set(['posed', 'item', 'specimen', 'figure', 'none']) }, config: {},
  userActed: false, nodes: new Map(), drag: null, mountKey: null, status: 'loading', drawGen: 0,
  room: { byKind: {}, radius: 6, cache: new Map(), key: null, gen: 0, stats: null, error: null },
};
let view;

// ---- markers for checkers (design 7): title is the marker until the person first acts --------------------------
function setStatus(s) {
  S.status = s;
  stateEl.dataset.status = s;
  updateTitle();
}
function updateTitle() {
  const dirty = pendingKeys().length > 0;
  document.getElementById('dirty-star').textContent = dirty ? '*' : '';
  if (!S.userActed || S.status.startsWith('error') || S.status.startsWith('selftest')) { document.title = S.status; return; }
  const ex = S.byId.get(S.sel);
  document.title = (dirty ? '* ' : '') + APP + (ex ? ' — ' + ex.name : '');
}
window.addEventListener('pointerdown', () => { if (!S.userActed && S.status === 'ready') { S.userActed = true; updateTitle(); } }, { capture: true });
window.addEventListener('pointermove', () => { if (!S.userActed && S.status === 'ready') { S.userActed = true; updateTitle(); } }, { capture: true });
window.addEventListener('keydown', () => { if (!S.userActed && S.status === 'ready') { S.userActed = true; updateTitle(); } }, { capture: true });

async function api(path, body, method) {
  const opt = body === undefined ? {} : { method: method || 'POST', headers: { 'Content-Type': 'application/json', 'X-Exhibit-Token': TOKEN }, body: JSON.stringify(body) };
  const r = await fetch(path, opt);
  let j = null; try { j = await r.json(); } catch { j = null; }
  return { status: r.status, ok: r.ok, json: j };
}

// ---- stores: the numbers a handle writes ---------------------------------------------------------------------------
// keys: seat|<kind>|<s>   pose|<kind>|<pose|poseByFamily.F>   entry|<kind>|<itemId>
function kindData(kind, which = 'work') { return (which === 'work' ? S.kindsWork : S.kindsSaved)[kind]; }
function getStore(key, which = 'work') {
  const [t, kind, rest] = key.split('|');
  if (t === 'entry') return clone((which === 'work' ? S.entriesWork : S.entriesSaved).get(kind + '|' + rest) || null);
  const k = kindData(kind, which); if (!k) return null;
  if (t === 'seat') {
    const s = +rest, q = k.seats?.[s];
    const p = Array.isArray(q) ? q : q?.point;
    return Array.isArray(p) ? p.slice(0, 3) : null;
  }
  if (t === 'pose') {
    const obj = rest === 'pose' ? k.pose : k.poseByFamily?.[rest.slice('poseByFamily.'.length)];
    return obj ? { pitch: obj.pitch ?? 0, yaw: obj.yaw ?? 0, roll: obj.roll ?? 0, scale: obj.scale ?? 0 } : null;
  }
  return null;
}
function setStore(key, value) {
  const [t, kind, rest] = key.split('|');
  S.touched.add(key);
  if (t === 'entry') { const kk = kind + '|' + rest; if (value == null) S.entriesWork.delete(kk); else S.entriesWork.set(kk, clone(value)); return; }
  const k = kindData(kind);
  if (t === 'seat') {
    const s = +rest;
    if (Array.isArray(k.seats[s])) k.seats[s] = value.slice(0, 3); else k.seats[s].point = value.slice(0, 3);
  } else if (t === 'pose') {
    if (rest === 'pose') { if (value == null) delete k.pose; else k.pose = { ...clone(value) }; }
    else { const f = rest.slice('poseByFamily.'.length); k.poseByFamily = k.poseByFamily || {}; if (value == null) delete k.poseByFamily[f]; else k.poseByFamily[f] = clone(value); }
  }
}
export function pendingKeys() { return [...S.touched].filter(k => !eq(getStore(k, 'work'), getStore(k, 'saved'))); }

// ---- per exhibit ---------------------------------------------------------------------------------------------------
function seat0Of(ex) {
  if (ex.way !== 'figure') return ex;
  return S.exhibits.find(e => e.room === ex.room && e.mount === ex.mount && e.seat === 0) || ex;
}
function factsOf(itemId) { const f = S.facts.get(itemId); return f ? { itemScale: f.itemScale || 1, plainBlock: !!f.plainBlock } : {}; }
function ctxOf(ex, which = 'work', withEntry = true) {
  const s0 = seat0Of(ex);
  const kind = kindData(ex.kind, which) || { kind: ex.kind };
  const entries = which === 'work' ? S.entriesWork : S.entriesSaved;
  return M.fixtureCtx({ kind, seat: ex.way === 'figure' ? 0 : ex.seat, slot: s0.slot || {}, exhibit: s0.exhibit || {},
    entry: withEntry ? entries.get(ex.kind + '|' + s0.itemId) || null : null, itemId: s0.itemId });
}
/** seeded: for a block seat with no Level 2 entry, the transform it WOULD have as a posed block (drag start). */
export function transformFor(ex, which = 'work', withEntry = true, seeded = false) {
  if (!['item', 'posed', 'specimen', 'figure', 'block', 'stage'].includes(ex.effWay)) return null;
  try {
    const ctx = ctxOf(ex, which, withEntry);
    if (seeded && ex.effWay === 'block' && !ctx.entry) ctx.entry = entrySeed(ex);
    return M.transformOf(ex.effWay, ctx, factsOf(ex.itemId));
  } catch { return null; }
}
function seatIndex(ex) {
  const pts = M.seatPoints(kindData(ex.kind));
  return Math.min(ex.way === 'figure' ? 0 : ex.seat, pts.length - 1);
}
/** The store keys an exhibit reads (for unsaved marks and "also moves"). */
function keysRead(ex) {
  if (ex.effWay === 'habitat') return ['entry|' + ex.kind + '|' + ex.itemId]; // m2-scale: its size, per item

  const k = kindData(ex.kind) || {};
  const keys = ['seat|' + ex.kind + '|' + seatIndex(ex)];
  const fam = ex.way === 'specimen' ? null : M.familyOf(ex.itemId);
  if (['posed', 'item', 'specimen'].includes(ex.effWay)) keys.push('pose|' + ex.kind + '|' + (ex.effWay === 'specimen' ? 'pose' : (M.poseSourceOf(k, fam) || 'pose')));
  keys.push('entry|' + ex.kind + '|' + seat0Of(ex).itemId);
  return keys;
}
export function isUnsaved(ex, pend = pendingKeys()) { const r = keysRead(ex); return pend.some(p => r.includes(p)); }
export function hasEntry(ex) { return S.entriesWork.has(ex.kind + '|' + seat0Of(ex).itemId); }

/** What the inspector edits for the selected exhibit at the chosen level. */
export function targetFor(ex, level = S.level) {
  const k = kindData(ex.kind) || { kind: ex.kind };
  const t = M.targetOf(level, ex.effWay, k, M.familyOf(ex.itemId), ex.seat);
  if (t.none) return t;
  if (t.level === 1) {
    t.pointKey = 'seat|' + ex.kind + '|' + seatIndex(ex);
    t.poseKey = 'pose|' + ex.kind + '|' + t.path;
    if (ex.effWay === 'figure') t.poseKey = null;
  } else {
    t.entryKey = 'entry|' + ex.kind + '|' + seat0Of(ex).itemId;
  }
  // a posed block reads only its entry's scale, so a slot scale does not lock it
  if (ex.slot && ex.slot.scale > 0 && t.fields.scale && ex.effWay !== 'block') { t.fields.scale = false; t.reasons.scale = 'set by the room file ' + ex.room + '.json, slot line ' + ex.mount + '; the room file wins over both levels'; t.scaleLocked = true; }
  return t;
}
/** Seeds of a new Level 2 entry (4.8). */
function entrySeed(ex) {
  const k = kindData(ex.kind) || {};
  let p = { pitch: 0, yaw: 0, roll: 0 };
  // the entry replaces the pose whole, so it is seeded with what the way reads today (item and block: 0)
  if (ex.effWay === 'posed') { const f = M.poseFor(k, M.familyOf(ex.itemId)); p = { pitch: f.pitch, yaw: f.yaw, roll: f.roll }; }
  else if (ex.effWay === 'specimen') { const f = M.poseFor(k, null); p = { pitch: f.pitch, yaw: f.yaw, roll: f.roll }; }
  return { offset: [0, 0, 0], pitch: p.pitch, yaw: p.yaw, roll: p.roll, scale: 0 };
}
/** The target's stored numbers in the server's order: {point:[r,u,f], pose:{pitch,yaw,roll,scale}} (null where absent). */
export function storedOf(ex, t = targetFor(ex), which = 'work') {
  if (t.none) return null;
  if (t.level === 2) {
    const e = getStore(t.entryKey, which) || entrySeed(ex);
    return { point: e.offset || [0, 0, 0], pose: { pitch: e.pitch ?? 0, yaw: e.yaw ?? 0, roll: e.roll ?? 0, scale: e.scale ?? 0 }, exists: !!getStore(t.entryKey, which) };
  }
  return { point: getStore(t.pointKey, which), pose: t.poseKey ? (getStore(t.poseKey, which) || { pitch: 0, yaw: 0, roll: 0, scale: 0 }) : null, poseExists: t.poseKey ? !!getStore(t.poseKey, which) : false };
}
/** Write the target's numbers. part = 'point' | 'pose'. Returns the list of {key,before,after}. */
function writeTarget(ex, t, part, value) {
  if (t.level === 2) {
    const before = getStore(t.entryKey);
    const cur = before || entrySeed(ex);
    const after = part === 'point' ? { ...cur, offset: value.slice(0, 3) } : { ...cur, pitch: value.pitch, yaw: value.yaw, roll: value.roll, scale: value.scale };
    const e = { offset: after.offset, pitch: after.pitch, yaw: after.yaw, roll: after.roll, scale: after.scale };
    return [{ key: t.entryKey, before, after: e }];
  }
  const key = part === 'point' ? t.pointKey : t.poseKey;
  return [{ key, before: getStore(key), after: clone(value) }];
}
function apply(changes, pushUndo = true, exId = S.sel) {
  const real = changes.filter(c => !eq(c.before, c.after));
  if (!real.length) return false;
  for (const c of real) setStore(c.key, c.after);
  if (pushUndo) { S.undo.push({ exId, changes: real }); S.redo = []; }
  refresh();
  return true;
}
function undo() { const u = S.undo.pop(); if (!u) return; select(u.exId, { keepView: true }); for (const c of u.changes) setStore(c.key, c.before); S.redo.push(u); refresh(); }
function redo() { const u = S.redo.pop(); if (!u) return; select(u.exId, { keepView: true }); for (const c of u.changes) setStore(c.key, c.after); S.undo.push(u); refresh(); }

// ---- loading -----------------------------------------------------------------------------------------------------
function indexEntries(cat) {
  const m = new Map(), from = new Map();
  for (const f of cat.poses?.files || []) for (const e of f.entries || []) {
    const k = e.kind + '|' + e.itemId;
    if (!m.has(k)) { m.set(k, { offset: e.offset || [0, 0, 0], pitch: e.pitch ?? 0, yaw: e.yaw ?? 0, roll: e.roll ?? 0, scale: e.scale ?? 0 }); from.set(k, f.file); }
  }
  return { m, from };
}
function adoptCatalog(cat) {
  S.cat = cat;
  S.kindsSaved = {}; for (const [k, v] of Object.entries(cat.kinds)) S.kindsSaved[k] = clone(v.data);
  const { m, from } = indexEntries(cat);
  S.entriesSaved = m; S.entryFrom = from;
}
async function loadAll() {
  S.session = (await api('/api/session')).json || {};
  const c = await api('/api/catalog');
  if (!c.ok) throw new Error('catalog: HTTP ' + c.status);
  adoptCatalog(c.json);
  S.kindsWork = clone(S.kindsSaved);
  S.entriesWork = new Map([...S.entriesSaved].map(([k, v]) => [k, clone(v)]));
  S.config = (await api('/api/config')).json || {};
  if (S.config.snapMove !== undefined) S.snap.move = S.config.snapMove || 0;
  if (S.config.snapTurn !== undefined) S.snap.turn = S.config.snapTurn || 0;
  if (S.config.snapScale !== undefined) S.snap.scale = S.config.snapScale || 0;
  if (S.config.roomByKind && typeof S.config.roomByKind === 'object') S.room.byKind = { ...S.config.roomByKind };
  if (S.config.roomRadius > 0) S.room.radius = S.config.roomRadius;
  if (+Q.get('radius') > 0) S.room.radius = +Q.get('radius'); // address overrides are never saved
  // Habitat residents are rows too (the game places them; m2-scale: their size is set per item, This item, scale
  // only): one per resident, with the dump's id form `<room>/habitat:<id>#<n>`. Drawn as the habitat's hatch or gate,
  // its boxes and every resident at its home point. Their Level 2 entry is keyed by the hatch or gate's kind.
  const habRows = [];
  for (const h of S.cat.habitats || []) {
    const use = h.use || {};
    (h.residentInfo || (h.residents || []).map(i => ({ itemId: i }))).forEach((r, n) => {
      habRows.push({ id: `${h.room}/habitat:${h.id}#${n}`, room: h.room, mount: 'habitat:' + h.id, seat: n,
        kind: M.habitatKindOf(h), facing: use.facing || 'south', cell: Array.isArray(use.cell) ? use.cell.map(Math.floor) : [0, 0, 0],
        itemId: r.itemId, name: r.name || r.itemId, icon: r.icon || null, family: null, way: 'habitat',
        slot: { scale: 0, turn: 0, lift: 0 }, exhibit: { scale: 0, seatOffset: null, yawOffset: 0 }, dump: null,
        habitat: h, resident: r });
    });
  }
  // A dump line with way `item` on a block seat (or a posed seat that falls back to its block) that has a Level 2
  // entry is a posed block (m2-game2 point 2): the page keeps it a block seat, decided from the files (wayOf below),
  // so it is drawn as the block's display, scaled by the entry alone. Every other dump way wins (design 5.4).
  const entryKeys = new Set(S.entriesWork.keys());
  const converted = e => e.dump?.way === 'item' && ['block', 'posed'].includes(e.kindWay) && entryKeys.has(e.kind + '|' + e.itemId);
  const all = S.cat.exhibits.map((e, i) => ({ ...e, order: i, effWay: converted(e) ? e.kindWay : (e.dump?.way || e.way), useRule: !e.dump?.way || converted(e) }))
    .concat(habRows.map((e, i) => ({ ...e, order: 1e6 + i, effWay: 'habitat' })));
  S.exhibits = all.sort((a, b) => (a.room < b.room ? -1 : a.room > b.room ? 1 : a.order - b.order));
  S.byId = new Map(S.exhibits.map(e => [e.id, e]));
  S.roomFloor = new Map();
  for (const r of S.cat.rooms) { let f = Infinity; for (const l of r.slots || []) if (Array.isArray(l.cell)) f = Math.min(f, Math.floor(l.cell[1])); S.roomFloor.set(r.id, Number.isFinite(f) ? f : 0); }
  S.roomName = new Map(S.cat.rooms.map(r => [r.id, r.wingName || r.wing]));
  // annex copies (`core_receiving_room#1`, spare seats from a dump) share their base room's floor and name
  for (const e of S.exhibits) { const base = e.room.split('#')[0]; if (base !== e.room) { S.roomFloor.set(e.room, S.roomFloor.get(base) ?? 0); S.roomName.set(e.room, (S.roomName.get(base) || '') + ' (annex, spare seats)'); } }
  S.mountPose = new Map();
  for (const r of S.cat.rooms) for (const l of r.slots || []) if (l.mount && l.pose && !S.mountPose.has(r.id + '/' + l.mount)) S.mountPose.set(r.id + '/' + l.mount, l.pose);
  await applyWayRule();
}
/** A sensible first exhibit: the first posed weapon or tool in list order (one item on its own fixture, every handle). */
function firstExhibit() {
  return (S.exhibits.find(e => e.effWay === 'posed' && M.familyOf(e.itemId)) || S.exhibits.find(e => e.effWay === 'posed') ||
    S.exhibits.find(e => e.effWay !== 'habitat') || S.exhibits[0])?.id;
}
// MuseumDisplayService.wayOf (java:427-440), applied when no seat dump gives the way: a posed seat whose item has no
// Model+Texture of its own stands as its block (the exhibit's showBlock, else the item's block) when one exists, else
// as its item; a block seat with no block is shown as its item. The 9 festival trophies are posed block items.
async function applyWayRule() {
  const planned = e => e.kindWay || e.way; // the kind's own `show` (the catalogue's `way` is the dump's when loaded)
  const need = S.exhibits.filter(e => e.useRule && e.itemId && (planned(e) === 'posed' || planned(e) === 'block'));
  const ids = new Set();
  for (const e of need) { ids.add(e.itemId); if (e.showBlock) ids.add(e.showBlock); }
  await Promise.all([...ids].map(id => resolveItem(id).catch(() => null)));
  for (const e of need) {
    const it = S.facts.get(e.itemId);
    if (planned(e) === 'posed' && it && it.model && it.texture) { e.effWay = 'posed'; continue; }
    const b = e.showBlock ? S.facts.get(e.showBlock) : it;
    const way = b && b.block ? 'block' : 'item';
    if (way !== planned(e)) e.wayFrom = planned(e);
    e.effWay = way;
  }
}
async function resolveItem(id) {
  if (!S.facts.has(id)) S.facts.set(id, await fetchJson('/api/resolve?item=' + encodeURIComponent(id)));
  return S.facts.get(id);
}

// ---- room context: the real room around the mount (roomctx.js, museum_math.contextBlocks) -------------------------
/** On by default for a kind whose seat lies outside its own cells (hoist, keepers hatch, picture frame); else off.
 *  A click remembers the choice per kind of fixture in the tool's config; ?room=1|0 overrides without saving. */
function roomOn(ex) {
  if (Q.get('room') === '1') return true;
  if (Q.get('room') === '0') return false;
  if (typeof S.room.byKind[ex.kind] === 'boolean') return S.room.byKind[ex.kind];
  return M.seatOutside(kindData(ex.kind)) > 0.01;
}
/** A fixture whose exhibit hangs well away from it (the Hoist Winch: 4 up, 2 out): framed so both show. */
function hangs(ex) { return ex.effWay !== 'habitat' && M.seatOutside(kindData(ex.kind)) >= 1.5; }
function contextPoints(ex) {
  const pts = M.seatPoints(kindData(ex.kind));
  if (ex.effWay === 'habitat' && ex.habGeo) { for (const b of ex.habGeo.boxes) pts.push(b.min, b.max); pts.push(ex.habGeo.home); }
  return pts;
}
async function updateRoomContext(ex) {
  const R = S.room;
  const on = roomOn(ex);
  const key = ex.room.split('#')[0] + '/' + ex.mount + '|' + (ex.effWay === 'habitat' ? ex.id : '') + '|' + R.radius;
  const want = on ? key : null;
  setContextClipFor(ex);
  if (R.key === want) return;
  const gen = ++R.gen;
  R.key = want; R.error = null;
  if (!on) { R.stats = null; view.setContext(null); return; }
  let hit = R.cache.get(key);
  if (!hit) {
    const data = await fetchJson('/api/roomprefab?room=' + encodeURIComponent(ex.room.split('#')[0]));
    if (gen !== R.gen) return;
    if (!data || !Array.isArray(data.blocks)) { R.stats = null; R.error = 'no room prefab' + (data && data.error ? ': ' + data.error : ''); view.setContext(null); return; }
    const t0 = performance.now();
    const k = kindData(ex.kind) || {};
    const sel = M.contextBlocks(data, { cell: ex.cell, facing: ex.facing, kindCells: k.cells, points: contextPoints(ex), radius: R.radius,
      hang: hangs(ex), seats: M.seatPoints(k) });
    const built = await buildRoomContext(data, sel);
    built.stats.ms = Math.round(performance.now() - t0);
    built.stats.prefab = data.prefab;
    hit = built;
    R.cache.set(key, hit);
    if (R.cache.size > 24) R.cache.delete(R.cache.keys().next().value);
    if (gen !== R.gen) return;
  }
  R.stats = hit.stats;
  view.setContext(hit.group);
}
/** The cutaway sits 0.75 beyond the selected exhibit, toward the camera; the room's floor always stays. */
function setContextClipFor(ex) {
  if (!ex || !view) return;
  const feet = (S.roomFloor.get(ex.room) ?? ex.cell[1]) - ex.cell[1];
  view.setContextClip({ focus: selectedSeatPoint(), margin: 0.75, floorY: Math.min(0, feet) });
}
async function toggleRoom() {
  const ex = S.byId.get(S.sel); if (!ex) return;
  S.room.byKind[ex.kind] = !roomOn(ex);
  persistConfig();
  await updateRoomContext(ex); // the camera stays where it is: the room is not part of the framed bounds
  renderPanels();
}

// ---- drawing a mount ------------------------------------------------------------------------------------------------
function mountOf(ex) { return S.exhibits.filter(e => e.room === ex.room && e.mount === ex.mount); }
async function buildDrawable(ex) {
  const it = await resolveItem(ex.itemId);
  const way = ex.effWay;
  ex.unconfirmed = false;
  if (way === 'posed') {
    if (it && it.model && it.texture) { const m = await loadModel(it.model, it.texture); if (m) return { object: m.object, unit: 'model' }; }
    ex.unconfirmed = true; // falls to the item drawing
  }
  if (way === 'posed' || way === 'item') {
    if (it && it.model) { const m = await loadModel(it.model, it.texture); if (m) return { object: m.object, unit: 'item' }; }
    if (it && it.block) {
      if (it.block.model) { const m = await loadModel(it.block.model, it.block.texture); if (m) return { object: m.object, unit: 'itemblock', blockScale: it.block.modelScale || 1 }; }
      return { object: await cubeObject(it.block.faces, 32), unit: 'itemblock', blockScale: 1 };
    }
    return { object: placeholder(), unit: 'item' };
  }
  if (way === 'specimen') {
    const id = (ex.specimenModel || ex.itemId.replace(/^Fish_/, '').replace(/_Item$/, ''));
    const r = await fetchJson('/api/resolve?model=' + encodeURIComponent(id));
    // p3-rotate: the game sends the static model with the Idle clip's frame-0 root turn folded into its pose; draw the
    // same (root chain at frame 0, limbs in their bind pose)
    if (r && r.model) { const m = await loadModel(r.model, r.texture, r.animations?.Idle, { rootOnly: true }); if (m) return { object: m.object, unit: 'model' }; }
    return { object: placeholder(), unit: 'model' };
  }
  if (way === 'figure') {
    // One figure per mount, wearing every seat's armour piece (render.md 1.8 / 2.4: the armour model's roots are
    // pieces named after the figure's rig nodes, so they hang on the posed figure's frames).
    const pose = S.mountPose.get(ex.room + '/' + ex.mount);
    let r = pose ? await fetchJson('/api/resolve?model=' + encodeURIComponent('Aetherhaven_Museum_Figure_' + pose)) : null;
    if (!r || !r.model) r = await fetchJson('/api/resolve?model=Aetherhaven_Museum_Figure_Rest');
    if (r && r.model) {
      const m = await loadModel(r.model, r.texture, r.animations?.Idle);
      if (m) {
        const g = new THREE.Group(); g.add(m.object);
        const pieces = [];
        for (const e of mountOf(ex)) {
          const a = await resolveItem(e.itemId);
          let drawn = 0;
          if (a && a.model) { const am = await loadModel(a.model, a.texture, null, { base: m.built.frames }); if (am) { g.add(am.object); drawn = am.built.surfaces.length; } }
          pieces.push({ itemId: e.itemId, drawn });
        }
        for (const e of mountOf(ex)) e.armour = pieces;
        return { object: g, unit: 'model', figureId: ex.room + '/' + ex.mount };
      }
    }
    return { object: placeholder(), unit: 'model' };
  }
  if (way === 'block') {
    ex.blockFromItem = false;
    // The block the server places is the kind's showBlock for this item when the catalog names one
    // (Ore_Copper -> Ore_Copper_Stone, Ingredient_Crystal_Blue -> Rock_Crystal_Blue_Medium); else the item itself.
    const placed = ex.showBlock && ex.showBlock !== ex.itemId ? await resolveItem(ex.showBlock) : it;
    const pb = (placed && placed.block) ? placed : it;
    ex.blockCubeMissing = !!(pb && pb.block && pb.block.drawType === 'CubeWithModel' && !pb.block.faces);
    if (pb && pb.block) {
      // CubeWithModel (the ores): the stone cube AND the ore model, both in block units (32 a block)
      const cube = pb.block.faces && (!pb.block.model || pb.block.drawType === 'CubeWithModel') ? await cubeObject(pb.block.faces, 32) : null;
      if (pb.block.model) {
        const m = await loadModel(pb.block.model, pb.block.texture);
        if (m) {
          const s = pb.block.modelScale || 1;
          if (!cube) return { object: m.object, unit: 'block', blockScale: s };
          const g = new THREE.Group(); cube.scale.setScalar(1 / s); g.add(cube); g.add(m.object); // cube stays one block
          return { object: g, unit: 'block', blockScale: s };
        }
      }
      return { object: cube || await cubeObject(pb.block.faces, 32), unit: 'block', blockScale: 1 };
    }
    // no block model from the resolver: draw the item's own model at block size, and say so
    if (it && it.model) { const m = await loadModel(it.model, it.texture); if (m) { ex.blockFromItem = true; return { object: m.object, unit: 'block', blockScale: 1 }; } }
    return { object: placeholder(), unit: 'block' };
  }
  if (way === 'habitat') {
    const id = ex.resident?.specimenModel || ex.resident?.model;
    const r = id ? await fetchJson('/api/resolve?model=' + encodeURIComponent(id)) : null;
    if (r && r.model) { const m = await loadModel(r.model, r.texture, r.animations?.Idle); if (m) return { object: m.object, unit: 'model', modelId: id, hitBox: r.hitBox || null }; }
    ex.noModel = true;
    return { object: placeholder(), unit: 'model' };
  }
  return null;
}
/** The habitat's boxes and home point in the fixture frame of its hatch or gate (room cells -> 4.1). */
function habitatGeometry(ex) {
  const h = ex.habitat || {};
  const cell = ex.cell, facing = ex.facing;
  const boxes = (h.boxes || []).filter(b => Array.isArray(b) && b.length === 2).map(([lo, hi]) => {
    const a = M.roomToFixture([lo[0], lo[1], lo[2]], cell, facing), b = M.roomToFixture([hi[0] + 1, hi[1] + 1, hi[2] + 1], cell, facing);
    return { min: [Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2])], max: [Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2])], cells: [lo, hi] };
  });
  // ShowHabitat.home: the resident's own home point (leash habitats), else the middle of the first box's floor
  // (the game uses the planned seat instead when that lies inside the habitat; the planner's choice is Java-only)
  let home = h.homes && Array.isArray(h.homes[ex.itemId]) ? h.homes[ex.itemId] : null, homeFrom = 'its home point in the room file';
  if (!home && boxes.length) {
    const [lo, hi] = boxes[0].cells;
    home = [(lo[0] + hi[0] + 1) / 2, lo[1], (lo[2] + hi[2] + 1) / 2]; homeFrom = 'the middle of the first box\'s floor';
    // m2-scale: residents with no home of their own all start at that point in game; the page spreads them along
    // the box's long side so each one can be seen and sized (for the picture only)
    const homeless = S.exhibits.filter(e => e.effWay === 'habitat' && e.room === ex.room && e.mount === ex.mount && !(h.homes && Array.isArray(h.homes[e.itemId])));
    const i = homeless.findIndex(e => e.id === ex.id), n = homeless.length;
    if (n > 1 && i >= 0) {
      const alongX = hi[0] - lo[0] >= hi[2] - lo[2];
      const a = alongX ? 0 : 2;
      home[a] = lo[a] + (i + 0.5) * (hi[a] - lo[a] + 1) / n;
      homeFrom += ', spread along it for the picture only (the game starts them all at the middle; they swim or walk from there)';
    }
  }
  return { boxes, home: home ? M.roomToFixture(home, cell, facing) : [0, 0, 1], homeFrom };
}
function placeholder() {
  const g = new THREE.Group();
  const m = new THREE.Mesh(new THREE.BoxGeometry(16, 16, 16), new THREE.MeshBasicMaterial({ color: 0x777b82, wireframe: true }));
  m.position.y = 8; g.add(m); return g;
}
/**
 * The block a mount's anchor holds, by ShowStage.wanted, with every exhibit of the mount treated as placed. That
 * rule owns every kind's `states` and `statesByItem`, whatever its way (the Series Shelf's spines, the Hide Frame's
 * hide, the lit seam lamp, the served feast setting). null when the kind has no states.
 */
function anchorStateOf(ex) {
  if (ex.effWay === 'habitat') return null;
  const k = kindData(ex.kind) || {};
  const seats = mountOf(ex).filter(e => e.effWay !== 'habitat').sort((a, b) => a.seat - b.seat).map(e => ({ itemId: e.itemId, shown: true }));
  const st = M.stageBlockOf(k, seats);
  return st && st.block && st.block !== k.block ? { ...st, count: seats.length } : (st ? { ...st, base: true, count: seats.length } : null);
}
async function drawMount(ex) {
  const key = ex.room + '/' + ex.mount; // m2-scale: a habitat draws every resident (the selected one in full)
  if (S.mountKey === key) { placeAll(); return; }
  S.mountKey = key;
  const gen = ++S.drawGen; // a newer selection abandons this build after any await
  const stale = () => gen !== S.drawGen;
  view.clear();
  S.nodes.clear();
  const kd = S.cat.kinds[ex.kind];
  const k = kindData(ex.kind) || {};
  const hg = ex.effWay === 'habitat' ? habitatGeometry(ex) : null;
  const gridCells = (k.cells || [[0, 0, 0]]).concat(hg ? hg.boxes.flatMap(b => [[Math.floor(b.min[0] + 0.5), 0, Math.floor(b.min[2] + 0.5)], [Math.ceil(b.max[0] - 0.5) - 1, 0, Math.ceil(b.max[2] - 0.5) - 1]]) : []);
  // a habitat's grid lies on its lowest box floor, so the creature standing there is not under it
  view.addGrid(gridCells, hg && hg.boxes.length ? Math.min(0, ...hg.boxes.map(b => b.min[1])) : 0);
  // the fixture model; when the kind has states, the state block the game would put on the anchor
  let fx = kd?.fixture;
  const st = anchorStateOf(ex);
  ex.anchorState = st;
  for (const e of mountOf(ex)) e.anchorState = st;
  if (st && !st.base) {
    const r = await fetchJson('/api/resolve?block=' + encodeURIComponent(st.block)); if (stale()) return;
    if (r && r.model) fx = { model: r.model, texture: r.texture, modelScale: r.modelScale }; else st.missing = true;
  }
  if (fx && fx.model) {
    const m = await loadModel(fx.model, fx.texture);
    if (stale()) return;
    if (m) { m.object.scale.setScalar((fx.modelScale || 1) / 32); view.fixture.add(m.object); }
  }
  if (ex.effWay === 'habitat') {
    ex.habGeo = hg;
    view.addBoxes(hg.boxes);
    for (const e of mountOf(ex)) {
      if (e.effWay !== 'habitat') continue;
      e.habGeo = e === ex ? hg : habitatGeometry(e);
      const d = await buildDrawable(e);
      if (stale()) return;
      S.nodes.set(e.id, { ...view.makeExhibitNode(d.object), d });
    }
    placeAll();
    return;
  }
  const figures = new Map();
  for (const e of mountOf(ex)) {
    if (e.effWay === 'stage' || e.effWay === 'habitat') continue;
    if (e.effWay === 'figure' && figures.has(e.room + '/' + e.mount)) { S.nodes.set(e.id, figures.get(e.room + '/' + e.mount)); continue; }
    const d = await buildDrawable(e);
    if (stale()) return;
    if (!d) continue;
    const node = { ...view.makeExhibitNode(d.object), d };
    if (d.figureId) { node.members = mountOf(e).filter(o => o.effWay === 'figure').map(o => o.id); figures.set(d.figureId, node); }
    S.nodes.set(e.id, node);
  }
  // a stage row has no node of its own: mark its seat point so the selected row shows where it sits
  if (ex.effWay === 'stage') { const t = transformFor(ex); const p = M.seat(ctxOf(ex)); if (t) view.addMarker([p.x, p.y, p.z]); }
  placeAll();
}
function placeAll() {
  const done = new Set();
  for (const [id, n] of S.nodes) {
    if (done.has(n)) continue; // a figure's one node is shared by its four seats
    done.add(n);
    const ex = S.byId.get(id);
    if (ex.effWay === 'habitat') {
      const g = ex.habGeo || habitatGeometry(ex);
      n.outer.position.set(g.home[0], g.home[1], g.home[2]);
      // facing the visitor (yaw 180 in the fixture frame, like a south seat); the game turns it as it swims or walks
      n.outer.rotation.set(0, Math.PI, 0); n.inner.rotation.set(0, Math.PI, 0);
      n.outer.scale.set(1, 1, 1); // the scale handle's factor is read during a drag, never kept (4.6)
      // ShowHabitat.fitScale: min(1, fit in the home box less 0.15), at least 0.15, from the model's HitBox (the
      // game's rule, m2-scale); a model with no HitBox is fitted by its mesh bounds instead (approximate)
      let s = 1;
      const b = g.boxes[0];
      ex.fitFrom = null;
      if (b) {
        const hb = n.d.hitBox;
        const w = Math.min(b.max[0] - b.min[0], b.max[2] - b.min[2]), h = b.max[1] - b.min[1];
        if (hb) {
          const hw = hb.max[0] - hb.min[0], hh = hb.max[1] - hb.min[1], hd = hb.max[2] - hb.min[2];
          if (hw > 0 && hh > 0 && hd > 0) { s = Math.max(0.15, Math.min(1, (w - 0.15) / Math.max(hw, hd), (h - 0.15) / hh)); ex.fitFrom = 'hitbox'; }
        }
        if (!ex.fitFrom) {
          n.inner.scale.setScalar(1 / 64); n.outer.updateMatrixWorld(true);
          const size = new THREE.Box3().setFromObject(n.inner).getSize(new THREE.Vector3());
          if (size.x > 0 && size.y > 0) { s = Math.max(0.15, Math.min(1, (w - 0.15) / Math.max(size.x, size.z), (h - 0.15) / size.y)); ex.fitFrom = 'mesh'; }
        }
      }
      ex.fitScale = s;
      // m2-scale: ShowHabitat.scaleFor: the slot's scale (0 for a resident), else the This item entry's, else the fit
      ex.livingScale = M.livingScale(0, S.entriesWork.get(ex.kind + '|' + ex.itemId) || null, s);
      n.inner.scale.setScalar(ex.livingScale / 64);
      setOpacity(n.outer, id === S.sel ? 1 : 0.6);
      continue;
    }
    const t = transformFor(ex);
    if (!t) continue;
    if (ex.effWay === 'block' && t.posedBlock) {
      // a posed block: an item-way display of the block, drawn at the placed block's size times the scale
      View.placeOuter(n.outer, t.pos, t.rotDeg);
      n.inner.rotation.set(0, Math.PI, 0);
      n.inner.scale.setScalar((n.d.blockScale || 1) / 32 * t.scale);
    } else if (ex.effWay === 'block') {
      const st = M.seat(ctxOf(ex));
      // fixture frame: the anchor cell spans [-0.5, 0.5] in x and z, so the cell of a point is floor(p + 0.5)
      n.outer.position.set(Math.floor(st.x + 0.5), Math.floor(st.y), Math.floor(st.z + 0.5));
      n.outer.rotation.set(0, 0, 0); n.inner.rotation.set(0, 0, 0);
      n.inner.scale.setScalar((n.d.blockScale || 1) / 32);
    } else {
      View.placeOuter(n.outer, t.pos, t.rotDeg);
      const f = S.facts.get(ex.itemId) || {};
      let s;
      if (n.d.unit === 'model') s = t.scaleSent / 64;
      else if (n.d.unit === 'item') s = (f.itemScale || 1) * t.scaleSent / 64;
      else s = (f.itemScale || 1) * (n.d.blockScale || 1) * t.scaleSent / 64; // block item without Model: its block model at 1/64
      if (ex.effWay === 'posed' && n.d.unit === 'model') s = t.scaleSent / 64;
      n.inner.scale.setScalar(s);
    }
    setOpacity(n.outer, id === S.sel || (n.members && n.members.includes(S.sel)) ? 1 : 0.6);
  }
  attachGizmo();
  view.render();
}

// ---- gizmo ---------------------------------------------------------------------------------------------------------
function ringsFor(ex, t) { return { x: !!t.fields?.pitch, y: !!t.fields?.yaw, z: !!t.fields?.roll }; }
function modeAllowed(ex, t, mode) {
  if (!t || t.none) return false;
  if (mode === 'translate') return !!t.fields.position;
  if (mode === 'rotate') return !!(t.fields.yaw || t.fields.pitch || t.fields.roll);
  if (mode === 'scale') return !!t.fields.scale;
  return false;
}
function attachGizmo() {
  const ex = S.byId.get(S.sel);
  const n = ex && S.nodes.get(ex.id);
  const t = ex && targetFor(ex);
  if (!n || !t || t.none || !modeAllowed(ex, t, S.mode)) { view.gizmo.detach(); return; }
  if (view.gizmo.object !== n.outer) view.gizmo.attach(n.outer);
  view.setGizmoMode(S.mode, ringsFor(ex, t));
}
function snapOn(ev) { return S.snap.on && !(ev && ev.shiftKey) && !S.shiftHeld; }
function onDragStart() {
  const ex = S.byId.get(S.sel); if (!ex) return;
  const t = targetFor(ex); const n = S.nodes.get(ex.id); if (!n || t.none) return;
  // a block with no entry yet: the drag starts from the numbers it will have as a posed block
  const tf = transformFor(ex, 'work', true, ex.effWay === 'block');
  // m2-scale: a live creature has no transform here, only its size (the entry's, else the fit the page measured)
  const scale0 = ex.effWay === 'habitat' ? (ex.livingScale || ex.fitScale || 1) : tf?.scale;
  // the turn is applied as a delta onto the transform's own rotation (equal to the node's, except for a block that
  // is still drawn as a placed block until its first change)
  const qs = tf && tf.rotDeg ? M.quatFromEulerYXZ(tf.rotDeg) : null;
  S.drag = { exId: ex.id, t, stored: clone(storedOf(ex, t)), pos0: n.outer.position.clone(), seatYaw: tf?.seatYaw ?? 0, scale0, changes: null, mode: S.mode,
    q0inv: n.outer.quaternion.clone().invert(), qSeed: qs ? new THREE.Quaternion(qs[0], qs[1], qs[2], qs[3]) : n.outer.quaternion.clone() };
}
function onObjectChange() {
  const D = S.drag; if (!D) return;
  const ex = S.byId.get(D.exId), n = S.nodes.get(D.exId), t = D.t;
  const snap = snapOn();
  let changes = null;
  if (D.mode === 'translate') {
    const d = n.outer.position.clone().sub(D.pos0);
    const p0 = D.stored.point;
    const p = [p0[0] + d.x, p0[1] + d.y, p0[2] + d.z].map(v => (snap && S.snap.move ? r4(snapTo(v, S.snap.move)) : r4(v)));
    changes = writeTarget(ex, t, 'point', p);
  } else if (D.mode === 'rotate') {
    const cur = storedOf(ex, t).pose;
    const q = n.outer.quaternion.clone().multiply(D.q0inv).multiply(D.qSeed);
    const tot = M.nearestEuler([q.x, q.y, q.z, q.w], { pitch: cur.pitch, yaw: D.seatYaw + cur.yaw, roll: cur.roll });
    const step = snap && S.snap.turn ? S.snap.turn : 0;
    const fix = v => (step ? r2(snapTo(v, step)) : r2(v));
    const pose = { ...cur };
    if (t.fields.yaw) pose.yaw = fix(tot.yaw - D.seatYaw);
    if (t.fields.pitch) pose.pitch = fix(tot.pitch);
    if (t.fields.roll) pose.roll = fix(tot.roll);
    changes = writeTarget(ex, t, 'pose', pose);
  } else if (D.mode === 'scale') {
    const factor = n.outer.scale.x;
    let s = D.scale0 * factor;
    s = snap && S.snap.scale ? r4(Math.max(S.snap.scale, snapTo(s, S.snap.scale))) : r4(Math.max(0.05, s));
    const cur = storedOf(ex, t).pose;
    changes = writeTarget(ex, t, 'pose', { ...cur, scale: s });
  }
  if (!changes) return;
  for (const c of changes) setStore(c.key, c.after);
  D.changes = changes.map(c => ({ key: c.key, after: c.after }));
  placeAll(); // rebuilds the outer node from the rounded numbers (4.6), so a drag never accumulates float error
  renderPanels();
}
function onDragEnd(cancel = false) {
  const D = S.drag; S.drag = null; if (!D) return;
  const ex = S.byId.get(D.exId), t = D.t;
  // before = the numbers at drag start, written through the same target
  const before = writeTarget(ex, t, 'point', D.stored.point).map(c => c.key);
  void before;
  const keys = new Set((D.changes || []).map(c => c.key));
  if (!keys.size) return;
  const startVals = new Map();
  if (t.level === 2) startVals.set(t.entryKey, D.stored.exists ? { offset: D.stored.point, ...D.stored.pose } : null);
  else { startVals.set(t.pointKey, D.stored.point); if (t.poseKey) startVals.set(t.poseKey, D.stored.poseExists ? D.stored.pose : null); }
  const changes = [...keys].map(k => ({ key: k, before: startVals.get(k) ?? null, after: getStore(k) }));
  if (cancel) { for (const c of changes) setStore(c.key, c.before); refresh(); return; }
  const real = changes.filter(c => !eq(c.before, c.after));
  if (real.length) { S.undo.push({ exId: D.exId, changes: real }); S.redo = []; }
  refresh();
}

// ---- selection, views, refresh --------------------------------------------------------------------------------------
async function select(id, opts = {}) {
  const ex = S.byId.get(id); if (!ex) return;
  const changedMount = !S.byId.get(S.sel) || S.byId.get(S.sel).room !== ex.room || S.byId.get(S.sel).mount !== ex.mount;
  S.sel = id;
  stateEl.dataset.exhibit = id;
  const t = targetFor(ex);
  if (t.none && S.level === 2) S.level = 1;
  if (!modeAllowed(ex, targetFor(ex), S.mode)) S.mode = ['translate', 'rotate', 'scale'].find(m => modeAllowed(ex, targetFor(ex), m)) || S.mode;
  await drawMount(ex);
  await updateRoomContext(ex);
  if (changedMount && !opts.keepView) setView(S.view === 'orbit' ? 'orbit' : S.view);
  else if (!opts.keepView) setView(S.view);
  refresh();
  if (!opts.noScroll) document.querySelector('.row.sel')?.scrollIntoView({ block: 'nearest' });
}
function selectedSeatPoint() {
  const ex = S.byId.get(S.sel); const t = ex && transformFor(ex);
  if (ex && ex.effWay === 'habitat' && ex.habGeo) return [ex.habGeo.home[0], ex.habGeo.home[1] + 0.4, ex.habGeo.home[2]];
  if (!t) return [0, 0.5, 0];
  return t.pos || [t.cell[0], t.cell[1] + 0.5, t.cell[2]];
}
function setView(name) {
  S.view = name;
  const ex = S.byId.get(S.sel); if (!ex) return;
  const target = selectedSeatPoint();
  const objs = [view.fixture, view.exhibits];
  const b = view.boundsOf(objs);
  if (hangs(ex)) {
    // what the exhibit hangs from (the hoist's beams, two blocks above its seat) belongs in every framed view
    const p = M.seat(ctxOf(ex));
    b.expandByPoint(new THREE.Vector3(p.x, p.y + 2, p.z)).expandByPoint(new THREE.Vector3(0, 0, 0));
  }
  if (name === 'visitor' && hangs(ex)) view.setFramed(b);
  else if (name === 'visitor') view.setVisitor((S.roomFloor.get(ex.room) ?? ex.cell[1]) - ex.cell[1], target);
  else if (name === 'orbit') view.setOrbit(target, b);
  else view.setOrtho(name, b);
  renderViewbar();
}
function refresh() {
  placeAllCheap();
  setContextClipFor(S.byId.get(S.sel)); // the cutaway follows the exhibit through drags, typed numbers and undo
  renderPanels();
  writeState();
  updateTitle();
}
function placeAllCheap() { if (S.nodes.size) placeAll(); }
export function renderPanels() {
  if (!S.drag) renderList(S, api_); // during a drag only the inspector follows the numbers
  renderInspector(S, api_);
  renderStatus(S);
  renderBadges();
  renderViewbar();
}
function writeState() {
  const ex = S.byId.get(S.sel); if (!ex) return;
  const t = targetFor(ex), st = t.none ? null : storedOf(ex, t), tf = transformFor(ex);
  const axes = tf && tf.rotDeg ? M.drawnAxes(tf.rotDeg) : null;
  // m2-scale: a habitat resident's drawn home and size, and every resident of its habitat as drawn
  const living = ex.effWay === 'habitat' ? mountOf(ex).filter(e => e.effWay === 'habitat').map(e => ({ itemId: e.itemId, scale: e.livingScale ?? null, fit: e.fitScale ?? null,
    home: e.habGeo?.home ?? null })) : null;
  stateEl.dataset.numbers = JSON.stringify({ target: t.none ? null : { level: t.level, file: t.file, path: t.path, point: t.pointKey || t.entryKey },
    point: st?.point ?? null, pose: st?.pose ?? null, world: tf ? { pos: tf.pos, rotDeg: tf.rotDeg, scale: tf.scale, scaleSent: tf.scaleSent } : null, living,
    axes, pending: pendingKeys().length, room: S.room.stats ? { on: true, radius: S.room.radius, ...S.room.stats } : { on: false },
    camera: view.persp.position.toArray().map(v => Math.round(v * 100) / 100) });
}

// ---- badges and view bar ----------------------------------------------------------------------------------------------
function renderBadges() {
  const el = document.getElementById('badges'); el.innerHTML = '';
  const ex = S.byId.get(S.sel); if (!ex) return;
  const f = S.facts.get(ex.itemId) || {};
  const add = s => { const d = document.createElement('div'); d.className = 'badge'; d.textContent = s; el.appendChild(d); };
  const tfb = transformFor(ex);
  if (ex.effWay === 'posed' && !ex.unconfirmed) add('Posed: drawn as the item\'s model (the client may draw the dropped item instead; not yet seen)');
  if (ex.effWay === 'posed' || (tfb && tfb.rotDeg && (tfb.rotDeg.pitch || tfb.rotDeg.roll))) add('Pitch and roll: sent, not yet seen in the client');
  if (tfb && tfb.posedBlock) add(M.POSED_BLOCK_NOTE + ' (This item entry); an entry set back to all 0 is removed on save and the real block returns');
  if (ex.effWay === 'habitat') {
    const g = ex.habGeo;
    add(`${ex.habitat?.mode || 'swim'} habitat ${ex.habitat?.id}: ${ex.habitat?.use?.kind || 'hatch'} at ${JSON.stringify(ex.cell)}, ${g ? g.boxes.length : 0} box${g && g.boxes.length === 1 ? '' : 'es'} drawn; shown at ${g ? g.homeFrom : 'its home'}`);
    const own = S.entriesWork.get(ex.kind + '|' + ex.itemId);
    if (own && own.scale > 0) add(`size ${(+own.scale).toFixed(2)}: set for this creature (This item); its box fit would be ${(ex.fitScale || 1).toFixed(2)}`);
    else if (ex.fitScale) add(`size ${ex.fitScale.toFixed(2)}: the game fits it to its box by its hitbox${ex.fitFrom === 'mesh' ? ' (no hitbox found: the page fits the mesh, approximate)' : ''}; set a size under This item`);
    const others = mountOf(ex).filter(e => e.effWay === 'habitat' && e.id !== ex.id).length;
    if (others) add(`${others} other resident${others === 1 ? '' : 's'} of this habitat drawn faded, each at its own size`);
    if (ex.noModel) add('no model resolved for ' + ex.itemId + ': a grey box stands in');
  }
  if (ex.spare) add('spare seat from the seat dump: the planner put it here (Java only); its kind numbers are shared as usual');
  if (ex.anchorState && !ex.anchorState.base) add(`anchor block: ${ex.anchorState.block} (${ex.anchorState.why}, every exhibit of this mount placed)${ex.anchorState.missing ? ' — not found, base drawn' : ''}`);
  if (ex.effWay === 'stage' && ex.anchorState && ex.anchorState.base) add('this item has no state of its own on this fixture: the game shows the empty fixture');
  if (ex.wayFrom) add(`planned ${ex.wayFrom}, shown as its ${ex.effWay}: ${ex.effWay === 'block' ? 'no model of its own' : 'no block to place'} (the server's rule)`);
  if (ex.unconfirmed) add('way unconfirmed: no model and texture found, drawn as the item way');
  if ((ex.effWay === 'item' || ex.unconfirmed) && f.droppedAnimation) add('moves in game (dropped-item animation); drawn still');
  if (ex.effWay === 'specimen') add('still in game: the body as at Idle frame 0, limbs in their rest pose (the game folds that turn into the pose it sends)');
  if (ex.blockFromItem) add('no block model resolved: drawn from the item\'s own model at 32 units a block (inferred)');
  if (ex.effWay === 'block' && ex.showBlock && ex.showBlock !== ex.itemId) add('placed block: ' + ex.showBlock);
  if (ex.blockCubeMissing) add('the block\'s stone cube is not drawn, only its model (cube faces not resolved)');
  if (ex.effWay === 'figure') {
    const a = ex.armour || [];
    const on = a.filter(p => p.drawn).map(p => p.itemId), off = a.filter(p => !p.drawn).map(p => p.itemId);
    add('Idle (pose clip) frame 0; armour on its rig nodes (the piece rule, inferred): ' + (on.join(', ') || 'none') + (off.length ? ' · not drawn (no model): ' + off.join(', ') : ''));
  }
  if (ex.kind === 'shield_boss' && ex.effWay === 'posed') add('check in game: by these rules its face is toward the wall');
  if (roomOn(ex)) {
    const st = S.room.stats;
    if (S.room.error) add('Room: ' + S.room.error);
    else if (st) add(`Room: ${st.blocks} blocks of ${st.kinds} kinds within ${S.room.radius} of the fixture and its seats, from ${(st.prefab || '').split('/').pop()} (${st.ms} ms); dimmed, not selectable; the part in front of the exhibit is cut away` +
      (st.fluids ? `; ${st.fluids} fluid cells` : '') + (st.unresolved.length ? '; not found: ' + st.unresolved.join(', ') : '') + '; set pieces and live water are not drawn');
  }
  if ((S.level === 2 || hasEntry(ex)) && !S.cat.posesRead) add('Poses/core.json: not read by the game yet');
  const t = targetFor(ex);
  if (t.none) add(t.none);
}
function renderViewbar() {
  const cams = document.getElementById('cams');
  const C = [['visitor', 'Visitor', 'V'], ['front', 'Front', '1'], ['side', 'Side', '3'], ['top', 'Top', '7'], ['orbit', 'Orbit', 'O']];
  cams.innerHTML = C.map(([k, n, key]) => `<button data-cam="${k}" class="${S.view === k ? 'on' : ''}">${n}<kbd>${key}</kbd></button>`).join('');
  const ex = S.byId.get(S.sel), t = ex && targetFor(ex);
  const modes = document.getElementById('modes');
  const MM = [['translate', 'Move', 'W'], ['rotate', 'Turn', 'E'], ['scale', 'Scale', 'R']];
  const whyNot = k => (!t ? '' : t.none ? t.none : k === 'rotate' ? (t.reasons?.yaw || t.reasons?.pitch || '') : k === 'scale' ? (t.reasons?.scale || '') : (t.reasons?.position || ''));
  const escA = s => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
  modes.innerHTML = MM.map(([k, n, key]) => `<button data-mode="${k}" class="${S.mode === k && t && modeAllowed(ex, t, k) ? 'on' : ''}" ${t && modeAllowed(ex, t, k) ? '' : `disabled title="${escA(whyNot(k))}"`}>${n}<kbd>${key}</kbd></button>`).join('');
  const fm = v => (v ? (Math.abs(v * 64 - Math.round(v * 64)) < 1e-9 ? '1/' + Math.round(1 / v) : v) : 'off');
  const rb = document.getElementById('roombtn'), rr = document.getElementById('roomrad');
  if (rb && ex) {
    const on = roomOn(ex), st = S.room.stats;
    rb.className = on ? 'on' : '';
    rb.innerHTML = 'Room' + (on && st ? `<span class="count">${st.blocks}</span>` : '') + '<kbd>G</kbd>';
    rr.value = String(S.room.radius); rr.disabled = !on;
  }
  document.getElementById('snapbtn').innerHTML = `Snap ${S.snap.on ? fm(S.snap.move) + ' · ' + (S.snap.turn ? S.snap.turn + '°' : 'off') + ' · ' + (S.snap.scale || 'off') : 'off'}<kbd>X</kbd>`;
}

// ---- save -------------------------------------------------------------------------------------------------------------
function buildSaveBody(dryRun) {
  const base = {}, changes = [];
  const coreFile = (S.cat.poses?.files || []).find(f => f.file === M.POSES_FILE);
  for (const key of pendingKeys()) {
    const [t, kind, rest] = key.split('|');
    if (t === 'entry') {
      base[M.POSES_FILE] = coreFile ? coreFile.sha256 : null;
      const v = getStore(key);
      const ex = S.exhibits.find(e => e.kind === kind && seat0Of(e).itemId === rest);
      const seed = ex ? entrySeed(ex) : null;
      if (!v || (seed && eq(v, seed))) changes.push({ level: 2, kind, itemId: rest, remove: true });
      else changes.push({ level: 2, kind, itemId: rest, value: { offset: v.offset, pitch: v.pitch, yaw: v.yaw, roll: v.roll, scale: v.scale } });
    } else {
      base[S.cat.kinds[kind].file] = S.cat.kinds[kind].sha256;
      if (t === 'seat') changes.push({ level: 1, kind, field: 'seat', seat: +rest, value: getStore(key) });
      else if (rest === 'pose') changes.push({ level: 1, kind, field: 'pose', value: getStore(key) });
      else changes.push({ level: 1, kind, field: 'poseByFamily', family: rest.slice('poseByFamily.'.length), value: getStore(key) });
    }
  }
  const body = { base, changes };
  if (dryRun) body.dryRun = true;
  return body;
}
function showDiff(files) {
  return new Promise(resolve => {
    const d = document.getElementById('dialog');
    const esc = s => s.replace(/[&<>]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;' }[c]));
    const text = files.map(f => (f.diff || ('(no diff given) ' + f.file))).join('\n');
    d.innerHTML = '<h3>Save: what the writer will change (dry run)</h3><pre>' + esc(text).split('\n').map(l => l.startsWith('+') && !l.startsWith('+++') ? '<span class="add">' + l + '</span>' : l.startsWith('-') && !l.startsWith('---') ? '<span class="del">' + l + '</span>' : l).join('\n') +
      '</pre><div class="act"><button class="btn-plain" id="dlg-no">Cancel</button><button class="btn-save" id="dlg-yes">Write these files</button></div>';
    d.hidden = false;
    const done = v => { d.hidden = true; d.innerHTML = ''; resolve(v); };
    d.querySelector('#dlg-yes').onclick = () => done(true);
    d.querySelector('#dlg-no').onclick = () => done(false);
    S._diffResolve = done;
  });
}
export async function save({ confirm = true } = {}) {
  if (S.drag) return { ok: false, message: 'dragging' };
  const pend = pendingKeys();
  if (!pend.length) return { ok: true, nothing: true };
  const dry = await api('/api/save', buildSaveBody(true));
  if (!dry.ok) { S.saveNote = { bad: true, text: 'save refused: ' + JSON.stringify(dry.json?.errors || dry.json?.conflicts || dry.status) }; renderPanels(); return { ok: false, response: dry.json }; }
  let wrote = !dry.json?.dryRun; // a server without dry runs has already written
  let response = dry.json;
  if (!wrote) {
    const go = confirm ? await showDiff(dry.json.files || []) : true;
    if (!go) return { ok: false, cancelled: true };
    const real = await api('/api/save', buildSaveBody(false));
    if (!real.ok) { S.saveNote = { bad: true, text: 'save refused: ' + JSON.stringify(real.json?.errors || real.json?.conflicts || real.status) }; renderPanels(); return { ok: false, response: real.json }; }
    response = real.json; wrote = true;
  }
  // an entry sent back to its seeds was removed (4.8): it now reads as no entry, so the work copy drops it too
  for (const k of pend) {
    if (!k.startsWith('entry|')) continue;
    const [, kind, item] = k.split('|');
    const v = getStore(k), owner = S.exhibits.find(e => e.kind === kind && seat0Of(e).itemId === item);
    if (v && owner && eq(v, entrySeed(owner))) setStore(k, null);
  }
  // reload: rebuild from what is on disk, and compare with what was sent
  const sent = new Map(pend.map(k => [k, getStore(k)]));
  const c = await api('/api/catalog');
  adoptCatalog(c.json);
  const differs = [];
  for (const [k, v] of sent) { if (!eq(getStore(k, 'saved'), v)) differs.push(k); }
  S.touched = new Set(differs);
  S.lastSave = { time: new Date().toLocaleTimeString(), files: (response.files || []).map(f => f.file) };
  S.saveNote = differs.length ? { bad: true, text: 'saved file reads back differently: ' + differs.join(', ') } : null;
  S.mountKey = null;
  const ex = S.byId.get(S.sel); if (ex) await drawMount(ex);
  refresh();
  return { ok: !differs.length, response, differs, diffs: (dry.json?.files || []).map(f => f.diff || '') };
}
function revert() {
  const pend = pendingKeys(); if (!pend.length) return;
  apply(pend.map(k => ({ key: k, before: getStore(k), after: getStore(k, 'saved') })));
}

// ---- actions handed to the panels -----------------------------------------------------------------------------------
const api_ = {
  select: id => select(id),
  setLevel: l => { S.level = l; const ex = S.byId.get(S.sel); if (ex && !modeAllowed(ex, targetFor(ex), S.mode)) S.mode = ['translate', 'rotate', 'scale'].find(m => modeAllowed(ex, targetFor(ex), m)) || S.mode; refresh(); },
  commitField: (part, idx, value) => {
    const ex = S.byId.get(S.sel); if (!ex) return;
    const t = targetFor(ex); if (t.none) return;
    const st = storedOf(ex, t);
    if (part === 'point') { const p = st.point.slice(); p[idx] = r4(value); apply(writeTarget(ex, t, 'point', p)); }
    else { const pose = { ...st.pose }; pose[idx] = idx === 'scale' ? r4(Math.max(0, value)) : r2(value); apply(writeTarget(ex, t, 'pose', pose)); }
  },
  setSnap: (k, v) => { S.snap[k] = v; persistConfig(); renderPanels(); },
  save: () => save(), revert, isUnsaved, hasEntry, targetFor, storedOf, transformFor, pendingKeys, keysRead, getStore, kindData,
  seat0Of, entryFrom: k => S.entryFrom.get(k), wayGlyph,
};
async function persistConfig() {
  const cfg = { ...S.config, snapMove: S.snap.move, snapTurn: S.snap.turn, snapScale: S.snap.scale, lastExhibit: S.sel, view: S.view,
    roomByKind: { ...S.room.byKind }, roomRadius: S.room.radius };
  S.config = cfg;
  try { await api('/api/config', cfg); } catch { /* config is a convenience */ }
}

// ---- keys -----------------------------------------------------------------------------------------------------------
function bindKeys() {
  window.addEventListener('keydown', e => {
    S.shiftHeld = e.shiftKey;
    const inField = e.target && (e.target.tagName === 'INPUT' || e.target.tagName === 'SELECT');
    if (e.ctrlKey && (e.key === 's' || e.key === 'S')) { e.preventDefault(); save(); return; }
    if (e.ctrlKey && e.key.toLowerCase() === 'f') { e.preventDefault(); document.getElementById('search').focus(); return; }
    if (inField) return;
    if (e.ctrlKey && (e.key === 'z' || e.key === 'Z') && !e.shiftKey) { e.preventDefault(); undo(); return; }
    if (e.ctrlKey && (e.key === 'y' || ((e.key === 'z' || e.key === 'Z') && e.shiftKey))) { e.preventDefault(); redo(); return; }
    if (e.key === 'Escape' && S.drag) { view.gizmo.dragging = false; view.gizmo.axis = null; onDragEnd(true); return; }
    const k = e.key.toLowerCase();
    const camKeys = { v: 'visitor', 1: 'front', 3: 'side', 7: 'top', o: 'orbit' };
    if (e.code === 'Numpad1') return setView('front');
    if (e.code === 'Numpad3') return setView('side');
    if (e.code === 'Numpad7') return setView('top');
    if (camKeys[k]) return setView(camKeys[k]);
    const modeKeys = { w: 'translate', e: 'rotate', r: 'scale' };
    if (modeKeys[k]) { const ex = S.byId.get(S.sel); if (ex && modeAllowed(ex, targetFor(ex), modeKeys[k])) { S.mode = modeKeys[k]; attachGizmo(); renderViewbar(); } return; }
    if (k === 'x') { S.snap.on = !S.snap.on; renderViewbar(); return; }
    if (k === 'g') { toggleRoom(); return; }
    if (k === 'f') return setView(S.view);
    if (e.key === '[' || e.key === ']' || e.key === 'ArrowUp' || e.key === 'ArrowDown') {
      const vis = S.visibleIds || [];
      const i = vis.indexOf(S.sel);
      const j = e.key === '[' || e.key === 'ArrowUp' ? i - 1 : i + 1;
      if (vis[j]) { e.preventDefault(); select(vis[j], { keepView: false }); }
    }
  });
  window.addEventListener('keyup', e => { S.shiftHeld = e.shiftKey; });
  window.addEventListener('beforeunload', e => { if (pendingKeys().length && !Q.get('selftest')) { e.preventDefault(); e.returnValue = ''; } });
  document.getElementById('cams').addEventListener('click', e => { const b = e.target.closest('button[data-cam]'); if (b) setView(b.dataset.cam); });
  document.getElementById('modes').addEventListener('click', e => { const b = e.target.closest('button[data-mode]'); if (b && !b.disabled) { S.mode = b.dataset.mode; attachGizmo(); renderViewbar(); } });
  document.getElementById('snapbtn').addEventListener('click', () => { S.snap.on = !S.snap.on; renderViewbar(); });
  document.getElementById('roombtn').addEventListener('click', () => toggleRoom());
  document.getElementById('roomrad').addEventListener('change', async e => {
    S.room.radius = +e.target.value || 6; persistConfig();
    const ex = S.byId.get(S.sel); if (ex) { await updateRoomContext(ex); renderPanels(); }
  });
}

// ---- solo sheet (G2) --------------------------------------------------------------------------------------------------
async function solo(spec) {
  const [kind, id] = [spec.slice(0, spec.indexOf(':')), spec.slice(spec.indexOf(':') + 1)];
  document.body.classList.add('noui');
  let obj = null;
  if (kind === 'item') {
    const it = await fetchJson('/api/resolve?item=' + encodeURIComponent(id));
    if (it?.model) { const m = await loadModel(it.model, it.texture); obj = m.object; obj.scale.setScalar((it.itemScale || 1) / 64); }
    else if (it?.block?.model) { const m = await loadModel(it.block.model, it.block.texture); obj = m.object; obj.scale.setScalar((it.block.modelScale || 1) / 32); }
  } else if (kind === 'model') {
    const r = await fetchJson('/api/resolve?model=' + encodeURIComponent(id));
    if (r?.model) { const m = await loadModel(r.model, r.texture, r.animations?.Idle); obj = m.object; obj.scale.setScalar((r.scale || 1) / 64); }
  } else if (kind === 'block') {
    let r = await fetchJson('/api/resolve?block=' + encodeURIComponent(id));
    if (!r) { const it = await fetchJson('/api/resolve?item=' + encodeURIComponent(id)); r = it?.block ? { model: it.block.model, texture: it.block.texture, modelScale: it.block.modelScale } : null; }
    if (r?.model) { const m = await loadModel(r.model, r.texture); obj = m.object; obj.scale.setScalar((r.modelScale || 1) / 32); }
  }
  if (!obj) throw new Error('solo: nothing to draw for ' + spec);
  const info = await view.renderSheet(obj);
  stateEl.dataset.numbers = JSON.stringify({ solo: spec, ...info });
}

// ---- self-test (design 7, G3) -----------------------------------------------------------------------------------------
function drive(mode, mutate) {
  S.mode = mode; attachGizmo();
  const n = S.nodes.get(S.sel);
  view.gizmo.dispatchEvent({ type: 'dragging-changed', value: true });
  view.gizmo.dispatchEvent({ type: 'mouseDown', mode });
  mutate(n.outer);
  n.outer.updateMatrixWorld(true);
  view.gizmo.dispatchEvent({ type: 'objectChange' });
  view.gizmo.dispatchEvent({ type: 'mouseUp', mode });
  view.gizmo.dispatchEvent({ type: 'dragging-changed', value: false });
}
async function selftest(name) {
  S.snap.on = true; S.snap.move = 1 / 32; S.snap.turn = 15; S.snap.scale = 0.05;
  const ex = S.byId.get(S.sel);
  const lines = [];
  const fail = r => { throw new Error(r); };
  if (name === 'kind-move-turn') {
    S.level = 1; refresh();
    const t = targetFor(ex);
    const before = storedOf(ex, t);
    drive('translate', o => { o.position.z += 1 / 32; });
    drive('rotate', o => { o.quaternion.premultiply(new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(0, 1, 0), 15 * Math.PI / 180)); });
    const expPoint = r4(snapTo(before.point[2] + 1 / 32, 1 / 32)), expYaw = r2(snapTo(before.pose.yaw + 15, 15));
    // through the person's route: the dry-run diff dialog, then its "Write these files" button
    const pending = save({ confirm: true });
    const dlg = document.getElementById('dialog');
    for (let i = 0; i < 200 && dlg.hidden; i++) await new Promise(r => setTimeout(r, 25));
    if (dlg.hidden) fail('the diff dialog did not open');
    const diffText = dlg.querySelector('pre').textContent;
    const plus = diffText.split('\n').filter(l => /^\+\s/.test(l)).map(l => l.trim()).join(' ');
    lines.push('dialog diff: ' + plus);
    dlg.querySelector('#dlg-yes').click();
    const res = await pending;
    if (!res.ok) fail('save: ' + JSON.stringify(res.response || res));
    const after = storedOf(ex, targetFor(ex), 'saved');
    lines.push(`move: ${t.file} ${t.pointPath}[2] ${before.point[2]} -> ${after.point[2]} (expected ${expPoint})`);
    lines.push(`turn: ${t.file} ${t.path}.yaw ${before.pose.yaw} -> ${after.pose.yaw} (expected ${expYaw})`);
    if (Math.abs(after.point[2] - expPoint) > 1e-9 || Math.abs(after.pose.yaw - expYaw) > 1e-9) fail(lines.join(' | '));
    lines.push('written: ' + S.lastSave.files.join(', ') + '; reloaded from disk and equal');
  } else if (name === 'item-tilt-scale') {
    S.level = 2; refresh();
    const t = targetFor(ex);
    if (t.none || t.level !== 2) fail('no Level 2 target');
    const seed = storedOf(ex, t);
    const inherited = transformFor(ex, 'work', true, true)?.scale || 1; // what the scale handle starts from
    api_.commitField('pose', 'roll', 12.5);
    S.mode = 'scale';
    drive('scale', o => { o.scale.setScalar(1.2); });
    const res = await save({ confirm: false });
    if (!res.ok) fail('save: ' + JSON.stringify(res.response || res));
    const e = getStore(t.entryKey, 'saved');
    // the drag multiplies what is shown (the inherited scale), then the 0.05 snap applies: 0.28 x 1.2 -> 0.35
    const inh = seed.pose.scale || inherited, expScale = r2(snapTo(inh * 1.2, 0.05));
    lines.push(`turn: Poses/core.json ${ex.kind}/${seat0Of(ex).itemId} roll 0 -> ${e?.roll} (expected 12.5)`);
    lines.push(`scale: Poses/core.json ${ex.kind}/${seat0Of(ex).itemId} scale 0 -> ${e?.scale} (expected ${expScale}, inherited ${inh} x 1.2, snapped 0.05)`);
    lines.push(`entry: ${JSON.stringify(e)} (seeded yaw ${seed.pose.yaw}, pitch ${seed.pose.pitch}, offset [0,0,0])`);
    if (!e || e.roll !== 12.5 || Math.abs(e.scale - expScale) > 1e-9 || e.yaw !== seed.pose.yaw) fail(lines.join(' | '));
  } else if (name === 'undo') {
    S.level = 1; refresh();
    const sha0 = S.cat.kinds[ex.kind].sha256;
    drive('translate', o => { o.position.z += 1 / 32; });
    const p1 = pendingKeys().length;
    undo();
    const p2 = pendingKeys().length;
    const res = await save({ confirm: false });
    const sha1 = S.cat.kinds[ex.kind].sha256;
    lines.push(`undo: pending ${p1} -> ${p2} after Ctrl+Z; save ${res.nothing ? 'had nothing to write' : 'wrote ' + JSON.stringify(res.response?.files)}; ${S.cat.kinds[ex.kind].file} sha256 ${sha0 === sha1 ? 'unchanged' : 'CHANGED'}`);
    if (!(p1 === 1 && p2 === 0 && res.nothing && sha0 === sha1)) fail(lines[0]);
  } else if (name === 'block-drag') {
    // the first thing done to a flower: drag a still-real block at This item (no entry yet), move then turn
    S.level = 2; refresh();
    const t = targetFor(ex);
    if (ex.effWay !== 'block' || t.none || t.level !== 2) fail('not a block seat with a This item target: ' + ex.effWay);
    if (hasEntry(ex)) fail('the block already has an entry');
    // turn first: that drag starts from the real block (node unturned) and must add the turn to the seeded numbers
    drive('rotate', o => { o.quaternion.premultiply(new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(0, 1, 0), 15 * Math.PI / 180)); });
    drive('translate', o => { o.position.z += 1 / 32; });
    const tf = transformFor(ex);
    const res = await save({ confirm: false });
    if (!res.ok) fail('save: ' + JSON.stringify(res.response || res));
    const e = getStore(t.entryKey, 'saved');
    lines.push(`entry ${ex.kind}/${ex.itemId}: ${JSON.stringify(e)} (expected offset [0,0,0.0313], yaw 15, pitch 0, roll 0, scale 0)`);
    lines.push(`drawn as a posed block: ${!!tf?.posedBlock}, yaw ${tf?.rotDeg?.yaw} (seat 180 + 15)`);
    if (!e || Math.abs(e.offset[2] - 0.0313) > 1e-9 || e.offset[0] || e.offset[1] || e.yaw !== 15 || e.pitch || e.roll || e.scale || !tf?.posedBlock || tf.rotDeg.yaw !== 195) fail(lines.join(' | '));
  } else if (name === 'living-scale') {
    // m2-scale: a habitat resident at This item: Move and Turn are off, the scale handle halves it, the save writes a
    // scale-only entry keyed by the hatch or gate, and a scale typed back to 0 removes the entry
    S.level = 2; refresh();
    const t = targetFor(ex);
    if (ex.effWay !== 'habitat' || t.none || t.level !== 2) fail('not a habitat resident with a This item target: ' + ex.effWay);
    if (modeAllowed(ex, t, 'translate') || modeAllowed(ex, t, 'rotate') || !modeAllowed(ex, t, 'scale')) fail('handles: move/turn must be off, scale on');
    const btns = [...document.querySelectorAll('#modes button')].map(b => b.dataset.mode + (b.disabled ? ':off(' + b.title + ')' : ':on')).join(', ');
    lines.push('mode buttons: ' + btns);
    const inh = ex.livingScale || 1;
    S.mode = 'scale';
    drive('scale', o => { o.scale.setScalar(0.5); });
    const res = await save({ confirm: false });
    if (!res.ok) fail('save: ' + JSON.stringify(res.response || res));
    const e = getStore(t.entryKey, 'saved');
    const exp = r2(snapTo(inh * 0.5, 0.05));
    lines.push(`scale: Poses/core.json ${ex.kind}/${ex.itemId} -> ${JSON.stringify(e)} (expected scale ${exp} = ${inh} x 0.5, offset [0,0,0], angles 0); drawn at ${ex.livingScale}`);
    if (!e || Math.abs(e.scale - exp) > 1e-9 || e.offset.some(v => v) || e.yaw || e.pitch || e.roll || Math.abs(ex.livingScale - exp) > 1e-9) fail(lines.join(' | '));
    api_.commitField('pose', 'scale', 0);
    const res2 = await save({ confirm: false });
    if (!res2.ok) fail('save back: ' + JSON.stringify(res2.response || res2));
    const gone = getStore(t.entryKey, 'saved');
    lines.push(`scale typed back to 0: entry ${gone ? 'KEPT ' + JSON.stringify(gone) : 'removed on save'}; drawn at ${ex.livingScale} (the fit ${ex.fitScale})`);
    if (gone || Math.abs(ex.livingScale - ex.fitScale) > 1e-9) fail(lines.join(' | '));
  } else if (name === 'room-toggle') {
    // the person's route: the radius list, then G (toggleRoom); both remembered in the tool's config
    const until = async (ok, what) => { for (let i = 0; i < 200; i++) { if (await ok()) return; await new Promise(r => setTimeout(r, 25)); } fail('timed out: ' + what); };
    if (!roomOn(ex) || !S.room.stats) fail('room not on for ' + ex.id);
    const n6 = S.room.stats.blocks;
    const rr = document.getElementById('roomrad');
    rr.value = '3'; rr.dispatchEvent(new Event('change'));
    await until(() => S.room.stats && S.room.radius === 3 && S.room.stats.blocks !== n6, 'radius 3 rebuild');
    const n3 = S.room.stats.blocks;
    const cam = view.persp.position.toArray().join(',');
    await toggleRoom();
    const kids = view.context.children.length, camAfter = view.persp.position.toArray().join(',');
    await until(async () => { const c = (await api('/api/config')).json || {}; return c.roomByKind && c.roomByKind[ex.kind] === false && c.roomRadius === 3; }, 'config write');
    lines.push(`radius 6 -> 3: ${n6} -> ${n3} blocks; G: context groups ${kids}, camera ${cam === camAfter ? 'kept' : 'MOVED'}; config roomByKind.${ex.kind} = false, roomRadius = 3`);
    if (!(n3 < n6 && kids === 0 && cam === camAfter)) fail(lines.join(' | '));
  } else if (name === 'draw-all') {
    // every row draws something: its fixture (or state block) and, unless the way has none, its exhibit; no grey
    // placeholder box. Counts per way, and the rows that fail.
    const tri = o => { let n = 0; o.traverse(m => { if (m.isMesh && m.geometry) { const g = m.geometry; n += (g.index ? g.index.count : g.attributes.position.count) / 3; } }); return n; };
    const isPh = o => { let p = false; o.traverse(m => { if (m.isMesh && m.material && m.material.wireframe) p = true; }); return p; };
    const per = {}, bad = [];
    let glassRows = 0, roomRows = 0, roomMax = 0;
    for (const e of S.exhibits) {
      await select(e.id, { noScroll: true });
      const fx = tri(view.fixture), exT = tri(view.exhibits);
      let glass = false; view.fixture.traverse(m => { if (m.userData && m.userData.glass) glass = true; });
      if (glass) glassRows++;
      const w = e.effWay + (e.effWay === 'block' && transformFor(e)?.posedBlock ? '(posed)' : '');
      per[w] = (per[w] || 0) + 1;
      const needsExhibit = e.effWay !== 'stage';
      if (!fx) bad.push(e.id + ': no fixture');
      if (needsExhibit && !exT) bad.push(e.id + ': no exhibit drawn');
      if (isPh(view.exhibits) || isPh(view.fixture)) bad.push(e.id + ': placeholder');
      if (e.effWay === 'stage' && e.anchorState && e.anchorState.missing) bad.push(e.id + ': state block ' + e.anchorState.block + ' not found');
      if (e.effWay === 'figure' && (e.armour || []).some(p => !p.drawn)) bad.push(e.id + ': armour piece not drawn');
      if (roomOn(e)) {
        const st = S.room.stats;
        if (!st || !st.blocks) bad.push(e.id + ': room context empty' + (S.room.error ? ' (' + S.room.error + ')' : ''));
        else { roomRows++; roomMax = Math.max(roomMax, st.ms); if (st.unresolved.length) bad.push(e.id + ': room blocks not found ' + st.unresolved.join(',')); }
      }
    }
    lines.push('rows ' + S.exhibits.length + ' ' + JSON.stringify(per) + '; rows whose fixture has glass: ' + glassRows + '; rows with the room drawn: ' + roomRows + ' (slowest build ' + roomMax + ' ms)');
    if (bad.length) fail(lines[0] + ' | ' + bad.slice(0, 30).join(' | ') + (bad.length > 30 ? ' | ...' + bad.length : ''));
  } else fail('unknown self-test ' + name);
  stateEl.dataset.selftest = name + ' pass: ' + lines.join(' | ');
  console.log('selftest ' + stateEl.dataset.selftest);
  writeState();
}

// ---- start ------------------------------------------------------------------------------------------------------------
async function main() {
  document.getElementById('title-host').textContent = location.host;
  if (Q.get('ui') === '0') document.body.classList.add('noui');
  view = new View(document.getElementById('view'));
  view.gizmo.addEventListener('mouseDown', onDragStart);
  view.gizmo.addEventListener('objectChange', onObjectChange);
  view.gizmo.addEventListener('mouseUp', () => onDragEnd(false));
  if (!Q.get('solo')) heartbeat(); // at once: after a reload's bye beacon the server waits only 5 s for a heartbeat
  if (Q.get('solo')) { await solo(Q.get('solo')); setStatus('ready'); return; }
  await loadAll();
  bindKeys();
  // icons and facts for the list are fetched as rows are drawn; facts for the selected mount are fetched on draw
  if (Q.get('level') === 'item') S.level = 2;
  const want = Q.get('exhibit') || S.config.lastExhibit;
  const first = (want && S.byId.get(want)) ? want : firstExhibit();
  S.view = Q.get('view') || 'visitor';
  const qm = { move: 'translate', turn: 'rotate', scale: 'scale' }[Q.get('mode')];
  if (qm) S.mode = qm;
  await select(first);
  await frames(3);
  if (Q.get('selftest')) {
    try { await selftest(Q.get('selftest')); await frames(3); setStatus('selftest pass'); }
    catch (e) { stateEl.dataset.selftest = Q.get('selftest') + ' fail: ' + e.message; console.log('selftest fail: ' + e.message); setStatus('selftest fail: ' + e.message.slice(0, 200)); }
    return;
  }
  setStatus('ready');
}
// The last draw is done synchronously before the marker is set (requestAnimationFrame may never fire in a hidden or
// headless page, which left the title at "loading" in the first runs).
function frames() { view?.drawNow(); return new Promise(res => setTimeout(res, 30)); }
function heartbeat() {
  const beat = () => api('/api/heartbeat', {}).catch(() => {});
  beat();
  setInterval(beat, 2000);
  window.addEventListener('pagehide', () => { try { navigator.sendBeacon('/api/bye', ''); } catch { /* ignore */ } });
}
main().catch(e => { console.error(e); setStatus('error: ' + (e && e.message || e)); });
window.__exhibitEditor = { S, save, select: id => select(id), setView, undo, redo };
