/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 *
 * Downloads, from OpenStreetMap's Overpass API, what the Gazebo world takes
 * from the real place around the take-off field (gazebo-world.ts): roads
 * and tracks, buildings of at least MIN_BUILDING_M2, woods, meadows,
 * farmland, villages, water, rivers, hedges and the radio mast. Writes a
 * compact extract, in degrees, to rig/sim/gazebo/osm/<name>.json:
 *
 *   node src/osm-fetch.ts ../gazebo/osm/maisonnay.json 46.19976 -0.05614 3500
 *
 * The data is OpenStreetMap's (© OpenStreetMap contributors, ODbL 1.0).
 */

const SERVERS = [
  'https://overpass-api.de/api/interpreter',
  'https://overpass.private.coffee/api/interpreter',
  'https://overpass.kumi.systems/api/interpreter',
];

export const MIN_BUILDING_M2 = 40;

export type LatLon = [number, number];

export interface Extract {
  source: string;
  licence: string;
  centre: LatLon;
  mast: { at: LatLon; height: number } | null;
  roads: { kind: string; line: LatLon[] }[];
  buildings: { kind: string; ring: LatLon[] }[];
  areas: { kind: string; ring: LatLon[] }[];
  hedges: LatLon[][];
  rivers: { kind: string; line: LatLon[] }[];
}

interface Element {
  type: 'node' | 'way' | 'relation';
  lat?: number;
  lon?: number;
  tags?: Record<string, string>;
  geometry?: ({ lat: number; lon: number } | null)[];
  members?: { type: string; role: string; geometry?: { lat: number; lon: number }[] }[];
}

const round = (v: number) => Math.round(v * 1e6) / 1e6;

function pts(g: { lat: number; lon: number }[] | undefined): LatLon[] {
  return (g ?? []).filter(Boolean).map((p) => [round(p.lat), round(p.lon)]);
}

/** Area of a ring in square metres (flat, near its first point). */
export function ringArea(ring: LatLon[]): number {
  if (ring.length < 3) return 0;
  const [lat0, lon0] = ring[0]!;
  const k = (6378137 * Math.PI) / 180;
  const c = Math.cos((lat0 * Math.PI) / 180);
  const xy = ring.map(([la, lo]) => [(lo - lon0) * c * k, (la - lat0) * k] as const);
  let a = 0;
  for (let i = 0; i < xy.length; i++) {
    const [x1, y1] = xy[i]!;
    const [x2, y2] = xy[(i + 1) % xy.length]!;
    a += x1 * y2 - x2 * y1;
  }
  return Math.abs(a) / 2;
}

/** Joins a multipolygon's outer ways, which may be split, into closed rings. */
export function joinRings(ways: LatLon[][]): LatLon[][] {
  const left = ways.filter((w) => w.length >= 2).map((w) => [...w]);
  const out: LatLon[][] = [];
  const same = (a: LatLon, b: LatLon) => a[0] === b[0] && a[1] === b[1];
  while (left.length > 0) {
    let ring = left.shift()!;
    let grown = true;
    while (!same(ring[0]!, ring[ring.length - 1]!) && grown) {
      grown = false;
      for (let i = 0; i < left.length; i++) {
        const w = left[i]!;
        const end = ring[ring.length - 1]!;
        if (same(w[0]!, end)) ring = ring.concat(w.slice(1));
        else if (same(w[w.length - 1]!, end)) ring = ring.concat([...w].reverse().slice(1));
        else continue;
        left.splice(i, 1);
        grown = true;
        break;
      }
    }
    if (same(ring[0]!, ring[ring.length - 1]!) && ring.length >= 4) out.push(ring.slice(0, -1));
  }
  return out;
}

/** The kind of area a tag set is, or null. */
export function areaKind(t: Record<string, string>): string | null {
  if (t['natural'] === 'water' || t['landuse'] === 'reservoir' || t['landuse'] === 'basin') return 'water';
  if (t['landuse'] === 'forest' || t['natural'] === 'wood' || t['natural'] === 'scrub') return 'wood';
  if (t['landuse'] === 'meadow' || t['landuse'] === 'grass') return 'meadow';
  if (t['landuse'] === 'farmland' || t['landuse'] === 'vineyard' || t['landuse'] === 'orchard') return 'farmland';
  if (['residential', 'farmyard', 'industrial', 'commercial', 'cemetery', 'religious', 'allotments'].includes(t['landuse'] ?? '')) return 'village';
  return null;
}

/** The Overpass answer to the extract. */
export function extract(elements: Element[], centre: LatLon): Extract {
  const out: Extract = {
    source: 'OpenStreetMap (Overpass API), rig/sim/bridge/src/osm-fetch.ts',
    licence: '© OpenStreetMap contributors, ODbL 1.0 (openstreetmap.org/copyright)',
    centre, mast: null, roads: [], buildings: [], areas: [], hedges: [], rivers: [],
  };
  let tallest = 0;
  for (const e of elements) {
    const t = e.tags ?? {};
    if (t['man_made'] === 'mast' && e.type === 'node') {
      const h = parseFloat(t['height'] ?? '0');
      if (h > tallest) {
        tallest = h;
        out.mast = { at: [round(e.lat!), round(e.lon!)], height: h };
      }
      continue;
    }
    if (e.type === 'way') {
      const line = pts(e.geometry as { lat: number; lon: number }[]);
      if (line.length < 2) continue;
      const closed = line.length >= 4 && line[0]![0] === line[line.length - 1]![0] && line[0]![1] === line[line.length - 1]![1];
      if (t['highway']) out.roads.push({ kind: t['highway'], line });
      else if (t['building'] && closed) {
        const ring = line.slice(0, -1);
        if (ringArea(ring) >= MIN_BUILDING_M2) out.buildings.push({ kind: t['building'], ring });
      } else if (t['barrier'] === 'hedge') out.hedges.push(line);
      else if (t['waterway']) out.rivers.push({ kind: t['waterway'], line });
      else if (closed) {
        const kind = areaKind(t);
        if (kind) out.areas.push({ kind, ring: line.slice(0, -1) });
      }
    } else if (e.type === 'relation') {
      const kind = areaKind(t);
      if (!kind) continue;
      const outers = (e.members ?? []).filter((m) => m.type === 'way' && m.role !== 'inner').map((m) => pts(m.geometry));
      for (const ring of joinRings(outers)) out.areas.push({ kind, ring });
    }
  }
  return out;
}

/** The Overpass query for a box of half size [half] metres around [centre]. */
export function query(centre: LatLon, half: number): string {
  const dLat = half / 111320;
  const dLon = half / (111320 * Math.cos((centre[0] * Math.PI) / 180));
  const b = [centre[0] - dLat, centre[1] - dLon, centre[0] + dLat, centre[1] + dLon].map((v) => v.toFixed(5)).join(',');
  return `[out:json][timeout:120];(node["man_made"="mast"](${b});way["highway"](${b});way["building"](${b});` +
    `nwr["landuse"](${b});nwr["natural"~"^(wood|water|scrub)$"](${b});way["waterway"](${b});way["barrier"="hedge"](${b}););out geom;`;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const { mkdirSync, writeFileSync } = await import('node:fs');
  const { dirname } = await import('node:path');
  const [file, lat, lon, half] = process.argv.slice(2);
  if (!file || !lat || !lon) throw new Error('usage: osm-fetch.ts <out.json> <lat> <lon> [half size, m]');
  const centre: LatLon = [Number(lat), Number(lon)];
  const body = new URLSearchParams({ data: query(centre, Number(half ?? 3500)) });
  let answer: { elements: Element[] } | null = null;
  for (let round = 0; round < 5 && !answer; round++) {
    if (round > 0) await new Promise((r) => setTimeout(r, 15000 * 2 ** (round - 1)));
    for (const url of SERVERS) {
      const res = await fetch(url, { method: 'POST', body, headers: { 'User-Agent': 'disco-fpv-sim-world' } }).catch(() => null);
      if (res?.ok && (res.headers.get('content-type') ?? '').includes('json')) {
        answer = await res.json() as { elements: Element[] };
        break;
      }
      console.error(`${url}: ${res ? res.status : 'no answer'}`);
    }
  }
  if (!answer) throw new Error('no Overpass server answered: try again later');
  const x = extract(answer.elements, centre);
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, JSON.stringify(x) + '\n');
  console.log(`${file}: ${x.roads.length} roads, ${x.buildings.length} buildings, ${x.areas.length} areas, ` +
    `${x.hedges.length} hedges, ${x.rivers.length} rivers, mast ${x.mast ? x.mast.height + ' m' : 'none'}`);
}
