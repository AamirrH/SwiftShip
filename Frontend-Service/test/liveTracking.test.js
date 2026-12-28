import { test } from "node:test";
import assert from "node:assert/strict";
import { newer, watchTracking } from "../src/lib/liveTracking.js";

test("REST and socket updates never rewind progress", () => {
  const recent = { updatedAt: "2026-12-28T12:00:00Z" };
  const old = { updatedAt: Date.parse(recent.updatedAt) / 1000 - 1 };
  assert.equal(newer(recent, old), recent);
  assert.equal(newer(old, recent), recent);
  assert.equal(newer(recent, {}), recent);
});

test("late REST geometry and partial socket frames preserve the same order's road", () => {
  const initial = { orderNumber: 7, selectedRouteId: 1, routeGeometry: "??A??A", updatedAt: 100 };
  const frame = { orderNumber: 7, remainingDistanceKm: 2, routeGeometry: null, updatedAt: 105 };
  for (const result of [newer(initial, frame), newer(frame, initial)]) {
    assert.equal(result.routeGeometry, initial.routeGeometry);
    assert.equal(result.remainingDistanceKm, 2);
  }
  assert.equal(newer(initial, { ...frame, orderNumber: 8 }).routeGeometry, null);
  assert.equal(newer(initial, { ...frame, selectedRouteId: 2 }).routeGeometry, null);
});

test("silent sockets trigger REST recovery and reconnect without leaking between orders", async () => {
  const tasks = new Map();
  const clock = {
    setTimeout(fn, delay) { tasks.set(fn, delay); return fn; },
    clearTimeout(fn) { tasks.delete(fn); },
  };
  function run(delay) {
    const [fn] = [...tasks].find(([, ms]) => ms === delay);
    tasks.delete(fn);
    fn();
  }
  const sockets = [], seen = [], statuses = [];
  const sample = { orderNumber: 1, updatedAt: 1735000000 };
  const stop = watchTracking({
    connectTracking() {
      const socket = { close() { this.onclose(); } };
      sockets.push(socket);
      return socket;
    },
    async getTracking() { return sample; },
  }, 1, value => seen.push(value), status => statuses.push(status), clock);
  const frame = { data: JSON.stringify(sample) };
  sockets[0].onmessage({ data: JSON.stringify({ ...sample, orderNumber: 2 }) });
  assert.equal(seen.length, 0);
  sockets[0].onmessage(frame);
  run(18000);
  await Promise.resolve();
  assert.equal(seen.length, 2);
  run(1000);
  sockets[0].onmessage(frame);
  sockets[1].onmessage(frame);
  assert.equal(seen.length, 3);
  assert.deepEqual(statuses, ["live", "reconnecting", "live"]);
  stop();
  assert.equal(tasks.size, 0);
});
