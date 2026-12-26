import { useEffect, useMemo, useRef, useState } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { Home, LocateFixed, Truck, Warehouse } from "lucide-react";
import { divIcon, latLng } from "leaflet";
import { MapContainer, Marker, Polyline, TileLayer, Tooltip } from "react-leaflet";
import polyline from "@mapbox/polyline";
import "leaflet/dist/leaflet.css";

function pin(Icon, type) {
  return divIcon({
    className: "delivery-pin " + type,
    html: renderToStaticMarkup(<Icon size={20} />),
    iconSize: [38, 38],
    iconAnchor: [19, 19],
  });
}

const originIcon = pin(Warehouse, "warehouse");
const homeIcon = pin(Home, "destination");
const driverIcon = pin(Truck, "driver");

function coordinate(lat, lng) {
  return Number.isFinite(lat) && Math.abs(lat) <= 90 && Number.isFinite(lng) && Math.abs(lng) <= 180
    ? [lat, lng] : null;
}

function roadPath(encoded) {
  // Reject incomplete coordinate pairs before decoding variable-length ORS deltas.
  if (typeof encoded !== "string" || !/^(?:[_-~]{0,5}[?-^][_-~]{0,5}[?-^]){2,}$/.test(encoded)) return null;
  const points = polyline.decode(encoded);
  if (!points.every(([lat, lng]) => coordinate(lat, lng))) return null;
  const distances = [0];
  for (let i = 1; i < points.length; i++) {
    distances.push(distances[i - 1] + latLng(points[i - 1]).distanceTo(points[i]));
  }
  return distances.at(-1) > 0 ? { points, distances } : null;
}

function splitRoad({ points, distances }, progress) {
  const target = distances.at(-1) * progress;
  let i = 1;
  while (i < points.length - 1 && distances[i] <= target) i++;
  const fraction = (target - distances[i - 1]) / (distances[i] - distances[i - 1] || 1);
  const point = points[i - 1].map((start, axis) => start + (points[i][axis] - start) * fraction);
  return { point, done: [...points.slice(0, i), point], ahead: [point, ...points.slice(i)] };
}

function useAnimatedProgress(target) {
  const [value, setValue] = useState(target);
  const previous = useRef(target);
  useEffect(() => {
    const from = previous.current;
    if (target <= from || window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      previous.current = target;
      setValue(target);
      return;
    }
    const start = performance.now();
    let frame;
    function step(now) {
      const t = Math.min(1, Math.max(0, (now - start) / 1200));
      previous.current = t === 1 ? target : from + (target - from) * t;
      setValue(previous.current);
      if (t < 1) frame = requestAnimationFrame(step);
    }
    frame = requestAnimationFrame(step);
    return () => cancelAnimationFrame(frame);
  }, [target]);
  return value;
}

export function TrackingMap({ tracking }) {
  const warehouse = coordinate(tracking.warehouseLatitude, tracking.warehouseLongitude);
  const home = coordinate(tracking.customerLatitude, tracking.customerLongitude);
  const driver = coordinate(tracking.currentLatitude, tracking.currentLongitude);
  const road = useMemo(() => roadPath(tracking.routeGeometry), [tracking.routeGeometry]);
  const delivered = tracking.trackingStatus === "DELIVERED";
  const progress = delivered ? 1 : tracking.totalDistanceKm > 0 && tracking.remainingDistanceKm != null
    ? Math.min(1, Math.max(0, 1 - tracking.remainingDistanceKm / tracking.totalDistanceKm)) : 0;
  if (!warehouse || !home) {
    return <div className="tracking-map map-waiting" role="status">
      <Warehouse size={32} />
      {tracking.orderNumber ? "The map will appear once a warehouse is assigned." : "Select an order to view its route."}
    </div>;
  }
  return <DeliveryMap key={tracking.orderNumber} {...{ warehouse, home, driver, road, progress, delivered }} />;
}

function DeliveryMap({ warehouse, home, driver, road, progress, delivered }) {
  const map = useRef(null);
  const [tileError, setTileError] = useState(false);
  const animated = useAnimatedProgress(progress);
  const route = road && splitRoad(road, animated);
  const position = delivered ? home : route && animated !== progress ? route.point : driver;
  const bounds = [warehouse, home, ...(road?.points ?? []), ...(driver ? [driver] : [])];
  const options = { padding: [42, 42], maxZoom: 16 };

  return (
    <div className="tracking-map">
      <MapContainer ref={map} bounds={bounds} boundsOptions={options} scrollWheelZoom={false} zoomAnimation={false}
        className="delivery-map" aria-label="Delivery route">
        <TileLayer url="https://tile.openstreetmap.org/{z}/{x}/{y}.png"
          attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
          eventHandlers={{ tileerror: () => setTileError(true), tileload: () => setTileError(false) }} />
        {route ? <>
          <Polyline positions={road.points} color="white" weight={9} />
          <Polyline positions={route.done} color="#65758a" weight={5} />
          <Polyline positions={route.ahead} color="#1961dd" weight={5} />
        </> : <Polyline positions={[warehouse, home]} color="#53667a" dashArray="6 9" weight={4} />}
        <Marker position={warehouse} icon={originIcon} title="Warehouse"><Tooltip>Warehouse</Tooltip></Marker>
        <Marker position={home} icon={homeIcon} title="Delivery address"><Tooltip>Delivery address</Tooltip></Marker>
        {position && !delivered && <Marker position={position} icon={driverIcon} title="Driver" zIndexOffset={1000}>
          <Tooltip>Driver</Tooltip>
        </Marker>}
      </MapContainer>
      <div className="map-toolbar">
        <strong>{delivered ? "Delivered" : Math.floor(progress * 100) + "% complete"}</strong>
        {driver && !delivered && <button type="button" onClick={() => map.current.setView(position, 16)}>
          <LocateFixed size={16} /> Find driver
        </button>}
        <button type="button" onClick={() => map.current.fitBounds(bounds, options)}>Full route</button>
      </div>
      {!road && <p className="map-note">Road route unavailable. The dashed line shows an estimate.</p>}
      {tileError && <p className="map-note" role="status">Street tiles are temporarily unavailable.</p>}
    </div>
  );
}
