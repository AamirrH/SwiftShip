import { useEffect, useMemo, useRef, useState } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { Home, LocateFixed, Truck, Warehouse } from "lucide-react";
import { divIcon } from "leaflet";
import { MapContainer, Marker, Polyline, TileLayer, Tooltip, useMapEvent } from "react-leaflet";
import { coordinate, roadPath, splitRoad } from "./road.js";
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

function useAnimatedProgress(target, moving) {
  const [value, setValue] = useState(target);
  const previous = useRef(target);
  useEffect(() => {
    const from = previous.current;
    if (!moving || target <= from || window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      previous.current = target;
      setValue(target);
      return;
    }
    const start = performance.now();
    let frame;
    function step(now) {
      const t = Math.min(1, Math.max(0, (now - start) / 5000));
      previous.current = t === 1 ? target : from + (target - from) * t;
      setValue(previous.current);
      if (t < 1) frame = requestAnimationFrame(step);
    }
    frame = requestAnimationFrame(step);
    return () => cancelAnimationFrame(frame);
  }, [target, moving]);
  return value;
}

export function TrackingMap({ tracking }) {
  const warehouse = coordinate(tracking.warehouseLatitude, tracking.warehouseLongitude);
  const home = coordinate(tracking.customerLatitude, tracking.customerLongitude);
  const moving = tracking.trackingStatus === "IN_TRANSIT";
  const reported = coordinate(tracking.currentLatitude, tracking.currentLongitude);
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
  return <DeliveryMap key={tracking.orderNumber} {...{ warehouse, home, reported, moving, road, progress, delivered }} />;
}

function FollowDriver({ position, setFollowing }) {
  const map = useMapEvent("dragstart", () => setFollowing(false));
  useEffect(() => {
    // Only recenter when the truck leaves the central third of the viewport.
    if (!map.getBounds().pad(-1 / 3).contains(position)) {
      map.panTo(position, { animate: false });
    }
  }, [map, position]);
  return null;
}

function DeliveryMap({ warehouse, home, reported, moving, road, progress, delivered }) {
  const map = useRef(null);
  const [tileError, setTileError] = useState(false);
  const [following, setFollowing] = useState(false);
  const marker = useRef(null);
  const animated = useAnimatedProgress(progress, Boolean(road && moving));
  const route = road && splitRoad(road, animated);
  const position = delivered ? null : route?.point ?? reported;
  const heading = route?.heading ?? 0;
  const markerEvents = useMemo(() => {
    function orient() {
      marker.current?.getElement()?.style.setProperty("--heading", heading + "deg");
    }
    return { add: orient, move: orient };
  }, [heading]);
  useEffect(markerEvents.add, [markerEvents]);
  const bounds = useMemo(() => [warehouse, home, ...(road?.points ?? (reported ? [reported] : []))],
    [warehouse, home, road, reported]);
  const options = { padding: [42, 42], maxZoom: 17, animate: false };

  return (
    <div className="tracking-map">
      <MapContainer key={road ? "road" : "endpoints"} ref={map} bounds={bounds} boundsOptions={options} scrollWheelZoom={false} zoomAnimation={false}
        className="delivery-map" aria-label="Delivery route">
        <TileLayer url="https://tile.openstreetmap.org/{z}/{x}/{y}.png"
          attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
          eventHandlers={{ tileerror: () => setTileError(true), tileload: () => setTileError(false) }} />
        {route && <>
          <Polyline positions={road.points} color="white" weight={11} smoothFactor={0.25} />
          <Polyline positions={route.done} color="#64748b" weight={6} smoothFactor={0.25} />
          <Polyline positions={route.ahead} color="#155eef" weight={7} smoothFactor={0.25} />
        </>}
        <Marker position={warehouse} icon={originIcon} title="Warehouse"><Tooltip>Warehouse</Tooltip></Marker>
        <Marker position={home} icon={homeIcon} title="Delivery address"><Tooltip>Delivery address</Tooltip></Marker>
        {position && <Marker ref={marker} eventHandlers={markerEvents} position={position} icon={driverIcon} title="Driver" zIndexOffset={1000}>
          <Tooltip>{route ? "Driver" : "Last reported driver position"}</Tooltip>
        </Marker>}
        {following && position && <FollowDriver position={position} setFollowing={setFollowing} />}
      </MapContainer>
      <div className="map-toolbar">
        <strong>{delivered ? "Delivered" : Math.floor(progress * 100) + "% complete"}</strong>
        {position && <button type="button" aria-pressed={following} onClick={() => {
          if (!following) map.current.setView(position, 16, { animate: false });
          setFollowing(!following);
        }}>
          <LocateFixed size={16} /> {following ? "Following driver" : "Follow driver"}
        </button>}
        <button type="button" onClick={() => {
          setFollowing(false);
          map.current.fitBounds(bounds, { ...options, animate: false });
        }}>Full route</button>
      </div>
      {!road && <p className="map-note" role="status">{position
        ? "Road route unavailable. Showing the last reported driver position."
        : "Road route unavailable. Only the warehouse and destination are shown."}</p>}
      {tileError && <p className="map-note" role="status">Street tiles are temporarily unavailable.</p>}
    </div>
  );
}
