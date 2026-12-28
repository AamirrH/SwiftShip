import polyline from "@mapbox/polyline";

export function coordinate(lat, lng) {
  return Number.isFinite(lat) && Math.abs(lat) <= 90 && Number.isFinite(lng) && Math.abs(lng) <= 180
    ? [lat, lng] : null;
}

const rad = Math.PI / 180;

export function roadPath(encoded) {
  if (typeof encoded !== "string" || !/^(?:[_-~]{0,5}[?-^][_-~]{0,5}[?-^]){2,}$/.test(encoded)) return null;
  const points = [];
  const distances = [];
  for (const [lat, lng] of polyline.decode(encoded)) {
    if (!coordinate(lat, lng)) return null;
    const previous = points.at(-1);
    let distance = 0;
    if (previous) {
      const [y, x] = previous;
      const a = Math.sin((lat - y) * rad / 2) ** 2
        + Math.cos(y * rad) * Math.cos(lat * rad) * Math.sin((lng - x) * rad / 2) ** 2;
      distance = 2 * Math.asin(Math.min(1, Math.sqrt(a)));
      if (distance === 0) continue;
    }
    distances.push((distances.at(-1) ?? 0) + distance);
    points.push([lat, lng]);
  }
  return points.length > 1 ? { points, distances } : null;
}

export function splitRoad({ points, distances }, progress) {
  const target = distances.at(-1) * Math.min(1, Math.max(0, progress));
  let low = 1, high = points.length - 1;
  while (low < high) {
    const mid = Math.floor((low + high) / 2);
    if (distances[mid] <= target) low = mid + 1;
    else high = mid;
  }
  const start = points[low - 1], end = points[low];
  const fraction = (target - distances[low - 1]) / (distances[low] - distances[low - 1]);
  const point = start.map((value, axis) => value + (end[axis] - value) * fraction);
  // The truck glyph faces east. Adjust longitude for latitude before rotating it.
  const heading = Math.atan2(start[0] - end[0], (end[1] - start[1]) * Math.cos(point[0] * rad)) / rad;
  return { point, heading, done: [...points.slice(0, low), point], ahead: [point, ...points.slice(low)] };
}
