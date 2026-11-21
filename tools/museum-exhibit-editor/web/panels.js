// The list, the inspector and the status bar (design 2.1, 2.4, 2.8).
import * as M from './museum_math.js';

const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const SW = 'fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"';
const GLYPHS = {
  posed: `<svg viewBox="0 0 12 12" ${SW}><path d="M6 1v6a2 2 0 1 1-2 2"/></svg>`,
  item: `<svg viewBox="0 0 12 12" ${SW}><path d="M6 1l4 5-4 5-4-5z"/></svg>`,
  specimen: `<svg viewBox="0 0 12 12" ${SW}><path d="M1 6c2-3 6-3 8 0-2 3-6 3-8 0zM9 6l2-2v4z"/></svg>`,
  figure: `<svg viewBox="0 0 12 12" ${SW}><circle cx="6" cy="3.5" r="2"/><path d="M2 11c0-3 2-4.5 4-4.5s4 1.5 4 4.5"/></svg>`,
  block: `<svg viewBox="0 0 12 12" ${SW}><path d="M6 1l5 2.5v5L6 11 1 8.5v-5zM1 3.5L6 6l5-2.5M6 6v5"/></svg>`,
  stage: `<svg viewBox="0 0 12 12" ${SW}><rect x="1.5" y="1.5" width="9" height="9"/><rect x="4" y="4" width="4" height="4"/></svg>`,
  habitat: `<svg viewBox="0 0 12 12" ${SW}><path d="M1 4c2-2 3 2 5 0s3 2 5 0M1 8c2-2 3 2 5 0s3 2 5 0"/></svg>`,
};
export const wayGlyph = w => GLYPHS[w] || GLYPHS.block;
const fixed = (v, d) => { const s = Number(v).toFixed(d); return /^-0\.?0*$/.test(s) ? s.slice(1) : s; };
const iconHtml = (ex, cls = 'ico') => (ex.icon ? `<img class="${cls}" src="${esc(ex.icon)}" alt="" loading="lazy">` : `<span class="${cls} ph">${esc((ex.kind || '?')[0].toUpperCase())}</span>`);
const kindName = k => k.replace(/_/g, ' ').replace(/\b\w/g, c => c.toUpperCase());

// ---- list ---------------------------------------------------------------------------------------------------------------
let listBound = false;
export function renderList(S, A) {
  const rows = document.getElementById('rows');
  const chips = document.getElementById('chips');
  if (!listBound) {
    listBound = true;
    document.getElementById('search').addEventListener('input', e => { S.filter.q = e.target.value; renderList(S, A); });
    chips.addEventListener('click', e => { const b = e.target.closest('.chip'); if (!b) return; const w = b.dataset.way; if (S.filter.ways.has(w)) S.filter.ways.delete(w); else S.filter.ways.add(w); renderList(S, A); });
    rows.addEventListener('click', e => { const r = e.target.closest('.row'); if (r) A.select(r.dataset.id); });
  }
  chips.innerHTML = [['posed', 'posed'], ['item', 'item'], ['specimen', 'specimen'], ['figure', 'figure'], ['none', 'no handle']]
    .map(([k, n]) => `<button class="chip ${S.filter.ways.has(k) ? 'on' : ''}" data-way="${k}">${n}</button>`).join('');
  const q = S.filter.q.trim().toLowerCase();
  const pend = A.pendingKeys();
  const groups = new Map();
  for (const ex of S.exhibits) {
    const wayKey = ['posed', 'item', 'specimen', 'figure'].includes(ex.effWay) ? ex.effWay : 'none';
    if (!S.filter.ways.has(wayKey)) continue;
    if (q && ![ex.name, ex.itemId, ex.kind, ex.room, ex.mount].some(s => String(s).toLowerCase().includes(q))) continue;
    if (!groups.has(ex.room)) groups.set(ex.room, []);
    groups.get(ex.room).push(ex);
  }
  const vis = [];
  let html = '';
  for (const [room, list] of groups) {
    html += `<div class="room-h"><span>${esc(S.roomName.get(room) || '')} · ${esc(room)}</span><span>${list.length}</span></div>`;
    for (const ex of list) {
      vis.push(ex.id);
      const unsaved = A.isUnsaved(ex, pend), l2 = A.hasEntry(ex) && !S.cat.posesRead;
      const sub = ex.effWay === 'habitat' ? `${esc(String(ex.habitat?.id || '').replace(/_/g, ' '))} habitat · ${esc(ex.kind)}` : `${esc(ex.kind)}${ex.effWay === 'figure' || ex.seat ? ' · seat ' + ex.seat : ''}${ex.spare ? ' · spare seat' : ''}`;
      html += `<div class="row ${ex.id === S.sel ? 'sel' : ''}" data-id="${esc(ex.id)}">${iconHtml(ex)}<div class="nm">${esc(ex.name)}<small>${sub}</small></div>` +
        `<span class="way">${wayGlyph(ex.effWay)}${esc(ex.effWay)}</span><span class="dot ${unsaved ? 'unsaved' : l2 ? 'l2' : ''}" title="${unsaved ? 'unsaved' : l2 ? 'not read by the game yet' : ''}"></span></div>`;
    }
  }
  rows.innerHTML = html || '<div class="row">No exhibit matches.</div>';
  S.visibleIds = vis;
  const lines = S.exhibits.filter(e => e.effWay !== 'habitat' && !e.spare).length;
  const residents = S.exhibits.filter(e => e.effWay === 'habitat').length;
  const spare = S.exhibits.filter(e => e.spare).length;
  document.getElementById('list-foot').textContent = `${lines} slot lines · ${residents} habitat residents in ${(S.cat.habitats || []).length} habitats (placed by the game) · ` +
    (S.session?.seatDump ? `${spare} exhibits on spare seats, from the seat dump` : 'exhibits on spare seats appear when a seat dump is loaded (--seat-dump)');
}

// ---- inspector ---------------------------------------------------------------------------------------------------------------
let insBound = false;
export function renderInspector(S, A) {
  const el = document.getElementById('inspector');
  const ex = S.byId.get(S.sel);
  if (!ex) { el.innerHTML = ''; return; }
  if (!insBound) { insBound = true; bindInspector(el, S, A); }
  const t = A.targetFor(ex);
  const t1 = A.targetFor(ex, 1), t2 = A.targetFor(ex, 2);
  const st = t.none ? null : A.storedOf(ex, t), saved = t.none ? null : A.storedOf(ex, t, 'saved');
  const tf = A.transformFor(ex);
  const k = A.kindData(ex.kind) || {};
  const pend = A.pendingKeys();
  let h = `<div class="ins-head">${ex.icon ? `<img src="${esc(ex.icon)}" alt="">` : `<span class="ph"></span>`}<div><h2>${esc(ex.name)}</h2>` +
    `<div class="sub">${esc(ex.itemId)}${ex.family ? ' · family ' + esc(ex.family) : ''}</div><div class="loc">${esc(kindName(ex.kind))} · ${esc(ex.room)} / ${esc(ex.mount)} · seat ${ex.seat} · <span class="way">${wayGlyph(ex.effWay)}${esc(ex.effWay)}</span></div></div></div>`;
  // save to
  h += `<div class="sec"><h4>Save to</h4><div class="switch"><button data-level="1" class="${S.level === 1 ? 'on' : ''}" ${t1.none ? 'disabled' : ''}>Kind (read by the game)</button><button data-level="2" class="${S.level === 2 ? 'on' : ''}" ${t2.none ? 'disabled' : ''}>This item</button></div>`;
  h += `<div class="meaning">${meaning(S, A, ex, t)}</div></div>`;
  if (t.none) {
    h += `<div class="sec"><h4>No handle</h4><div class="hint">${esc(t.none)}</div></div>`;
  } else {
    h += `<div class="sec"><h4>Numbers, in the server's units and order</h4><div class="fgrid">`;
    const ch = (a, b) => Math.abs((a ?? 0) - (b ?? 0)) > 1e-9;
    if (t.fields.position && st.point) {
      h += `<span></span><span class="ax">right</span><span class="ax">up</span><span class="ax">front</span>`;
      h += `<span class="lbl">${t.level === 1 ? 'Seat point' : 'Offset'}</span>` + [0, 1, 2].map(i => numField('point', i, st.point[i], 4, saved?.point && ch(st.point[i], saved.point[i]) ? saved.point[i] : null)).join('');
    }
    const angs = ['pitch', 'yaw', 'roll'].filter(a => t.fields[a]);
    if (angs.length) {
      h += `<span></span>` + ['pitch', 'yaw', 'roll'].map(a => `<span class="ax">${t.fields[a] ? a : ''}</span>`).join('');
      h += `<span class="lbl">${t.level === 1 ? 'Pose' : 'Pose'}</span>` + ['pitch', 'yaw', 'roll'].map(a => (t.fields[a] ? numField('pose', a, st.pose[a], 2, saved && ch(st.pose[a], saved.pose[a]) ? saved.pose[a] : null) : '<span></span>')).join('');
      if (t.fields.pitch) h += `<span class="why">pitch and roll: sent, not yet seen in the client</span>`;
    }
    // every handle the way does not offer here says why, in one plain line beside its name
    const byWhy = new Map();
    for (const f of ['position', 'pitch', 'yaw', 'roll', 'scale']) { const why = t.reasons?.[f]; if (why && !t.fields[f]) byWhy.set(why, (byWhy.get(why) || []).concat(f)); }
    for (const [why, fs] of byWhy) h += `<span class="lbl">${esc(fs.join(', '))}</span><span class="why">no handle: ${esc(why)}</span>`;
    if (t.fields.scale) {
      // m2-scale: a live creature inherits the fit of its box (no transform of its own here)
      const inherited = tf?.scale ?? (ex.effWay === 'habitat' ? ex.fitScale : null) ?? 1;
      const inh = st.pose.scale > 0 ? '' : `<span class="hint">not set → inherits ${fixed(inherited, 2)}${ex.effWay === 'habitat' ? ' (the fit of its box)' : ''}</span>`;
      h += `<span class="lbl">Scale</span>${numField('pose', 'scale', st.pose.scale, 4, saved && ch(st.pose.scale, saved.pose.scale) ? saved.pose.scale : null)}<span style="grid-column: 3 / 5">${inh}</span>`;
    }
    h += `</div>`;
    if (t.note) h += `<div class="hint" style="margin-top:6px"><b>${esc(t.note)}</b>${A.hasEntry(ex) ? '' : '; until you change a number it stays the real block'}</div>`;
    if (t.level === 1 && (k.fallbackSeats) && ex.way === 'posed') h += `<div class="hint" style="margin-top:6px">fallback seats: not used by this version of the game</div>`;
    if (t.level === 2 && !S.cat.posesRead && st) h += `<div class="hint" style="margin-top:6px">game today: ${today(A, ex)}</div>`;
    h += `</div>`;
  }
  h += `<div class="sec comes"><h4>Comes from (most specific first)</h4>${comesFrom(S, A, ex, tf)}</div>`;
  const fm = v => (v ? (Math.abs(v * 64 - Math.round(v * 64)) < 1e-9 ? '1/' + Math.round(1 / v) : v) : 'off');
  h += `<div class="sec"><h4>Snapping</h4><div class="snaps">move <select data-snap="move">${[1 / 64, 1 / 32, 1 / 16, 0].map(v => `<option value="${v}" ${v === S.snap.move ? 'selected' : ''}>${fm(v)}</option>`).join('')}</select>` +
    ` turn <select data-snap="turn">${[5, 15, 45, 0].map(v => `<option value="${v}" ${v === S.snap.turn ? 'selected' : ''}>${v ? v + '°' : 'off'}</option>`).join('')}</select>` +
    ` scale <select data-snap="scale">${[0.01, 0.05, 0].map(v => `<option value="${v}" ${v === S.snap.scale ? 'selected' : ''}>${v || 'off'}</option>`).join('')}</select><span class="hint">${S.snap.on ? 'Shift: free' : 'snapping off (X)'}</span></div></div>`;
  if (!t.none && t.level === 1) {
    const keys = [t.pointKey, t.poseKey].filter(Boolean);
    const others = S.exhibits.filter(e => e.id !== ex.id && A.keysRead(e).some(kk => keys.includes(kk)));
    if (others.length) h += `<div class="sec moves"><h4>This kind change also moves</h4>${others.slice(0, 40).map(o => `<div data-goto="${esc(o.id)}">${o.icon ? `<img src="${esc(o.icon)}" alt="">` : '<span></span>'}<span>${esc(o.name)}</span><span>${esc(o.room)}</span></div>`).join('')}</div>`;
  }
  const n = pend.length;
  const writes = writesLine(S, A, pend);
  h += `<div class="savebox">${S.saveNote ? `<div class="writes" style="color:var(--oxblood)">${esc(S.saveNote.text)}</div>` : ''}<div class="writes">${esc(writes)}</div>` +
    `<button class="btn-save ${n ? '' : 'plain'}" data-act="save">${n ? `Save ${n} change${n > 1 ? 's' : ''}` : 'Saved'}</button>${n ? '<button class="revert" data-act="revert">Revert</button>' : ''}</div>`;
  const active = document.activeElement && el.contains(document.activeElement) ? document.activeElement.dataset.f : null;
  el.innerHTML = h;
  if (active) el.querySelector(`[data-f="${active}"]`)?.focus();
}
function numField(part, idx, value, dec, savedVal) {
  return `<span><input class="num ${savedVal != null ? 'changed' : ''}" data-part="${part}" data-idx="${idx}" data-f="${part}.${idx}" data-dec="${dec}" value="${fixed(value ?? 0, dec)}" data-orig="${fixed(value ?? 0, dec)}">${savedVal != null ? `<span class="was">was ${fixed(savedVal, dec)}</span>` : ''}</span>`;
}
function bindInspector(el, S, A) {
  el.addEventListener('click', e => {
    const lv = e.target.closest('button[data-level]'); if (lv && !lv.disabled) return A.setLevel(+lv.dataset.level);
    const act = e.target.closest('[data-act]'); if (act) return act.dataset.act === 'save' ? A.save() : A.revert();
    const g = e.target.closest('[data-goto]'); if (g) return A.select(g.dataset.goto);
  });
  el.addEventListener('change', e => { const s = e.target.closest('select[data-snap]'); if (s) A.setSnap(s.dataset.snap, +s.value); });
  el.addEventListener('keydown', e => {
    const f = e.target.closest('input.num'); if (!f) return;
    const idx = f.dataset.part === 'point' ? +f.dataset.idx : f.dataset.idx;
    if (e.key === 'Enter') { const v = parseFloat(f.value); if (Number.isFinite(v)) A.commitField(f.dataset.part, idx, v); else f.value = f.dataset.orig; e.preventDefault(); }
    else if (e.key === 'Escape') { f.value = f.dataset.orig; f.blur(); }
    else if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
      const step0 = f.dataset.part === 'point' ? (S.snap.move || 1 / 32) : f.dataset.idx === 'scale' ? (S.snap.scale || 0.05) : (S.snap.turn || 15);
      const step = e.shiftKey ? step0 / 10 : step0;
      A.commitField(f.dataset.part, idx, parseFloat(f.dataset.orig) + (e.key === 'ArrowUp' ? step : -step));
      e.preventDefault();
    }
  });
}
function meaning(S, A, ex, t) {
  if (t.none) return esc(t.none);
  if (t.level === 2) return `Poses/core.json, entry ${esc(ex.kind)} + ${esc(A.seat0Of(ex).itemId)}: this item on this kind only${S.cat.posesRead ? '' : ' · <b>not read by the game yet</b>'}`;
  const keys = [t.pointKey, t.poseKey].filter(Boolean);
  const n = S.exhibits.filter(e => A.keysRead(e).some(kk => keys.includes(kk))).length;
  const store = t.poseKey ? (t.path === 'pose' ? 'pose' : t.path) : 'seat point';
  return `${esc(kindName(ex.kind))} ${esc(store)} in Fixtures/${esc(ex.kind)}.json: <b>changes ${n} exhibit${n === 1 ? '' : 's'}</b>`;
}
function today(A, ex) {
  const t = A.transformFor(ex, 'work', false);
  if (!t || !t.pos) return '';
  if (!t.rotDeg) return `the real block in cell [${t.pos.join(', ')}]`; // a block seat without a read entry
  return `pos [${t.pos.map(v => fixed(v, 4)).join(', ')}] yaw ${fixed(t.rotDeg.yaw, 2)} scale ${fixed(t.scale, 2)}`;
}
function comesFrom(S, A, ex, tf) {
  const k = A.kindData(ex.kind) || {};
  const s0 = A.seat0Of(ex);
  const E = A.getStore('entry|' + ex.kind + '|' + s0.itemId);
  const fam = M.familyOf(ex.itemId);
  const src = M.poseSourceOf(k, ex.effWay === 'specimen' ? null : fam);
  const rows = [];
  const slot = s0.slot || {};
  rows.push(['room slot line', slot.scale > 0 || slot.turn || slot.lift ? `scale ${slot.scale || 0} turn ${slot.turn || 0} lift ${slot.lift || 0}` : 'none', slot.scale > 0]);
  rows.push([`Poses entry${S.cat.posesRead ? '' : ' (not read by the game yet)'}`, E ? `offset [${(E.offset || [0, 0, 0]).join(', ')}] pitch ${E.pitch} yaw ${E.yaw} roll ${E.roll} scale ${E.scale}` : 'none', !!E]);
  rows.push(['exhibit (wing)', ex.exhibit && (ex.exhibit.scale || ex.exhibit.yawOffset || ex.exhibit.seatOffset) ? JSON.stringify(ex.exhibit) : 'none', false]);
  if (ex.effWay !== 'specimen' && ['posed', 'item'].includes(ex.effWay)) rows.push([`poseByFamily.${fam || '(no family)'}`, src && src.startsWith('poseByFamily') ? poseText(k.poseByFamily[fam]) : 'none', !E && src && src.startsWith('poseByFamily')]);
  if (['posed', 'item', 'specimen'].includes(ex.effWay)) rows.push([`pose · ${ex.kind}.json`, k.pose ? poseText(k.pose) : 'none (reads 0)', !E && src === 'pose']);
  if (tf && tf.seatYaw !== undefined) rows.push(['seat yaw in the fixture frame: south 180', '+' + fixed(tf.seatYaw - 180, 0), false]);
  if (ex.effWay === 'item') rows.push(['item way: the kind pose angles are not used by the game (only its scale)', '', false]);
  if (ex.effWay === 'block') rows.push([E ? 'block way with an entry: shown as a model at the entry\'s numbers' : 'block way: the real block in its cell', '', false]);
  if (ex.effWay === 'habitat') {
    rows.push([`box fit (the game's rule, from the model's ${ex.fitFrom === 'mesh' ? 'mesh: no hitbox found, approximate' : 'hitbox'})`, fixed(ex.fitScale ?? 1, 2), !(E && E.scale > 0)]);
    rows.push(['live creature: only the entry\'s scale is used; the game places and turns it', '', false]);
  }
  return rows.map(([a, b, win]) => `<div class="${win ? 'win' : ''}"><span>${esc(a)}</span><span>${esc(b)}</span></div>`).join('');
}
const poseText = p => (p ? ['pitch', 'yaw', 'roll', 'scale'].filter(k => p[k]).map(k => `${k} ${p[k]}`).join(' ') || 'all 0' : 'none');
function writesLine(S, A, pend) {
  if (!pend.length) return 'nothing to write';
  return pend.map(key => {
    const [t, kind, rest] = key.split('|');
    const now = A.getStore(key, 'work'), was = A.getStore(key, 'saved');
    if (t === 'entry') return `writes Poses/core.json · ${kind}/${rest}${now ? '' : ' (removed)'}`;
    if (t === 'seat') return `writes Fixtures/${kind}.json · seats[${rest}] [${(was || []).join(', ')}] → [${(now || []).join(', ')}]`;
    const diffs = ['pitch', 'yaw', 'roll', 'scale'].filter(f => (was?.[f] ?? 0) !== (now?.[f] ?? 0)).map(f => `${rest}.${f} ${was?.[f] ?? 0} → ${now?.[f] ?? 0}`);
    return `writes Fixtures/${kind}.json · ${diffs.join(', ') || rest}${was ? '' : ' (inserted)'}`;
  }).join('\n');
}

// ---- status bar -------------------------------------------------------------------------------------------------------------
export function renderStatus(S) {
  const s = S.session || {};
  const short = p => (p ? String(p).replace(/^.*?(_worktrees|Hytale-Modding)[\\/]/, '$1\\') : '—');
  document.getElementById('status').innerHTML = [
    `resources: ${esc(short(s.resources))}`,
    s.assetsZip ? 'Assets.zip found' : '<span class="bad">Assets.zip not found</span>',
    `Level 2 (Poses): ${S.cat?.posesRead ? 'read by the game' : 'not read by the game yet'}`,
    `seat dump: ${s.seatDump ? esc(short(s.seatDump)) : 'none'}`,
    `last save: ${S.lastSave ? esc(S.lastSave.time + ' · ' + S.lastSave.files.join(', ')) : '—'}`,
    S.saveNote?.bad ? `<span class="bad">${esc(S.saveNote.text)}</span>` : '',
    s.stub ? '<span class="bad">stub server (page tests)</span>' : '',
  ].filter(Boolean).map(x => `<span>${x}</span>`).join('');
}
