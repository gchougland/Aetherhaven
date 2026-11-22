// .blockymodel loader for the page (render.md part 1). buildSurfaces and samplePose are ports of HytaleMCP
// src/render/blockymodel.ts (lines 39-117 and 180-205) to plain JS; toObject turns the quads into three.js meshes.
import * as THREE from 'three';

// ---- small vector / quaternion helpers (Hamilton, {x,y,z,w}, v' = q v q*) ----------------------------------------
const add = (a, b) => [a[0] + b[0], a[1] + b[1], a[2] + b[2]];
const qn = q => { const n = Math.hypot(q.x, q.y, q.z, q.w) || 1; return { x: q.x / n, y: q.y / n, z: q.z / n, w: q.w / n }; };
const qm = (a, b) => ({
  x: a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
  y: a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
  z: a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
  w: a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
});
function qr(q, v) {
  const { x, y, z, w } = q;
  const ix = w * v[0] + y * v[2] - z * v[1], iy = w * v[1] + z * v[0] - x * v[2], iz = w * v[2] + x * v[1] - y * v[0], iw = -x * v[0] - y * v[1] - z * v[2];
  return [ix * w + iw * -x + iy * -z - iz * -y, iy * w + iw * -y + iz * -x - ix * -z, iz * w + iw * -z + ix * -y - iy * -x];
}
const lerp = (a, b, t) => a + (b - a) * t;
const ID = { x: 0, y: 0, z: 0, w: 1 };

const FACES = {
  front: { corners: [[-1, 1, 1], [1, 1, 1], [-1, -1, 1], [1, -1, 1]], w: 0, h: 1 },
  back: { corners: [[1, 1, -1], [-1, 1, -1], [1, -1, -1], [-1, -1, -1]], w: 0, h: 1 },
  right: { corners: [[1, 1, 1], [1, 1, -1], [1, -1, 1], [1, -1, -1]], w: 2, h: 1 },
  left: { corners: [[-1, 1, -1], [-1, 1, 1], [-1, -1, -1], [-1, -1, 1]], w: 2, h: 1 },
  top: { corners: [[-1, 1, -1], [1, 1, -1], [-1, 1, 1], [1, 1, 1]], w: 0, h: 2 },
  bottom: { corners: [[-1, -1, 1], [1, -1, 1], [-1, -1, -1], [1, -1, -1]], w: 0, h: 2 },
};
const QUAD_FACE = { '+Z': 'front', '-Z': 'back', '+X': 'right', '-X': 'left', '+Y': 'top', '-Y': 'bottom' };
const vec = (v, f) => (v && typeof v === 'object' ? [Number(v.x ?? f[0]), Number(v.y ?? f[1]), Number(v.z ?? f[2])] : f);
const quat = q => (q && typeof q === 'object' ? qn({ x: Number(q.x ?? 0), y: Number(q.y ?? 0), z: Number(q.z ?? 0), w: Number(q.w ?? 1) }) : ID);

/** Quads in model units (Y up, front +Z). base: Map name -> frame of a base model, for attachment pieces. */
export function buildSurfaces(model, pose = {}, base) {
  const res = { surfaces: [], frames: new Map(), nodes: 0, hidden: 0 };
  const visit = (node, parentCentre, parentRot, depth) => {
    if (!node || typeof node !== 'object' || depth > 128) return;
    res.nodes++;
    const name = String(node.name ?? ''), p = pose[name] ?? {}, shape = node.shape ?? {}, settings = shape.settings ?? {};
    const offset = vec(shape.offset, [0, 0, 0]);
    let pivot, rot, centre, childCentre;
    const host = settings.isPiece && (shape.type ?? 'none') === 'none' && base && base.get(name);
    if (host) {
      pivot = host.pivot; rot = host.rot; childCentre = host.centre; centre = add(pivot, qr(rot, offset));
    } else {
      const position = add(vec(node.position, [0, 0, 0]), p.position ?? [0, 0, 0]);
      rot = qm(parentRot, qm(quat(node.orientation), p.orientation ?? ID));
      pivot = add(parentCentre, qr(parentRot, position));
      centre = childCentre = add(pivot, qr(rot, offset));
    }
    if (!res.frames.has(name)) res.frames.set(name, { pivot, centre: childCentre, rot });
    const type = shape.type ?? 'none';
    if (type === 'box' || type === 'quad') {
      if ((p.visible ?? shape.visible) === false) res.hidden++;
      else {
        const rest = vec(shape.stretch, [1, 1, 1]), s = p.stretch ?? [1, 1, 1];
        const stretch = [rest[0] * s[0], rest[1] * s[1], rest[2] * s[2]];
        const raw = settings.size ?? {};
        let size, faces;
        if (type === 'box') {
          size = [Number(raw.x ?? 0), Number(raw.y ?? 0), Number(raw.z ?? 0)];
          faces = Object.keys(shape.textureLayout ?? {}).filter(f => f in FACES);
        } else {
          const face = QUAD_FACE[settings.normal ?? '+Z'] ?? 'front', w = Number(raw.x ?? 0), h = Number(raw.y ?? 0);
          size = face === 'left' || face === 'right' ? [0, h, w] : face === 'top' || face === 'bottom' ? [w, 0, h] : [w, h, 0];
          faces = [face];
        }
        const mirrored = rest.filter(v => !(v > 0)).length % 2 === 1;
        for (const face of faces) {
          const layout = type === 'box' ? shape.textureLayout[face] : shape.textureLayout?.front;
          if (!layout) continue;
          const def = FACES[face], W = Math.trunc(size[def.w]), H = Math.trunc(size[def.h]);
          const [tl, tr, bl, br] = def.corners.map(c => add(centre, qr(rot, [c[0] * size[0] / 2 * stretch[0], c[1] * size[1] / 2 * stretch[1], c[2] * size[2] / 2 * stretch[2]])));
          const sx = layout.mirror?.x ? -1 : 1, sy = layout.mirror?.y ? -1 : 1, angle = ((Number(layout.angle ?? 0) % 360) + 360) % 360;
          const ox = Number(layout.offset?.x ?? 0) + Math.trunc(p.uv?.[0] ?? 0), oy = Number(layout.offset?.y ?? 0) - Math.trunc(p.uv?.[1] ?? 0);
          const uv = (a, b) => {
            const x = sx * a, y = sy * b;
            const [rx, ry] = angle === 90 ? [-y, x] : angle === 180 ? [-x, -y] : angle === 270 ? [y, -x] : [x, y];
            return [ox + rx, oy + ry];
          };
          const u = { tl: uv(0, 0), tr: uv(W, 0), bl: uv(0, H), br: uv(W, H) };
          const common = { doubleSided: !!shape.doubleSided, shading: shape.shadingMode === 'fullbright' ? 'fullbright' : shape.shadingMode === 'flat' ? 'flat' : 'lit', tag: name };
          res.surfaces.push(mirrored
            ? { ...common, corners: [tl, tr, br, bl], uvs: [u.tl, u.tr, u.br, u.bl] }
            : { ...common, corners: [tl, bl, br, tr], uvs: [u.tl, u.bl, u.br, u.tr] });
        }
      }
    }
    for (const child of Array.isArray(node.children) ? node.children : []) visit(child, childCentre, rot, depth + 1);
  };
  for (const root of Array.isArray(model?.nodes) ? model.nodes : []) visit(root, [0, 0, 0], ID, 0);
  return res;
}

// ---- animation sampling (samplePose) -------------------------------------------------------------------------------
function track(list, duration, hold) {
  const keys = (Array.isArray(list) ? list : []).filter(k => k && Number.isFinite(k.time)).map(k => ({ time: k.time, delta: k.delta, smooth: k.interpolationType !== 'linear' })).sort((a, b) => a.time - b.time);
  if (!keys.length) return keys;
  const first = keys[0], last = keys[keys.length - 1];
  if (last.time < duration) keys.push(hold ? { ...last, time: duration } : { ...first, time: duration + first.time, smooth: last.smooth });
  if (first.time > 0) keys.unshift({ ...last, time: last.time - duration });
  return keys;
}
function ease(a) {
  const b = [(1 - a) ** 3, 3 * (1 - a) ** 2 * a, 3 * (1 - a) * a * a, a ** 3], w = [2, 1, 2, 1], p = [0, 0.05, 0.95, 1];
  let top = 0, bottom = 0;
  for (let i = 0; i < 4; i++) { top += b[i] * w[i] * p[i]; bottom += b[i] * w[i]; }
  return top / bottom;
}
function between(keys, t) {
  let a = 0;
  while (a + 2 < keys.length && keys[a + 1].time < t) a++;
  const from = keys[a], to = keys[a + 1] ?? from, span = to.time - from.time, alpha = span > 0 ? Math.min(1, Math.max(0, (t - from.time) / span)) : 0;
  return { from, to, alpha: from.smooth ? ease(alpha) : alpha };
}
export function samplePose(animation, frame = 0, loop) {
  const duration = Math.max(1, Number(animation?.duration ?? 0)), hold = animation?.holdLastKeyframe === true, looping = loop ?? !hold, pose = {};
  const t = looping ? ((frame % duration) + duration) % duration : Math.max(0, Math.min(duration, frame));
  for (const [name, tracks] of Object.entries(animation?.nodeAnimations ?? {})) {
    if (!tracks || typeof tracks !== 'object') continue;
    const entry = {};
    for (const channel of ['position', 'shapeStretch']) {
      const keys = track(tracks[channel], duration, hold);
      if (!keys.length) continue;
      const { from, to, alpha } = between(keys, t), fb = channel === 'position' ? [0, 0, 0] : [1, 1, 1], a = vec(from.delta, fb), b = vec(to.delta, fb);
      const value = [0, 1, 2].map(i => lerp(a[i], b[i], alpha));
      if (channel === 'position') entry.position = value; else entry.stretch = value;
    }
    const rots = track(tracks.orientation, duration, hold);
    if (rots.length) {
      const { from, to, alpha } = between(rots, t), a = quat(from.delta), r = quat(to.delta), f = a.x * r.x + a.y * r.y + a.z * r.z + a.w * r.w < 0 ? -1 : 1;
      entry.orientation = qn({ x: lerp(a.x, r.x * f, alpha), y: lerp(a.y, r.y * f, alpha), z: lerp(a.z, r.z * f, alpha), w: lerp(a.w, r.w * f, alpha) });
    }
    const visible = track(tracks.shapeVisible, duration, hold), uvk = track(tracks.shapeUvOffset, duration, hold);
    if (visible.length) { const v = between(visible, t).from.delta; if (typeof v === 'boolean') entry.visible = v; }
    if (uvk.length) { const v = between(uvk, t).from.delta; if (v) entry.uv = [Number(v.x ?? 0), Number(v.y ?? 0)]; }
    pose[name] = entry;
  }
  return pose;
}

// ---- three.js ----------------------------------------------------------------------------------------------------
const texCache = new Map();
const jsonCache = new Map();
export async function fetchJson(url) {
  if (!jsonCache.has(url)) jsonCache.set(url, fetch(url).then(r => (r.ok ? r.json() : null)).catch(() => null));
  return jsonCache.get(url);
}
export const assetUrl = p => (p ? '/asset/' + p.split('/').map(encodeURIComponent).join('/') : null);
export async function loadTexture(path) {
  if (!path) return null;
  if (!texCache.has(path)) {
    texCache.set(path, new Promise(resolve => {
      new THREE.TextureLoader().load(assetUrl(path), t => {
        t.magFilter = THREE.NearestFilter; t.minFilter = THREE.NearestFilter; t.generateMipmaps = false;
        t.flipY = false; t.colorSpace = THREE.NoColorSpace;
        t.wrapS = t.wrapT = THREE.ClampToEdgeWrapping;
        resolve(t);
      }, undefined, () => resolve(null));
    }));
  }
  return texCache.get(path);
}

// Shading factor of a face (render.md 1.6): top 1.0, +-Z 0.8, +-X and bottom 0.6; flat and fullbright 1.0.
function shade(s, n) {
  if (s.shading !== 'lit') return 1;
  return 0.6 + Math.max(0.4 * Math.min(1, Math.max(0, n[1])), 0.2 * Math.abs(n[2]));
}
// Alpha of every texel of a texture, read once from its image (same-origin /asset/ URL, so the canvas is readable).
function alphaOf(texture) {
  if (!texture || !texture.image) return null;
  if (texture.userData.alpha !== undefined) return texture.userData.alpha;
  let a = null;
  try {
    const img = texture.image, w = img.width, h = img.height;
    const c = document.createElement('canvas'); c.width = w; c.height = h;
    const g = c.getContext('2d', { willReadFrequently: true });
    g.drawImage(img, 0, 0);
    const d = g.getImageData(0, 0, w, h).data;
    a = { w, h, data: new Uint8Array(w * h) };
    for (let i = 0; i < w * h; i++) a.data[i] = d[i * 4 + 3];
  } catch { a = null; }
  texture.userData.alpha = a;
  return a;
}
// Alpha bands: at or below CUT a texel is cut out (the hide frames carry stray alpha 1-6 texels, meant as clear);
// from OPAQUE up it is drawn solid (the Keepers Hatch's 225-235 rim); in between it is glass (bell jar 52-60,
// tank 52-61, pen 92-152, display case 69-72).
const CUT = 8, OPAQUE = 224;
const ALPHA_TEST = (CUT + 0.5) / 255;
/** Does the quad's texel rectangle hold a glass texel (CUT < alpha < OPAQUE)? */
function quadTranslucent(alpha, uvs) {
  if (!alpha) return false;
  const xs = uvs.map(u => u[0]), ys = uvs.map(u => u[1]);
  const x0 = Math.max(0, Math.floor(Math.min(...xs))), x1 = Math.min(alpha.w, Math.ceil(Math.max(...xs)));
  const y0 = Math.max(0, Math.floor(Math.min(...ys))), y1 = Math.min(alpha.h, Math.ceil(Math.max(...ys)));
  for (let y = y0; y < y1; y++) for (let x = x0; x < x1; x++) { const v = alpha.data[y * alpha.w + x]; if (v > CUT && v < OPAQUE) return true; }
  return false;
}
/** Remember a material's own transparency so dimming can be applied and removed without losing glass. */
function keepBase(m) { m.userData.base = { transparent: m.transparent, depthWrite: m.depthWrite, opacity: m.opacity }; return m; }
/** Dim (o < 1) or restore (o = 1) every material under obj, keeping glass translucent. */
export function setOpacity(obj, o) {
  obj.traverse(n => {
    if (!n.material) return;
    for (const m of [].concat(n.material)) {
      const b = m.userData.base || keepBase(m).userData.base;
      m.opacity = b.opacity * o; m.transparent = b.transparent || o < 1; m.depthWrite = b.depthWrite && o >= 1; m.needsUpdate = true;
    }
  });
}

/**
 * Meshes for built quads, in model units. texture may be null (then a flat grey). opts.opacity for ghosts/dimming.
 * Quads whose texels are partly transparent (glass: the bell jar, the tank, the pen, the display case) go into a
 * separate blended mesh drawn after the opaque ones without writing depth, so what stands inside shows through;
 * texels with alpha 0 are cut out everywhere (render.md 1.6).
 */
export function toObject(built, texture, opts = {}) {
  const group = new THREE.Group();
  const tw = texture?.image?.width || 1, th = texture?.image?.height || 1;
  const alpha = alphaOf(texture);
  let translucentQuads = 0;
  for (const [doubleSided, glass] of [[false, false], [true, false], [false, true], [true, true]]) {
    const pos = [], uv = [], col = [];
    for (const s of built.surfaces) {
      if (s.doubleSided !== doubleSided) continue;
      if (s.glass === undefined) s.glass = quadTranslucent(alpha, s.uvs);
      if (s.glass !== glass) continue;
      if (glass) translucentQuads++;
      const c = s.corners;
      const e1 = [c[1][0] - c[0][0], c[1][1] - c[0][1], c[1][2] - c[0][2]], e2 = [c[2][0] - c[0][0], c[2][1] - c[0][1], c[2][2] - c[0][2]];
      let n = [e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]];
      const len = Math.hypot(...n) || 1; n = n.map(v => v / len);
      const f = shade(s, n);
      for (const i of [0, 1, 2, 0, 2, 3]) {
        pos.push(...c[i]);
        // flipY false: texel row 0 (the PNG's top) is v = 0, so v = y / texH (see DESIGN ERRATA in the notes).
        const u = Math.min(tw, Math.max(0, s.uvs[i][0])) / tw, v = Math.min(th, Math.max(0, s.uvs[i][1])) / th;
        uv.push(u, v);
        col.push(f, f, f);
      }
    }
    if (!pos.length) continue;
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3));
    g.setAttribute('uv', new THREE.Float32BufferAttribute(uv, 2));
    g.setAttribute('color', new THREE.Float32BufferAttribute(col, 3));
    const op = opts.opacity ?? 1;
    const m = keepBase(new THREE.MeshBasicMaterial({
      map: texture || null, color: texture ? 0xffffff : 0x8a8f98, vertexColors: true, alphaTest: ALPHA_TEST,
      side: doubleSided ? THREE.DoubleSide : THREE.FrontSide,
      transparent: glass || op < 1, opacity: op, depthWrite: !glass && op >= 1,
    }));
    const mesh = new THREE.Mesh(g, m);
    if (glass) { mesh.renderOrder = 2; mesh.userData.glass = true; } // after the (possibly dimmed) exhibits
    group.add(mesh);
  }
  group.userData.translucentQuads = translucentQuads;
  return group;
}

/** A textured unit cube in model units (size units wide, bottom at y 0) from six face textures. */
export async function cubeObject(faces, size) {
  const order = ['east', 'west', 'top', 'bottom', 'south', 'north']; // three.js BoxGeometry: +x -x +y -y +z -z
  const mats = [];
  for (const k of order) {
    const shared = faces ? await loadTexture(faces[k]) : null;
    // a clone: BoxGeometry wants flipY true, while blockymodels share the cached texture with flipY false
    const t = shared ? shared.clone() : null;
    const f = k === 'top' ? 1 : k === 'south' || k === 'north' ? 0.8 : 0.6;
    if (t) { t.flipY = true; t.needsUpdate = true; }
    mats.push(keepBase(new THREE.MeshBasicMaterial({ map: t, color: new THREE.Color(f, f, f), alphaTest: 0.001 })));
  }
  const m = new THREE.Mesh(new THREE.BoxGeometry(size, size, size), mats);
  m.position.y = size / 2;
  const g = new THREE.Group(); g.add(m); return g;
}

/**
 * p3-rotate: the root chain, as the server's SpecimenRest walks it: from the single root, down while a node has exactly
 * one child and draws no box or quad; the node it stops at is the last of the chain (everything drawn hangs under it).
 */
export function rootChain(model) {
  const out = [];
  let nodes = Array.isArray(model?.nodes) ? model.nodes : [];
  if (nodes.length !== 1) return out;
  for (let node = nodes[0], depth = 0; node && depth < 64; depth++) {
    out.push(String(node.name ?? ''));
    const type = node.shape?.type ?? 'none', kids = Array.isArray(node.children) ? node.children : [];
    if (kids.length !== 1 || type === 'box' || type === 'quad') break;
    node = kids[0];
  }
  return out;
}

/**
 * Load model + texture paths ('Common/...') and an optional animation clip frame 0. Returns {object, built} or null.
 * opts.rootOnly (p3-rotate, specimens): only the root chain takes the clip's frame 0 and the limbs keep their bind
 * pose, which is exactly what the game shows (the server folds that root turn into the static model's pose).
 */
export async function loadModel(modelPath, texturePath, animPath, opts = {}) {
  const model = await fetchJson(assetUrl(modelPath));
  if (!model) return null;
  let pose = animPath ? samplePose(await fetchJson(assetUrl(animPath)), 0) : {};
  if (opts.rootOnly) { const keep = new Set(rootChain(model)); pose = Object.fromEntries(Object.entries(pose).filter(([k]) => keep.has(k))); }
  // opts.base: node frames of a posed base model; pieces named after its nodes attach there (render.md 1.8, armour)
  const built = buildSurfaces(model, pose, opts.base);
  const tex = await loadTexture(texturePath);
  return { object: toObject(built, tex, opts), built, texture: tex };
}
