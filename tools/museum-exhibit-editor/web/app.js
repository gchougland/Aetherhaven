// Wiring: data, the core loop (pick, see, change, save, reload), address parameters and the self-test (design 2, 7).
import * as THREE from 'three';
import * as M from './museum_math.js';
import { View } from './scene.js';
import { loadModel, fetchJson, cubeObject, toObject, buildSurfaces, loadTexture, assetUrl } from './model.js';
import { renderList, renderInspector, renderStatus, wayGlyph } from './panels.js';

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
export function transformFor(ex, which = 'work', withEntry = true) {
  if (!['item', 'posed', 'specimen', 'figure', 'block', 'stage'].includes(ex.effWay)) return null;
  try { return M.transformOf(ex.effWay, ctxOf(ex, which, withEntry), factsOf(ex.itemId)); } catch { return null; }
}
function seatIndex(ex) {
  const pts = M.seatPoints(kindData(ex.kind));
  return Math.min(ex.way === 'figure' ? 0 : ex.seat, pts.length - 1);
}
/** The store keys an exhibit reads (for unsaved marks and "also moves"). */
function keysRead(ex) {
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
  if (ex.slot && ex.slot.scale > 0 && t.fields.scale) { t.fields.scale = false; t.reasons.scale = 'set by the room file ' + ex.room + '.json, slot line ' + ex.mount + '; the room file wins over both levels'; t.scaleLocked = true; }
  return t;
}
/** Seeds of a new Level 2 entry (4.8). */
function entrySeed(ex) {
  const k = kindData(ex.kind) || {};
  let p = { pitch: 0, yaw: 0, roll: 0 };
  if (ex.effWay === 'posed') { const f = M.poseFor(k, M.familyOf(ex.itemId)); p = { pitch: f.pitch, yaw: f.yaw, roll: f.roll }; }
  else if (ex.effWay === 'specimen') { const f = M.poseFor(k, null); p = { pitch: 0, yaw: f.yaw, roll: 0 }; }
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
  const roomOrder = new Map(S.cat.rooms.map((r, i) => [r.id, i]));
  S.exhibits = S.cat.exhibits.map((e, i) => ({ ...e, order: i, effWay: e.dump?.way || e.way })).sort((a, b) => (a.room < b.room ? -1 : a.room > b.room ? 1 : a.order - b.order));
  void roomOrder;
  S.byId = new Map(S.exhibits.map(e => [e.id, e]));
  S.roomFloor = new Map();
  for (const r of S.cat.rooms) { let f = Infinity; for (const l of r.slots || []) if (Array.isArray(l.cell)) f = Math.min(f, Math.floor(l.cell[1])); S.roomFloor.set(r.id, Number.isFinite(f) ? f : 0); }
  S.roomName = new Map(S.cat.rooms.map(r => [r.id, r.wingName || r.wing]));
  S.mountPose = new Map();
  for (const r of S.cat.rooms) for (const l of r.slots || []) if (l.mount && l.pose && !S.mountPose.has(r.id + '/' + l.mount)) S.mountPose.set(r.id + '/' + l.mount, l.pose);
  await applyWayRule();
}
// MuseumDisplayService.wayOf (java:427-440), applied when no seat dump gives the way: a posed seat whose item has no
// Model+Texture of its own stands as its block (the exhibit's showBlock, else the item's block) when one exists, else
// as its item; a block seat with no block is shown as its item. The 9 festival trophies are posed block items.
async function applyWayRule() {
  const need = S.exhibits.filter(e => !e.dump?.way && e.itemId && (e.way === 'posed' || e.way === 'block'));
  const ids = new Set();
  for (const e of need) { ids.add(e.itemId); if (e.showBlock) ids.add(e.showBlock); }
  await Promise.all([...ids].map(id => resolveItem(id).catch(() => null)));
  for (const e of need) {
    const it = S.facts.get(e.itemId);
    if (e.way === 'posed' && it && it.model && it.texture) continue;
    const b = e.showBlock ? S.facts.get(e.showBlock) : it;
    const way = b && b.block ? 'block' : 'item';
    if (way !== e.effWay) { e.effWay = way; e.wayFrom = e.way; }
  }
}
async function resolveItem(id) {
  if (!S.facts.has(id)) S.facts.set(id, await fetchJson('/api/resolve?item=' + encodeURIComponent(id)));
  return S.facts.get(id);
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
    if (r && r.model) { const m = await loadModel(r.model, r.texture, r.animations?.Idle); if (m) return { object: m.object, unit: 'model' }; }
    return { object: placeholder(), unit: 'model' };
  }
  if (way === 'figure') {
    const pose = S.mountPose.get(ex.room + '/' + ex.mount);
    let r = pose ? await fetchJson('/api/resolve?model=' + encodeURIComponent('Aetherhaven_Museum_Figure_' + pose)) : null;
    if (!r || !r.model) r = await fetchJson('/api/resolve?model=Aetherhaven_Museum_Figure_Rest');
    if (r && r.model) { const m = await loadModel(r.model, r.texture, r.animations?.Idle); if (m) return { object: m.object, unit: 'model' }; }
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
      if (pb.block.model) { const m = await loadModel(pb.block.model, pb.block.texture); if (m) return { object: m.object, unit: 'block', blockScale: pb.block.modelScale || 1 }; }
      return { object: await cubeObject(pb.block.faces, 32), unit: 'block', blockScale: 1 };
    }
    // no block model from the resolver: draw the item's own model at block size, and say so
    if (it && it.model) { const m = await loadModel(it.model, it.texture); if (m) { ex.blockFromItem = true; return { object: m.object, unit: 'block', blockScale: 1 }; } }
    return { object: placeholder(), unit: 'block' };
  }
  return null;
}
function placeholder() {
  const g = new THREE.Group();
  const m = new THREE.Mesh(new THREE.BoxGeometry(16, 16, 16), new THREE.MeshBasicMaterial({ color: 0x777b82, wireframe: true }));
  m.position.y = 8; g.add(m); return g;
}
function stageBlockOf(ex) {
  const k = kindData(ex.kind) || {};
  return (k.statesByItem && k.statesByItem[ex.itemId]) || (k.states && (k.states.full || k.states.filled || k.states.complete || Object.values(k.states).find(v => v !== k.block))) || null;
}
async function drawMount(ex) {
  const key = ex.room + '/' + ex.mount;
  if (S.mountKey === key) { placeAll(); return; }
  S.mountKey = key;
  const gen = ++S.drawGen; // a newer selection abandons this build after any await
  const stale = () => gen !== S.drawGen;
  view.clear();
  S.nodes.clear();
  const kd = S.cat.kinds[ex.kind];
  const k = kindData(ex.kind) || {};
  view.addGrid(k.cells || [[0, 0, 0]]);
  // the fixture model (a stage exhibit swaps in its state block)
  let fx = kd?.fixture;
  if (ex.effWay === 'stage') { const b = stageBlockOf(ex); if (b) { const r = await fetchJson('/api/resolve?block=' + encodeURIComponent(b)); if (stale()) return; if (r && r.model) fx = { model: r.model, texture: r.texture, modelScale: r.modelScale }; } }
  if (fx && fx.model) {
    const m = await loadModel(fx.model, fx.texture);
    if (stale()) return;
    if (m) { m.object.scale.setScalar((fx.modelScale || 1) / 32); view.fixture.add(m.object); }
  }
  for (const e of mountOf(ex)) {
    if (e.effWay === 'stage') continue;
    const d = await buildDrawable(e);
    if (stale()) return;
    if (!d) continue;
    const node = view.makeExhibitNode(d.object);
    S.nodes.set(e.id, { ...node, d });
  }
  placeAll();
}
function setOpacity(obj, o) {
  obj.traverse(n => { if (n.material) for (const m of [].concat(n.material)) { m.opacity = o; m.transparent = o < 1; m.depthWrite = o >= 1; m.needsUpdate = true; } });
}
function placeAll() {
  for (const [id, n] of S.nodes) {
    const ex = S.byId.get(id);
    const t = transformFor(ex);
    if (!t) continue;
    if (ex.effWay === 'block') {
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
    setOpacity(n.outer, id === S.sel ? 1 : 0.6);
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
  if (!n || !t || t.none || !modeAllowed(ex, t, S.mode) || ex.effWay === 'block') { view.gizmo.detach(); return; }
  if (view.gizmo.object !== n.outer) view.gizmo.attach(n.outer);
  view.setGizmoMode(S.mode, ringsFor(ex, t));
}
function snapOn(ev) { return S.snap.on && !(ev && ev.shiftKey) && !S.shiftHeld; }
function onDragStart() {
  const ex = S.byId.get(S.sel); if (!ex) return;
  const t = targetFor(ex); const n = S.nodes.get(ex.id); if (!n || t.none) return;
  const tf = transformFor(ex);
  S.drag = { exId: ex.id, t, stored: clone(storedOf(ex, t)), pos0: n.outer.position.clone(), seatYaw: tf.seatYaw, scale0: tf.scale, changes: null, mode: S.mode };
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
    const q = n.outer.quaternion;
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
  if (changedMount && !opts.keepView) setView(S.view === 'orbit' ? 'orbit' : S.view);
  else if (!opts.keepView) setView(S.view);
  refresh();
  if (!opts.noScroll) document.querySelector('.row.sel')?.scrollIntoView({ block: 'nearest' });
}
function selectedSeatPoint() {
  const ex = S.byId.get(S.sel); const t = ex && transformFor(ex);
  if (!t) return [0, 0.5, 0];
  return t.pos || [t.cell[0], t.cell[1] + 0.5, t.cell[2]];
}
function setView(name) {
  S.view = name;
  const ex = S.byId.get(S.sel); if (!ex) return;
  const target = selectedSeatPoint();
  const objs = [view.fixture, view.exhibits];
  const b = view.boundsOf(objs);
  if (name === 'visitor') view.setVisitor((S.roomFloor.get(ex.room) ?? ex.cell[1]) - ex.cell[1], target);
  else if (name === 'orbit') view.setOrbit(target, b);
  else view.setOrtho(name, b);
  renderViewbar();
}
function refresh() {
  placeAllCheap();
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
  stateEl.dataset.numbers = JSON.stringify({ target: t.none ? null : { level: t.level, file: t.file, path: t.path, point: t.pointKey || t.entryKey },
    point: st?.point ?? null, pose: st?.pose ?? null, world: tf ? { pos: tf.pos, rotDeg: tf.rotDeg, scale: tf.scale, scaleSent: tf.scaleSent } : null,
    axes, pending: pendingKeys().length });
}

// ---- badges and view bar ----------------------------------------------------------------------------------------------
function renderBadges() {
  const el = document.getElementById('badges'); el.innerHTML = '';
  const ex = S.byId.get(S.sel); if (!ex) return;
  const f = S.facts.get(ex.itemId) || {};
  const add = s => { const d = document.createElement('div'); d.className = 'badge'; d.textContent = s; el.appendChild(d); };
  if (ex.effWay === 'posed' && !ex.unconfirmed) add('Posed: drawn as the item\'s model (the client may draw the dropped item instead; not yet seen)');
  if (ex.effWay === 'posed') add('Pitch and roll: sent, not yet seen in the client');
  if (ex.wayFrom) add(`planned ${ex.wayFrom}, shown as its ${ex.effWay}: ${ex.effWay === 'block' ? 'no model of its own' : 'no block to place'} (the server's rule)`);
  if (ex.unconfirmed) add('way unconfirmed: no model and texture found, drawn as the item way');
  if ((ex.effWay === 'item' || ex.unconfirmed) && f.droppedAnimation) add('moves in game (dropped-item animation); drawn still');
  if (ex.effWay === 'specimen') add('Idle frame 0; plays Idle in game');
  if (ex.blockFromItem) add('no block model resolved: drawn from the item\'s own model at 32 units a block (inferred)');
  if (ex.effWay === 'block' && ex.showBlock && ex.showBlock !== ex.itemId) add('placed block: ' + ex.showBlock);
  if (ex.blockCubeMissing) add('the block\'s stone cube is not drawn, only its model (cube faces not resolved)');
  if (ex.effWay === 'figure') add('Idle (pose clip) frame 0; armour not drawn: ' + mountOf(ex).map(e => e.itemId).join(', '));
  if (ex.kind === 'shield_boss' && ex.effWay === 'posed') add('check in game: by these rules its face is toward the wall');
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
  modes.innerHTML = MM.map(([k, n, key]) => `<button data-mode="${k}" class="${S.mode === k && t && modeAllowed(ex, t, k) ? 'on' : ''}" ${t && modeAllowed(ex, t, k) ? '' : 'disabled'}>${n}<kbd>${key}</kbd></button>`).join('');
  const fm = v => (v ? (Math.abs(v * 64 - Math.round(v * 64)) < 1e-9 ? '1/' + Math.round(1 / v) : v) : 'off');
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
  const cfg = { ...S.config, snapMove: S.snap.move, snapTurn: S.snap.turn, snapScale: S.snap.scale, lastExhibit: S.sel, view: S.view };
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
    api_.commitField('pose', 'roll', 12.5);
    S.mode = 'scale';
    drive('scale', o => { o.scale.setScalar(1.2); });
    const res = await save({ confirm: false });
    if (!res.ok) fail('save: ' + JSON.stringify(res.response || res));
    const e = getStore(t.entryKey, 'saved');
    // the drag multiplies what is shown (the inherited scale), then the 0.05 snap applies: 0.28 x 1.2 -> 0.35
    const inh = seed.pose.scale || M.poseFor(kindData(ex.kind) || {}, M.familyOf(ex.itemId))?.scale || 1, expScale = r2(snapTo(inh * 1.2, 0.05));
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
  const first = (want && S.byId.get(want)) ? want : S.exhibits[0]?.id;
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
