// The 3D view: renderer, cameras (design 2.3), the two-node exhibits (4.2), grid, gizmo (2.5), on-demand drawing.
import * as THREE from 'three';
import { OrbitControls } from 'three/addons/OrbitControls.js';
import { TransformControls } from 'three/addons/TransformControls.js';
import { ENTITY_HALF_TURN_DEG } from './museum_math.js';
import { updateContextClip } from './roomctx.js';

// Colours are taken as bytes, no sRGB conversion: the shading factor multiplies texture bytes like the reference
// rasteriser (model_render) does. So colour management is off and the output is linear (= bytes in, bytes out).
THREE.ColorManagement.enabled = false;
const VIEW_BG = 0x2b2d31, GRID = 0x3a3d42, ANCHOR = 0x5a5e66, HABITAT_BOX = 0xc0606a, MARKER = 0xf4ecdc;
const DEG = Math.PI / 180;

export class View {
  constructor(host) {
    this.host = host;
    this.renderer = new THREE.WebGLRenderer({ antialias: true, preserveDrawingBuffer: false });
    this.renderer.outputColorSpace = THREE.LinearSRGBColorSpace;
    this.renderer.setPixelRatio(Math.min(2, window.devicePixelRatio || 1));
    this.renderer.setClearColor(VIEW_BG, 1);
    this.renderer.localClippingEnabled = true; // the room context's cutaway planes
    host.appendChild(this.renderer.domElement);
    this.scene = new THREE.Scene();
    this.persp = new THREE.PerspectiveCamera(60, 1, 0.01, 200);
    this.ortho = new THREE.OrthographicCamera(-1, 1, 1, -1, -100, 100);
    this.camera = this.persp;
    this.root = new THREE.Group(); this.scene.add(this.root);
    this.fixture = new THREE.Group(); this.root.add(this.fixture);
    this.exhibits = new THREE.Group(); this.root.add(this.exhibits);
    this.helpers = new THREE.Group(); this.root.add(this.helpers);
    // the room around the mount (roomctx.js): its own group, outside the framed bounds and view.clear(), never picked
    this.context = new THREE.Group(); this.context.name = 'context'; this.root.add(this.context);
    this.orbit = new OrbitControls(this.persp, this.renderer.domElement);
    this.orbit.enabled = false;
    this.orbit.addEventListener('change', () => this.render());
    this.gizmo = new TransformControls(this.persp, this.renderer.domElement);
    this.gizmo.setSpace('world'); // the scene's world IS the fixture frame (right, up, front)
    this.gizmo.setSize(0.8);
    this.trimGizmo();
    this.scene.add(this.gizmo.getHelper());
    this.gizmo.addEventListener('change', () => this.render());
    this.gizmo.addEventListener('dragging-changed', e => { if (this.viewName === 'orbit') this.orbit.enabled = !e.value; });
    this.viewName = 'visitor';
    this.visitor = { pos: new THREE.Vector3(0, 1.6, 3), yaw: 0, pitch: 0 };
    this.bindVisitorLook();
    this.ro = new ResizeObserver(() => this.resize());
    this.ro.observe(host);
    window.addEventListener('resize', () => this.resize());
    this.resize();
  }

  // Scale shows the centre (uniform) handle only, because the server has one scale; Turn shows only axis rings.
  trimGizmo() {
    const g = this.gizmo._gizmo;
    for (const set of [g.gizmo.scale, g.picker.scale]) for (const h of [...set.children]) if (h.name !== 'XYZ') set.remove(h);
    for (const set of [g.gizmo.rotate, g.picker.rotate]) for (const h of [...set.children]) if (h.name === 'E' || h.name === 'XYZE') set.remove(h);
    // the centre handle is the only scale handle, so it is drawn larger and solid enough to find (r170: a 0.1 box at 25 %)
    // (the control resets each handle's scale every frame, so the geometry itself is enlarged)
    for (const h of g.gizmo.scale.children) { h.geometry = h.geometry.clone().scale(2.2, 2.2, 2.2); h.material.opacity = 0.85; h.material.color.set(0xf4ecdc); }
    for (const h of g.picker.scale.children) h.geometry = h.geometry.clone().scale(2, 2, 2);
  }
  /** rings = {x,y,z} booleans for the Turn mode; mode = translate|rotate|scale */
  setGizmoMode(mode, rings) {
    this.gizmo.setMode(mode);
    if (mode === 'rotate') { this.gizmo.showX = !!rings.x; this.gizmo.showY = !!rings.y; this.gizmo.showZ = !!rings.z; }
    else { this.gizmo.showX = this.gizmo.showY = this.gizmo.showZ = true; }
    this.render();
  }

  resize() {
    if (this.frozen) return;
    const w = Math.max(1, this.host.clientWidth), h = Math.max(1, this.host.clientHeight);
    this.renderer.setSize(w, h, false);
    this.renderer.domElement.style.width = w + 'px';
    this.renderer.domElement.style.height = h + 'px';
    this.aspect = w / h;
    this.persp.aspect = this.aspect; this.persp.updateProjectionMatrix();
    if (this.orthoFrame) this.applyOrtho();
    this.render();
  }
  render() {
    if (this._raf) return;
    this._raf = requestAnimationFrame(() => { this._raf = 0; this.drawNow(); });
  }
  drawNow() {
    if (this.frozen) return;
    // The grid lies on the anchor cell's floor. A wall fixture hangs above the visitor's eye, so seen from below the
    // grid would be drawn across the exhibit like a ceiling: hide it while the camera is under it.
    for (const g of this.gridLines || []) g.visible = this.camera.position.y >= (this.gridY || 0);
    const cc = this.contextClip;
    if (cc) for (const g of this.context.children) updateContextClip(g, this.camera.position, cc.focus, cc.margin, cc.floorY);
    this.renderer.render(this.scene, this.camera);
  }

  clear() {
    this.gizmo.detach();
    for (const g of [this.fixture, this.exhibits, this.helpers]) {
      for (const c of [...g.children]) { g.remove(c); c.traverse(o => { if (o.geometry) o.geometry.dispose(); }); }
    }
  }

  /** Grid at 1/32 block over the fixture's cells, the anchor cell outlined. cells = [[r,u,f]...] */
  addGrid(cells, y = 0) {
    this.gridY = y;
    let x0 = 0, x1 = 0, z0 = 0, z1 = 0;
    for (const c of cells || [[0, 0, 0]]) { x0 = Math.min(x0, c[0]); x1 = Math.max(x1, c[0]); z0 = Math.min(z0, c[2]); z1 = Math.max(z1, c[2]); }
    x0 -= 1; x1 += 1; z0 -= 1; z1 += 2; // room in front for the visitor's side
    const pts = [];
    const step = 1 / 32;
    for (let x = x0 - 0.5; x <= x1 + 0.5 + 1e-9; x += step) { const major = Math.abs((x + 0.5) - Math.round(x + 0.5)) < 1e-6; if (major || true) pts.push(x, 0, z0 - 0.5, x, 0, z1 + 0.5); }
    for (let z = z0 - 0.5; z <= z1 + 0.5 + 1e-9; z += step) pts.push(x0 - 0.5, 0, z, x1 + 0.5, 0, z);
    const minor = new THREE.BufferGeometry(); minor.setAttribute('position', new THREE.Float32BufferAttribute(pts, 3));
    const mm = new THREE.LineBasicMaterial({ color: GRID, transparent: true, opacity: 0.9, depthWrite: false });
    const minorLines = new THREE.LineSegments(minor, mm);
    minorLines.position.y = y;
    this.helpers.add(minorLines);
    const maj = [];
    for (let x = x0 - 0.5; x <= x1 + 0.5 + 1e-9; x += 1) maj.push(x, 0, z0 - 0.5, x, 0, z1 + 0.5);
    for (let z = z0 - 0.5; z <= z1 + 0.5 + 1e-9; z += 1) maj.push(x0 - 0.5, 0, z, x1 + 0.5, 0, z);
    const mg = new THREE.BufferGeometry(); mg.setAttribute('position', new THREE.Float32BufferAttribute(maj, 3));
    const majorLines = new THREE.LineSegments(mg, new THREE.LineBasicMaterial({ color: 0x55595f }));
    majorLines.position.y = y;
    this.helpers.add(majorLines);
    this.gridLines = [minorLines, majorLines];
    const box = new THREE.LineSegments(new THREE.EdgesGeometry(new THREE.BoxGeometry(1, 1, 1)), new THREE.LineBasicMaterial({ color: ANCHOR }));
    box.position.set(0, 0.5, 0);
    this.helpers.add(box);
  }

  /** A habitat's boxes as outlines, in the fixture frame: [{min:[x,y,z], max:[x,y,z]}]. Part of the framed bounds. */
  addBoxes(boxes) {
    for (const b of boxes || []) {
      const size = [b.max[0] - b.min[0], b.max[1] - b.min[1], b.max[2] - b.min[2]];
      const e = new THREE.LineSegments(new THREE.EdgesGeometry(new THREE.BoxGeometry(...size)), new THREE.LineBasicMaterial({ color: HABITAT_BOX }));
      e.position.set((b.min[0] + b.max[0]) / 2, (b.min[1] + b.max[1]) / 2, (b.min[2] + b.max[2]) / 2);
      this.fixture.add(e);
    }
  }
  /** A small cross at a point (a stage row's seat point, which has no exhibit of its own). */
  addMarker(p) {
    const s = 0.06, pts = [p[0] - s, p[1], p[2], p[0] + s, p[1], p[2], p[0], p[1] - s, p[2], p[0], p[1] + s, p[2], p[0], p[1], p[2] - s, p[0], p[1], p[2] + s];
    const g = new THREE.BufferGeometry(); g.setAttribute('position', new THREE.Float32BufferAttribute(pts, 3));
    const m = new THREE.LineSegments(g, new THREE.LineBasicMaterial({ color: MARKER, depthTest: false }));
    m.renderOrder = 3;
    this.helpers.add(m);
  }

  /** Show one room-context group (or none). Groups are cached by the page, so nothing is disposed here. */
  /** clip = {focus:[x,y,z], margin, floorY}: where the room context's cutaway sits (see roomctx.js). */
  setContextClip(clip) { this.contextClip = clip; this.render(); }
  setContext(group) {
    for (const c of [...this.context.children]) this.context.remove(c);
    if (group) this.context.add(group);
    this.render();
  }

  /** The two-node exhibit of 4.2. Returns {outer, inner}. */
  makeExhibitNode(object) {
    const outer = new THREE.Object3D();
    const inner = new THREE.Object3D();
    inner.rotation.y = ENTITY_HALF_TURN_DEG * DEG;
    outer.add(inner);
    if (object) inner.add(object);
    this.exhibits.add(outer);
    return { outer, inner };
  }
  static placeOuter(outer, pos, rotDeg) {
    outer.position.set(pos[0], pos[1], pos[2]);
    outer.rotation.set(rotDeg.pitch * DEG, rotDeg.yaw * DEG, rotDeg.roll * DEG, 'YXZ');
    outer.scale.set(1, 1, 1);
    outer.updateMatrixWorld(true);
  }

  boundsOf(objs) {
    const b = new THREE.Box3();
    for (const o of objs) { o.updateMatrixWorld(true); b.expandByObject(o); }
    if (b.isEmpty()) b.set(new THREE.Vector3(-0.5, 0, -0.5), new THREE.Vector3(0.5, 1, 0.5));
    return b;
  }

  // ---- cameras ----
  setVisitor(feetY, target) {
    this.viewName = 'visitor';
    this.camera = this.persp; this.orbitOff();
    this.persp.fov = 60; this.persp.updateProjectionMatrix();
    this.visitor.pos.set(0, feetY + 1.6, 3);
    this.persp.position.copy(this.visitor.pos);
    this.persp.up.set(0, 1, 0);
    this.persp.lookAt(new THREE.Vector3(...target));
    const d = new THREE.Vector3(...target).sub(this.visitor.pos);
    this.visitor.yaw = Math.atan2(-d.x, -d.z); this.visitor.pitch = Math.atan2(d.y, Math.hypot(d.x, d.z));
    this.gizmo.camera = this.persp;
    this.orthoFrame = null;
    this.render();
  }
  /**
   * A visitor who stands back: perspective from the front, to the right and above (looking down about 28 degrees), at the distance that
   * fits `bounds` (used for fixtures whose seat hangs well outside them, so the fixture, the exhibit and what it
   * hangs from are all in the picture). Right-drag still looks around from there.
   */
  setFramed(bounds, dir = [0.5, 0.6, 1]) {
    this.viewName = 'visitor';
    this.camera = this.persp; this.orbitOff();
    this.persp.fov = 50; this.persp.updateProjectionMatrix();
    const sphere = bounds.getBoundingSphere(new THREE.Sphere());
    const d = new THREE.Vector3(...dir).normalize();
    const fit = Math.min(Math.sin(this.persp.fov / 2 * DEG), Math.sin(Math.atan(Math.tan(this.persp.fov / 2 * DEG) * (this.aspect || 1))));
    const dist = sphere.radius / fit * 1.04;
    this.visitor.pos.copy(sphere.center).addScaledVector(d, dist);
    this.persp.position.copy(this.visitor.pos);
    this.persp.up.set(0, 1, 0);
    this.persp.lookAt(sphere.center);
    const v = sphere.center.clone().sub(this.visitor.pos);
    this.visitor.yaw = Math.atan2(-v.x, -v.z); this.visitor.pitch = Math.atan2(v.y, Math.hypot(v.x, v.z));
    this.gizmo.camera = this.persp;
    this.orthoFrame = null;
    this.render();
  }
  bindVisitorLook() {
    let drag = null;
    const el = this.renderer.domElement;
    el.addEventListener('contextmenu', e => e.preventDefault());
    el.addEventListener('pointerdown', e => { if (this.viewName === 'visitor' && e.button === 2) { drag = { x: e.clientX, y: e.clientY, yaw: this.visitor.yaw, pitch: this.visitor.pitch }; el.setPointerCapture(e.pointerId); } });
    el.addEventListener('pointermove', e => {
      if (!drag) return;
      this.visitor.yaw = drag.yaw - (e.clientX - drag.x) * 0.005;
      this.visitor.pitch = Math.max(-1.4, Math.min(1.4, drag.pitch - (e.clientY - drag.y) * 0.005));
      const dir = new THREE.Vector3(-Math.sin(this.visitor.yaw) * Math.cos(this.visitor.pitch), Math.sin(this.visitor.pitch), -Math.cos(this.visitor.yaw) * Math.cos(this.visitor.pitch));
      this.persp.lookAt(this.persp.position.clone().add(dir));
      this.render();
    });
    el.addEventListener('pointerup', () => { drag = null; });
  }
  orbitOff() { this.orbit.enabled = false; }
  setOrbit(target, bounds) {
    this.viewName = 'orbit';
    this.camera = this.persp; this.persp.fov = 45; this.persp.updateProjectionMatrix();
    const t = new THREE.Vector3(...target);
    const size = bounds.getSize(new THREE.Vector3()).length() || 2;
    if (!this._orbitSet) this.persp.position.copy(t).add(new THREE.Vector3(size * 0.9, size * 0.6, size * 1.1));
    this.orbit.target.copy(t);
    this.orbit.enabled = true; this.orbit.update();
    this.gizmo.camera = this.persp;
    this.orthoFrame = null;
    this.render();
  }
  setOrtho(which, bounds) {
    this.viewName = which;
    this.camera = this.ortho; this.orbitOff();
    this.orthoFrame = { which, bounds: bounds.clone() };
    this.applyOrtho();
    this.gizmo.camera = this.ortho;
    this.render();
  }
  applyOrtho() {
    const { which, bounds } = this.orthoFrame;
    const c = bounds.getCenter(new THREE.Vector3()), s = bounds.getSize(new THREE.Vector3());
    let w, h;
    const cam = this.ortho;
    cam.up.set(0, 1, 0);
    if (which === 'front') { w = s.x; h = s.y; cam.position.set(c.x, c.y, c.z + 50); }
    else if (which === 'side') { w = s.z; h = s.y; cam.position.set(c.x + 50, c.y, c.z); }
    else { w = s.x; h = s.z; cam.up.set(0, 0, -1); cam.position.set(c.x, c.y + 50, c.z); }
    w *= 1.3; h *= 1.3; // 15 % margin each side
    if (w / h > this.aspect) h = w / this.aspect; else w = h * this.aspect;
    cam.left = -w / 2; cam.right = w / 2; cam.top = h / 2; cam.bottom = -h / 2; cam.near = 0.01; cam.far = 200;
    cam.lookAt(c); cam.updateProjectionMatrix();
  }

  /** model_render-like sheet: four 360 px tiles (three_quarter, front, right, back_three_quarter), fov 30, margin 1.12. */
  async renderSheet(object) {
    const W = 1480, H = 390, T = 360;
    this.frozen = true; // the sheet is drawn once; the editor's own redraws must not paint over it
    this.renderer.setPixelRatio(1);
    this.renderer.setSize(W, H, false);
    this.renderer.domElement.style.width = W + 'px'; this.renderer.domElement.style.height = H + 'px';
    this.ro.disconnect();
    const scene = new THREE.Scene();
    scene.add(object);
    const box = this.boundsOf([object]);
    const sphere = box.getBoundingSphere(new THREE.Sphere());
    // grid: one cell per block on y = 0
    const n = Math.ceil(sphere.radius + 2), g = [];
    for (let i = -n; i <= n; i++) { g.push(i, 0, -n, i, 0, n, -n, 0, i, n, 0, i); }
    const gg = new THREE.BufferGeometry(); gg.setAttribute('position', new THREE.Float32BufferAttribute(g.map(v => v + 0), 3));
    const grid = new THREE.LineSegments(gg, new THREE.LineBasicMaterial({ color: 0xa8abb0 }));
    grid.position.set(-0.5 + 0.5, 0, 0); scene.add(grid);
    const cam = new THREE.PerspectiveCamera(30, 1, 0.01, 500);
    const views = [[35, 22], [0, 0], [90, 0], [215, 22]];
    this.renderer.setScissorTest(true);
    this.renderer.setClearColor(0x1e1f22, 1);
    this.renderer.setViewport(0, 0, W, H); this.renderer.setScissor(0, 0, W, H); this.renderer.clear();
    this.renderer.setClearColor(VIEW_BG, 1);
    views.forEach(([yaw, pitch], i) => {
      const dist = sphere.radius * 1.12 / Math.sin(15 * DEG);
      const dir = new THREE.Vector3(Math.sin(yaw * DEG) * Math.cos(pitch * DEG), Math.sin(pitch * DEG), Math.cos(yaw * DEG) * Math.cos(pitch * DEG));
      cam.position.copy(sphere.center).addScaledVector(dir, dist);
      cam.lookAt(sphere.center); cam.updateProjectionMatrix();
      const x = 8 + i * 368;
      this.renderer.setViewport(x, H - 8 - T, T, T); this.renderer.setScissor(x, H - 8 - T, T, T);
      this.renderer.render(scene, cam);
    });
    this.renderer.setScissorTest(false);
    return { radius: sphere.radius, size: box.getSize(new THREE.Vector3()).toArray() };
  }
}
