import { test } from "node:test";
import assert from "node:assert/strict";
import polyline from "@mapbox/polyline";
import { roadPath, splitRoad } from "../src/components/tracking/road.js";

test("a truck turns at the corner and splits the highlight at its position", () => {
  const road = roadPath(polyline.encode([[0, 0], [0, 0], [0, 1], [3, 1]]));
  const east = splitRoad(road, 0.125);
  assert.equal(east.heading, 0);
  assert.deepEqual(east.point, [0, 0.5]);
  const north = splitRoad(road, 0.5);
  assert.equal(north.heading, -90);
  assert.ok(Math.abs(north.point[0] - 1) < 1e-8);
  assert.equal(north.point[1], 1);
  assert.deepEqual(north.done.at(-1), north.ahead[0]);
  assert.deepEqual(splitRoad(road, 1).point, [3, 1]);
});

test("invalid geometry never creates a straight shortcut", () => {
  for (const invalid of [null, "????", "??A?_", "!", polyline.encode([[95, 8], [94, 8]])]) {
    assert.equal(roadPath(invalid), null);
  }
});
