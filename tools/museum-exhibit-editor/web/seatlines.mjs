#!/usr/bin/env node
// Prints the museum's explicit seat lines in the format of design 5.3, computed by web/museum_math.js.
//   node tools/museum-exhibit-editor/web/seatlines.mjs [--resources <src/main/resources>] [--modules <modules.json>]
//        [--from-dump <museum_seats.jsonl>] [--level2 auto|on|off] [--out <file>]
// It ports no Java-only rule: no spare seats, no habitat homes, no room placement (origin/turn come from --modules or
// --from-dump; without either every room is printed in its own frame, origin [0,0,0], turn 0).
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { seatRecords, formatSeatLine, byId } from './museum_math.js';

const MUSEUM_REL = path.join('src', 'main', 'resources', 'Server', 'Aetherhaven', 'Museum');
export const POSES_MARKER = 'src/main/java/com/hexvane/aetherhaven/museum/MuseumPoses.java';

const readJson = f => JSON.parse(fs.readFileSync(f, 'utf8').replace(/^﻿/, ''));
const jsonFiles = dir => (fs.existsSync(dir) ? fs.readdirSync(dir).filter(n => n.toLowerCase().endsWith('.json')).sort() : []);

/** Museum folder from a --resources value (src/main/resources, or the Museum folder itself), or by walking up. */
export function findMuseum(resources, from = path.dirname(fileURLToPath(import.meta.url))) {
  if (resources) {
    const direct = path.resolve(resources);
    if (fs.existsSync(path.join(direct, 'Fixtures'))) return direct;
    const m = path.join(direct, 'Server', 'Aetherhaven', 'Museum');
    if (fs.existsSync(m)) return m;
    throw new Error('no Server/Aetherhaven/Museum under ' + direct);
  }
  let dir = path.resolve(from);
  for (;;) {
    const m = path.join(dir, MUSEUM_REL);
    if (fs.existsSync(m)) return m;
    const up = path.dirname(dir);
    if (up === dir) throw new Error('could not find ' + MUSEUM_REL + ' above ' + from);
    dir = up;
  }
}
/** The repository root that owns a Museum folder: Museum -> Aetherhaven -> Server -> resources -> main -> src -> repo. */
export function repoOf(museum) {
  return path.resolve(museum, '..', '..', '..', '..', '..', '..');
}
export function posesRead(museum) {
  return fs.existsSync(path.join(repoOf(museum), ...POSES_MARKER.split('/')));
}

/** Everything the seat loop needs, from the files. */
export function loadMuseum(museum) {
  const kinds = {};
  for (const n of jsonFiles(path.join(museum, 'Fixtures'))) {
    const d = readJson(path.join(museum, 'Fixtures', n));
    kinds[d.kind || n.replace(/\.json$/i, '')] = d;
  }
  const rooms = jsonFiles(path.join(museum, 'Rooms')).map(n => readJson(path.join(museum, 'Rooms', n)));
  // Exhibit scale/seatOffset/yawOffset from wings and Exhibits files (none is set today; read so they are not lost).
  const exhibitsByItem = {};
  for (const sub of ['Wings', 'Exhibits']) {
    for (const n of jsonFiles(path.join(museum, sub))) {
      const d = readJson(path.join(museum, sub, n));
      for (const e of Array.isArray(d.exhibits) ? d.exhibits : []) {
        if (!e || typeof e.itemId !== 'string') continue;
        if (e.scale != null || e.seatOffset != null || e.yawOffset != null) {
          exhibitsByItem[e.itemId] = { scale: e.scale || 0, seatOffset: e.seatOffset || null, yawOffset: e.yawOffset || 0 };
        }
      }
    }
  }
  // Level 2: Poses/*.json in the mod, sorted by name, first (kind, itemId) wins.
  const entries = new Map();
  for (const n of jsonFiles(path.join(museum, 'Poses'))) {
    const d = readJson(path.join(museum, 'Poses', n));
    for (const e of Array.isArray(d.poses) ? d.poses : []) {
      if (!e || typeof e.kind !== 'string' || typeof e.itemId !== 'string') continue;
      const key = e.kind + '|' + e.itemId;
      if (!entries.has(key)) entries.set(key, e);
    }
  }
  return { kinds, rooms, exhibitsByItem, entries };
}

export function modulesFromDump(file) {
  const modules = {};
  for (const raw of fs.readFileSync(file, 'utf8').split(/\r?\n/)) {
    if (!raw.trim()) continue;
    let o; try { o = JSON.parse(raw); } catch { continue; }
    if (!o || o.header || typeof o.id !== 'string') continue;
    const room = o.id.split('/')[0];
    if (!modules[room] && Array.isArray(o.origin)) modules[room] = { origin: o.origin, turn: o.turn || 0 };
  }
  return modules;
}

/** {seat id: way} from a seat dump: the server's own way per seat, which wins over the kind's `show` (design 5.4). */
export function waysFromDump(file) {
  const ways = {};
  for (const raw of fs.readFileSync(file, 'utf8').split(/\r?\n/)) {
    if (!raw.trim()) continue;
    let o; try { o = JSON.parse(raw); } catch { continue; }
    if (o && !o.header && typeof o.id === 'string' && typeof o.way === 'string') ways[o.id] = o.way;
  }
  return ways;
}

export function seatLines({ resources, modules = {}, level2 = 'auto', ways = null } = {}) {
  const museum = findMuseum(resources);
  const m = loadMuseum(museum);
  const apply = level2 === 'on' || (level2 === 'auto' && posesRead(museum));
  const recs = [];
  for (const room of m.rooms) recs.push(...seatRecords(room, m.kinds, m.exhibitsByItem, apply ? m.entries : null, {}, modules, ways));
  recs.sort(byId);
  return { museum, records: recs, lines: recs.map(formatSeatLine), level2Applied: apply };
}

function parseArgs(argv) {
  const a = { level2: 'auto' };
  for (let i = 0; i < argv.length; i++) {
    const k = argv[i], v = argv[i + 1];
    if (k === '--resources') { a.resources = v; i++; }
    else if (k === '--modules') { a.modules = v; i++; }
    else if (k === '--from-dump') { a.dump = v; i++; }
    else if (k === '--level2') { a.level2 = v; i++; }
    else if (k === '--out') { a.out = v; i++; }
    else throw new Error('unknown argument ' + k);
  }
  if (!['auto', 'on', 'off'].includes(a.level2)) throw new Error('--level2 must be auto, on or off');
  return a;
}

function main() {
  const a = parseArgs(process.argv.slice(2));
  let modules = {};
  let ways = null;
  if (a.dump) { modules = modulesFromDump(a.dump); ways = waysFromDump(a.dump); }
  if (a.modules) modules = { ...modules, ...readJson(a.modules) };
  const { lines } = seatLines({ resources: a.resources, modules, level2: a.level2, ways });
  const text = lines.join('\n') + '\n';
  if (a.out) fs.writeFileSync(a.out, text, 'utf8'); else process.stdout.write(text);
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  try { main(); } catch (e) { process.stderr.write('seatlines: ' + e.message + '\n'); process.exit(2); }
}
