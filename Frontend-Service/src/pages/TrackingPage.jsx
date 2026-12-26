import { Clock3, Navigation, Route, Truck } from "lucide-react";
import { lazy, Suspense, useEffect, useState } from "react";
import { OrderTimeline } from "../components/orders/OrderTimeline.jsx";

import { Card } from "../components/ui/Card.jsx";
import { StatusBadge } from "../components/ui/StatusBadge.jsx";
import { api } from "../lib/api.js";
import { useApiResource } from "../hooks/useApiResource.js";
const TrackingMap = lazy(() => import("../components/tracking/TrackingMap.jsx")
  .then(module => ({ default: module.TrackingMap })));

const emptyTracking = {
  driverName: "Not assigned yet",
  status: "PENDING",
  trackingStatus: "PENDING",
  currentEtaMinutes: 0,
  totalDistanceKm: 0,
  remainingDistanceKm: 0,
  customerAddress: "Choose an order to view tracking.",
};

export function TrackingPage({ orderNumber }) {
  const trackingOrderNumber = orderNumber;
  const hasSelectedOrder = Boolean(orderNumber);
  const { data, status, error } = useApiResource(
    () => (hasSelectedOrder ? api.getTracking(trackingOrderNumber) : Promise.resolve(emptyTracking)),
    emptyTracking,
    [hasSelectedOrder, trackingOrderNumber]
  );
  const [liveTracking, setLiveTracking] = useState(null);
  const [socketStatus, setSocketStatus] = useState("connecting");

  useEffect(() => {
    setLiveTracking(null);
  }, [trackingOrderNumber]);

  useEffect(() => {
    if (status === "ready") {
      setLiveTracking(data);
    }
  }, [data, status]);

  useEffect(() => {
    if (!hasSelectedOrder || !trackingOrderNumber) {
      setSocketStatus("offline");
      return undefined;
    }

    setSocketStatus("connecting");
    const socket = api.connectTracking(trackingOrderNumber);

    socket.onopen = () => setSocketStatus("live");
    socket.onmessage = (event) => {
      try {
        setLiveTracking(JSON.parse(event.data));
        setSocketStatus("live");
      } catch {
        setSocketStatus("reconnecting");
      }
    };
    socket.onerror = () => setSocketStatus("reconnecting");
    socket.onclose = () => setSocketStatus("offline");

    return () => {
      socket.close();
    };
  }, [hasSelectedOrder, trackingOrderNumber]);

  const tracking = {
    ...emptyTracking,
    ...data,
    ...liveTracking,
    orderNumber: trackingOrderNumber,
    currentLocation: liveTracking?.currentLocation ?? data.currentLocation ?? buildLocationLabel(liveTracking ?? data),
  };
  const timelineSteps = buildTimelineSteps(tracking);

  return (
    <section className="page">
      <div className="page-header">
        <div>
          <span className="label-caps">Live order tracking</span>
          <h1 className="page-title">{hasSelectedOrder ? `Order #${tracking.orderNumber}` : "Select an order"}</h1>
          <p className="muted">
            {status === "fallback" ? fallbackMessage(error) : tracking.customerAddress}
          </p>
          <p className="muted" style={{ marginTop: 8 }}>{socketMessage(socketStatus)}</p>
        </div>
        <StatusBadge>{String(tracking.status ?? tracking.trackingStatus).replaceAll("_", " ")}</StatusBadge>
      </div>

      <Card>
        <OrderTimeline steps={timelineSteps} />
        <div className="grid three">
          <Info icon={Clock3} label="Current ETA" value={`${Math.round(tracking.currentEtaMinutes ?? 0)} min`} />
          <Info icon={Route} label="Remaining" value={`${formatDistance(tracking.remainingDistanceKm)} km`} />
          <Info icon={Navigation} label="Location" value={tracking.currentLocation} />
        </div>
      </Card>

      <div className="split" style={{ marginTop: 24 }}>
        <Suspense fallback={<div className="tracking-map map-waiting">Loading map...</div>}>
          <TrackingMap tracking={tracking} />
        </Suspense>
        <Card>
          <span className="label-caps">Delivery partner</span>
          <h2 className="section-title" style={{ fontSize: 28, margin: "8px 0" }}>{tracking.driverName}</h2>
          <p className="muted">Your driver is on the way. We will keep this page updated as your order moves.</p>
          <div className="card card-pad" style={{ boxShadow: "none", marginTop: 20 }}>
            <Truck size={22} style={{ color: "var(--primary)" }} />
            <div className="label-caps" style={{ marginTop: 10 }}>Current status</div>
            <strong>{String(tracking.status ?? tracking.trackingStatus).replaceAll("_", " ")}</strong>
          </div>
        </Card>
      </div>
    </section>
  );
}

function buildLocationLabel(tracking) {
  if (tracking?.currentLatitude == null || tracking?.currentLongitude == null) {
    return "Location will appear when tracking starts";
  }
  return `${tracking.currentLatitude.toFixed(4)}, ${tracking.currentLongitude.toFixed(4)}`;
}

function buildTimelineSteps(tracking) {
  const status = tracking?.trackingStatus ?? tracking?.status;
  const progress = calculateProgress(tracking);
  const createdTime = formatTime(tracking?.createdAt);
  const updatedTime = formatTime(tracking?.updatedAt);
  const isDelivered = status === "DELIVERED";
  const isOnRoute = status === "IN_TRANSIT" || progress > 0;
  const isAssigned = status === "DRIVER_ASSIGNED" || isOnRoute || isDelivered;

  return [
    { label: "Ordered", time: createdTime, state: "done" },
    { label: "Reserved", time: createdTime, state: isAssigned ? "done" : "active" },
    { label: "On Route", time: isOnRoute || isDelivered ? updatedTime : "Pending", state: getRouteStepState(isOnRoute, isDelivered) },
    { label: "Delivered", time: isDelivered ? updatedTime : "Pending", state: isDelivered ? "done" : "todo" },
  ];
}

function getRouteStepState(isOnRoute, isDelivered) {
  if (isDelivered) {
    return "done";
  }
  return isOnRoute ? "active" : "todo";
}

function calculateProgress(tracking) {
  const totalDistance = Number(tracking?.totalDistanceKm ?? 0);
  const remainingDistance = Number(tracking?.remainingDistanceKm ?? totalDistance);
  if (totalDistance <= 0) {
    return tracking?.trackingStatus === "DELIVERED" ? 1 : 0;
  }
  return Math.min(1, Math.max(0, (totalDistance - remainingDistance) / totalDistance));
}

function formatTime(value) {
  if (!value) {
    return "Pending";
  }

  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return "Pending";
  }

  return date.toLocaleTimeString([], {
    hour: "2-digit",
    minute: "2-digit",
  });
}

function formatDistance(distance) {
  if (distance == null) {
    return "0.0";
  }
  return Number(distance).toFixed(1);
}

function socketMessage(socketStatus) {
  if (socketStatus === "live") {
    return "Live updates are connected.";
  }
  if (socketStatus === "connecting") {
    return "Connecting live updates...";
  }
  if (socketStatus === "reconnecting") {
    return "Live updates are reconnecting.";
  }
  return "Live updates are temporarily offline.";
}

function fallbackMessage(error) {
  if (!error?.status) {
    return "We could not refresh tracking right now.";
  }
  if (error.status === 404) {
    return "Tracking session was not created for this order yet.";
  }
  return "We could not refresh tracking right now.";
}

function Info({ icon: Icon, label, value }) {
  return (
    <div className="card card-pad" style={{ boxShadow: "none" }}>
      <Icon size={22} style={{ color: "var(--primary)" }} />
      <div className="label-caps" style={{ marginTop: 10 }}>{label}</div>
      <strong>{value}</strong>
    </div>
  );
}
