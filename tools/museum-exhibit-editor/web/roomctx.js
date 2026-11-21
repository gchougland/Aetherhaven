// Room context: the real room around the selected mount, drawn from the room's prefab in the fixture frame.
// Which blocks and where they go come from museum_math.js (contextBlocks / blockToFixture); this file only makes the
// meshes. Cube blocks are merged into one mesh per texture, with every face that touches an opaque cube left out (so
// walls are shells: seen from outside the room, or from beyond the radius, they are open); model blocks are instanced,
// one InstancedMesh per model part. Everything is slightly dimmed and never takes a click.
// The cutaway: every block but the rig an exhibit hangs from (`support`, museum_math.contextBlocks) is clipped where it
// lies between the camera and the exhibit and above the floor (two planes, clipIntersection), so no wall, tank or lamp
// hides the exhibit from any camera. The planes follow the camera (View.drawNow -> updateContextClip).
import * as THREE from 'three';
import { loadModel, loadTexture } from './model.js';
import { blockRotation } from './museum_math.js';

export const DIM = 0.6;           // colour multiplier: the room reads as background, the exhibit stands out
export const DIM_SUPPORT = 0.95;  // the rig an exhibit hangs from stays near full colour, so it reads at once
const FLUID = 0x3d68c4;           // translucent blue box for fluid cells

// unit-cube faces as seen from outside: corners tl, tr, br, bl (0..1 cube), its normal, the face's texture key
const FACES = [
  { key: 'south', n: [0, 0, 1], c: [[0, 1, 1], [1, 1, 1], [1, 0, 1], [0, 0, 1]] },
  { key: 'north', n: [0, 0, -1], c: [[1, 1, 0], [0, 1, 0], [0, 0, 0], [1, 0, 0]] },
  { key: 'east', n: [1, 0, 0], c: [[1, 1, 1], [1, 1, 0], [1, 0, 0], [1, 0, 1]] },
  { key: 'west', n: [-1, 0, 0], c: [[0, 1, 0], [0, 1, 1], [0, 0, 1], [0, 0, 0]] },
  { key: 'top', n: [0, 1, 0], c: [[0, 1, 0], [1, 1, 0], [1, 1, 1], [0, 1, 1]] },
  { key: 'bottom', n: [0, -1, 0], c: [[0, 0, 1], [1, 0, 1], [1, 0, 0], [0, 0, 0]] },
];
const UV = [[0, 0], [1, 0], [1, 1], [0, 1]]; // tl tr br bl, texture flipY false (row 0 = v 0)

const isCube = d => !!(d && d.faces && (!d.model || d.drawType === 'Cube' || d.drawType === 'CubeWithModel'));
const isSolid = d => !d.opacity || d.opacity === 'Solid';
const rot3 = (m, v) => [m[0] * v[0] + m[1] * v[1] + m[2] * v[2], m[3] * v[0] + m[4] * v[1] + m[5] * v[2], m[6] * v[0] + m[7] * v[1] + m[8] * v[2]];
const aff = (m, p) => [m[0] * p[0] + m[1] * p[1] + m[2] * p[2] + m[3], m[4] * p[0] + m[5] * p[1] + m[6] * p[2] + m[7], m[8] * p[0] + m[9] * p[1] + m[10] * p[2] + m[11]];
const shadeOf = n => (n[1] > 0.5 ? 1 : Math.abs(n[2]) > 0.5 ? 0.8 : 0.6);
const noPick = o => o.traverse(m => { if (m.isMesh) m.raycast = () => {}; });

/**
 * data: the /api/roomprefab answer (all blocks, for neighbours; defs); sel: M.contextBlocks(...) for the mount.
 * Returns {group, stats:{blocks, cubes, models, kinds, faces, fluids, unresolved:[names], ms}}.
 */
export async function buildRoomContext(data, sel) {
  const t0 = performance.now();
  const defs = data.defs || {};
  const group = new THREE.Group();
  group.name = 'room-context';
  const planes = [new THREE.Plane(new THREE.Vector3(0, 0, -1), 1e6), new THREE.Plane(new THREE.Vector3(0, -1, 0), 1e6)];
  group.userData.clipPlanes = planes;
  const clipped = m => { m.clippingPlanes = planes; m.clipIntersection = true; m.clipShadows = false; return m; };
  const opaqueAt = new Set();
  for (const b of data.blocks || []) { if (b.filler) continue; const d = defs[b.name]; if (isCube(d) && isSolid(d)) opaqueAt.add(b.x + ',' + b.y + ',' + b.z); }
  const nameAt = new Map((data.blocks || []).filter(b => !b.filler).map(b => [b.x + ',' + b.y + ',' + b.z, b.name]));
  // the room's outer shell faces outward are never drawn: from outside (or above the ceiling) the room is open
  const lo = [Infinity, Infinity, Infinity], hi = [-Infinity, -Infinity, -Infinity];
  for (const b of data.blocks || []) { lo[0] = Math.min(lo[0], b.x); lo[1] = Math.min(lo[1], b.y); lo[2] = Math.min(lo[2], b.z); hi[0] = Math.max(hi[0], b.x); hi[1] = Math.max(hi[1], b.y); hi[2] = Math.max(hi[2], b.z); }
  const outside = (x, y, z) => x < lo[0] || y < lo[1] || z < lo[2] || x > hi[0] || y > hi[1] || z > hi[2];

  // ---- cubes: merged quads per (texture, glass) ----
  const buckets = new Map();
  let faces = 0, cubes = 0, models = 0;
  const unresolved = new Set();
  const byModel = new Map();
  for (const e of sel.blocks) {
    const b = e.block, d = defs[b.name];
    if (!d) { unresolved.add(b.name); continue; }
    if (d.model) { if (!byModel.has(b.name)) byModel.set(b.name, []); byModel.get(b.name).push(e); models++; }
    if (!isCube(d)) continue;
    cubes++;
    const glass = !isSolid(d);
    const R = blockRotation(b.rotation || 0);
    for (const f of FACES) {
      const nr = rot3(R, f.n).map(Math.round);
      const nk = (b.x + nr[0]) + ',' + (b.y + nr[1]) + ',' + (b.z + nr[2]);
      if (opaqueAt.has(nk) || outside(b.x + nr[0], b.y + nr[1], b.z + nr[2])) continue;
      if (glass && nameAt.get(nk) === b.name) continue;
      const tex = d.faces[f.key] || d.faces.top || null;
      const bk = (tex || '-') + '|' + (glass ? 1 : 0) + '|' + (e.support ? 1 : 0);
      if (!buckets.has(bk)) buckets.set(bk, { tex, glass, support: !!e.support, pos: [], uv: [], col: [] });
      const B = buckets.get(bk);
      const pts = f.c.map(c => aff(e.matrix, [c[0] - 0.5, c[1], c[2] - 0.5])); // model origin: bottom centre
      const s = shadeOf(rot3(e.rot, f.n)) * (e.support ? DIM_SUPPORT : DIM);
      for (const i of [0, 3, 2, 0, 2, 1]) { B.pos.push(...pts[i]); B.uv.push(...UV[i]); B.col.push(s, s, s); }
      faces++;
    }
  }
  for (const B of buckets.values()) {
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.Float32BufferAttribute(B.pos, 3));
    g.setAttribute('uv', new THREE.Float32BufferAttribute(B.uv, 2));
    g.setAttribute('color', new THREE.Float32BufferAttribute(B.col, 3));
    const map = B.tex ? await loadTexture(B.tex) : null;
    const m = new THREE.MeshBasicMaterial({ map, color: map ? 0xffffff : 0x8a8f98, vertexColors: true, alphaTest: B.glass ? 0.02 : 0.5,
      transparent: B.glass, depthWrite: !B.glass, side: THREE.FrontSide });
    if (!B.support) clipped(m);
    const mesh = new THREE.Mesh(g, m);
    if (B.glass) mesh.renderOrder = 2;
    group.add(mesh);
  }

  // ---- model blocks: one model build per block id, instanced over its cells ----
  const mat = new THREE.Matrix4(), sc = new THREE.Matrix4();
  await Promise.all([...byModel].map(async ([name, all]) => {
    const d = defs[name];
    const m = await loadModel(d.model, d.texture);
    if (!m) { unresolved.add(name); return; }
    const s = (d.modelScale || 1) / 32;
    for (const sup of [false, true]) m.object.traverse(part => {
      const list = all.filter(e => !!e.support === sup);
      if (!part.isMesh || !list.length) return;
      sc.makeScale(s, s, s);
      const material = [].concat(part.material).map(mm => { const c = mm.clone(); c.color.multiplyScalar(sup ? DIM_SUPPORT : DIM); return sup ? c : clipped(c); });
      const inst = new THREE.InstancedMesh(part.geometry, material.length === 1 ? material[0] : material, list.length);
      list.forEach((e, i) => {
        const x = e.matrix;
        mat.set(x[0], x[1], x[2], x[3], x[4], x[5], x[6], x[7], x[8], x[9], x[10], x[11], 0, 0, 0, 1).multiply(sc);
        inst.setMatrixAt(i, mat);
      });
      inst.instanceMatrix.needsUpdate = true;
      inst.renderOrder = part.renderOrder;
      inst.userData.roomContext = name;
      inst.frustumCulled = false;
      group.add(inst);
    });
  }));

  // ---- fluids: one translucent blue box per cell, merged ----
  if (sel.fluids.length) {
    const pos = [];
    for (const f of sel.fluids) {
      const box = new THREE.BoxGeometry(0.98, 0.98, 0.98).toNonIndexed();
      box.translate(f.centre[0], f.centre[1], f.centre[2]);
      pos.push(...box.attributes.position.array);
    }
    const g = new THREE.BufferGeometry(); g.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3));
    const mesh = new THREE.Mesh(g, clipped(new THREE.MeshBasicMaterial({ color: FLUID, transparent: true, opacity: 0.3, depthWrite: false })));
    mesh.renderOrder = 2;
    group.add(mesh);
  }
  noPick(group);
  const kinds = new Set(sel.blocks.map(e => e.block.name)).size;
  return { group, stats: { blocks: sel.blocks.filter(e => defs[e.block.name]).length, cubes, models,
    kinds, faces, fluids: sel.fluids.length, support: sel.blocks.filter(e => e.support).length, unresolved: [...unresolved], skipped: sel.skipped, ms: Math.round(performance.now() - t0) } };
}

/**
 * Point the cutaway at the camera: clip what lies nearer the camera than `margin` beyond `focus` (the exhibit) and
 * above `floorY` (the floor stays). focus and the camera position are fixture-frame points.
 */
export function updateContextClip(group, cameraPos, focus, margin = 1, floorY = 0) {
  const planes = group && group.userData.clipPlanes;
  if (!planes) return;
  const f = new THREE.Vector3(...focus);
  const d = cameraPos.clone().sub(f);
  if (d.lengthSq() < 1e-9) d.set(0, 0, 1);
  d.normalize();
  const P = f.clone().addScaledVector(d, margin);
  planes[0].normal.copy(d).negate(); planes[0].constant = d.dot(P);
  planes[1].normal.set(0, -1, 0); planes[1].constant = floorY + 0.01;
}
