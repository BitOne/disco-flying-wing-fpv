/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  CLEAR_RADIUS, DETAIL_RADIUS, HOME, HOUSE_SIZE, PLACE, STRIP, blocksObj, buildings, fields, footprint, ground, groundModel,
  houseFor, inside, kindModel, kinds, layerObj, layout, local, rect, ribbon, rng, roadDistance, slug, triangulate, world,
} from '../src/gazebo-world.ts';

test('the layout is the same on every run', () => {
  assert.deepEqual(layout(), layout());
  const r = rng(1);
  const a = [r(), r()];
  const s = rng(1);
  assert.deepEqual(a, [s(), s()]);
});

test('the world sits on the Maisonnay extract, its origin the take-off field', () => {
  assert.deepEqual(local(HOME[0], HOME[1]), [0, 0]);
  const [x, y] = local(PLACE.mast!.at[0], PLACE.mast!.at[1]);
  assert.equal(PLACE.mast!.height, 330);
  assert.ok(x > 200 && x < 300 && y > -800 && y < -700, `mast at ${x.toFixed(0)},${y.toFixed(0)}`);
  assert.ok(PLACE.roads.length > 300 && PLACE.buildings.length > 1000);
});

test('the take-off area is clear and names are unique', () => {
  const objects = layout();
  assert.ok(objects.length > 150);
  for (const o of objects) assert.ok(Math.hypot(o.x, o.y) > CLEAR_RADIUS, o.name);
  assert.equal(new Set(objects.map((o) => o.name)).size, objects.length);
  for (let y = -50; y <= 300; y += 25) assert.ok(roadDistance(0, y, 30) > STRIP[1], `road on the strip at ${y}`);
});

test('only the main buildings: houses near the field, blocks for the big ones', () => {
  const { houses, blocks } = buildings();
  assert.ok(houses.length > 20 && houses.length < 80, `${houses.length} houses`);
  assert.ok(blocks.length > 50 && blocks.length < 400, `${blocks.length} blocks`);
  for (const h of houses) assert.ok(Math.hypot(h.cx, h.cy) < DETAIL_RADIUS);
  assert.ok(houses.length + blocks.length < PLACE.buildings.length / 4);
});

test('a house model fits the real footprint, turned along its longest wall', () => {
  const f = footprint(rect(100, 50, 16, 12, 0.5));
  assert.ok(Math.abs(f.cx - 100) < 0.01 && Math.abs(f.cy - 50) < 0.01);
  assert.ok(Math.abs(f.length - 16) < 0.01 && Math.abs(f.width - 12) < 0.01);
  assert.ok(Math.abs(Math.sin(f.yaw - 0.5)) < 0.01);
  assert.ok(Math.abs(f.area - 192) < 0.1);
  const h = houseFor(f);
  const [l, w] = HOUSE_SIZE[h.kind]!;
  assert.ok(Math.abs(l * h.scale - 16) + Math.abs(w * h.scale - 12) < 5, h.name);
});

test('the world has the Disco, the camera system, the mast and Fuel models', () => {
  const sdf = world(HOME[0], HOME[1], HOME[2]);
  assert.match(sdf, /model:\/\/disco_zephyr/);
  assert.match(sdf, /gz-sim-sensors-system/);
  assert.match(sdf, /<latitude_deg>46.19976<\/latitude_deg>/);
  assert.match(sdf, /model:\/\/fuel_oak_tree/);
  assert.match(sdf, /model:\/\/fuel_house_\d_\d+/);
  assert.match(sdf, /<model name="radio_mast">/);
  assert.equal((sdf.match(/<visual name="guy_/g) ?? []).length, 9);
  assert.doesNotMatch(sdf, /hill_|farm/);
});

test('every placed model has a wrapper with Fuel files and PBR textures', () => {
  const all = new Set(kinds().map((k) => k.model));
  for (const o of layout()) assert.ok(all.has(o.model), o.model);
  const oak = kindModel(kinds().find((k) => k.model === 'Oak tree')!);
  assert.match(oak, /openrobotics\/models\/oak%20tree\/7\/files\/meshes\/oak_tree.dae/);
  assert.match(oak, /<albedo_map>[^<]*branch_diffuse.png<\/albedo_map>/);
  assert.match(oak, /<submesh><name>Bark<\/name><\/submesh>/);
  const house = kinds().find((k) => k.fuel === 'House 1')!;
  assert.match(kindModel(house), /openrobotics\/models\/house%201\/3\/files\/meshes\/house_1.dae/);
  assert.match(kindModel(house), new RegExp(`<scale>${house.scale} ${house.scale} ${house.scale}</scale>`));
  assert.equal(slug('House 1 130'), 'fuel_house_1_130');
});

test('the ground is textured layers of flat meshes with repeating UVs', () => {
  const layers = ground();
  const meadow = layers.find((l) => l.name === 'meadow')!;
  const obj = layerObj(meadow);
  assert.match(obj, /^v -10000.00 -10000.00 0$/m);
  assert.match(obj, /^vt -833.3333 -833.3333$/m);
  assert.match(obj, /^f 1\/1\/1 2\/2\/1 3\/3\/1$/m);
  const sdf = groundModel();
  for (const l of layers) assert.match(sdf, new RegExp(`meshes/${l.name}.obj`));
  assert.match(sdf, /<albedo_map>\/opt\/disco-textures\/Grass004.jpg<\/albedo_map>/);
  assert.match(sdf, /meshes\/buildings_walls.obj/);
  assert.doesNotMatch(sdf, /<collision name="buildings_/);
  assert.doesNotMatch(sdf, /<collision name="block_/);
  for (const name of ['woods', 'water', 'villages', 'roads', 'tracks', 'strip']) {
    assert.ok(layers.find((l) => l.name === name)!.polys.length > 0, name);
  }
  assert.ok(fields().length > 300);
  assert.ok(new Set(fields().map((f) => f.surface)).size >= 4);
});

test('concave polygons are cut into triangles that cover them', () => {
  const l: [number, number][] = [[0, 0], [10, 0], [10, 10], [5, 3], [0, 10]];
  const tris = triangulate(l);
  assert.equal(tris.length, 3);
  const area = tris.reduce((a, [i, j, k]) => {
    const [ax, ay] = l[i]!;
    const [bx, by] = l[j]!;
    const [cx, cy] = l[k]!;
    return a + ((bx - ax) * (cy - ay) - (by - ay) * (cx - ax)) / 2;
  }, 0);
  assert.equal(area, 65);
  assert.ok(!inside(5, 8, l) && inside(2, 2, l));
});

test('polygons are drawn facing up whatever their winding', () => {
  const cw = layerObj({ name: 't', surface: 'dirt', tile: 1, z: 0, polys: [rect(0, 0, 2, 2).reverse()] });
  const v = [...cw.matchAll(/^v (\S+) (\S+)/gm)].map((m) => [Number(m[1]), Number(m[2])]);
  const f = cw.match(/^f (\d+)\/\S* (\d+)\/\S* (\d+)\//m)!.slice(1).map((i) => v[Number(i) - 1]!);
  const [a, b, c] = [f[0]!, f[1]!, f[2]!];
  assert.ok((b[0]! - a[0]!) * (c[1]! - a[1]!) - (b[1]! - a[1]!) * (c[0]! - a[0]!) > 0);
});

test('roads are quads along their line, blocks are boxes with walls facing out', () => {
  const quads = ribbon([[0, 0], [10, 0], [10, 10]], 4);
  assert.equal(quads.length, 2);
  assert.deepEqual(quads[0]![0], [-1, -2]);
  const walls = blocksObj([{ cx: 0, cy: 0, length: 10, width: 6, yaw: 0, area: 60, height: 5 }], 'walls');
  assert.equal((walls.match(/^f /gm) ?? []).length, 8);
  assert.match(walls, /^vn 0.0000 -1.0000 0$/m);
  const roofs = blocksObj([{ cx: 0, cy: 0, length: 10, width: 6, yaw: 0, area: 60, height: 5 }], 'roofs');
  assert.match(roofs, /^v 5.00 3.00 5$/m);
});
