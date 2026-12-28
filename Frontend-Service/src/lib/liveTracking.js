// REST uses ISO timestamps. Older socket serializers can send epoch seconds.
function timestamp(value) {
  if (typeof value === "number") return value < 1e12 ? value * 1000 : value;
  return Date.parse(value);
}

export function newer(previous, next) {
  if (!previous) return next;
  if (!next || previous.trackingStatus === "DELIVERED") return previous;
  const before = timestamp(previous.updatedAt);
  const after = timestamp(next.updatedAt);
  const mostRecent = Number.isFinite(before) && (!Number.isFinite(after) || before > after) ? previous : next;
  const other = mostRecent === next ? previous : next;
  // A progress-only frame must not erase the road supplied by the initial snapshot.
  if (mostRecent.routeGeometry || !other.routeGeometry || mostRecent.orderNumber == null
      || String(mostRecent.orderNumber) !== String(other.orderNumber)
      || (mostRecent.selectedRouteId != null && other.selectedRouteId != null
        && mostRecent.selectedRouteId !== other.selectedRouteId)) return mostRecent;
  return { ...mostRecent, routeGeometry: other.routeGeometry, selectedRouteId: other.selectedRouteId };
}

export function watchTracking(api, order, update, status, clock = globalThis) {
  let stopped = false;
  let socket, retryTimer, deadline, pollTimer;
  let delay = 1000;
  let offline = false;
  let pending;
  const matches = value => String(value?.orderNumber) === String(order)
    && Number.isFinite(timestamp(value.updatedAt));

  async function refresh() {
    if (stopped || !offline) return;
    const controller = new AbortController();
    pending = controller;
    const timeout = clock.setTimeout(() => controller.abort(), 10000);
    try {
      const snapshot = await api.getTracking(order, controller.signal);
      if (pending === controller && !stopped && offline && matches(snapshot)) update(snapshot);
    } catch {
      // The order may still be waiting for its first tracking session.
    } finally {
      clock.clearTimeout(timeout);
      if (pending === controller && !stopped && offline) pollTimer = clock.setTimeout(refresh, 15000);
    }
  }

  function retry() {
    if (stopped) return;
    clock.clearTimeout(deadline);
    const old = socket;
    socket = null;
    old?.close();
    if (!offline) {
      offline = true;
      status("reconnecting");
      refresh();
    }
    retryTimer = clock.setTimeout(connect, delay);
    delay = Math.min(delay * 2, 30000);
  }

  function armDeadline() {
    clock.clearTimeout(deadline);
    deadline = clock.setTimeout(retry, 18000);
  }

  function connect() {
    if (stopped) return;
    try {
      const current = api.connectTracking(order);
      socket = current;
      armDeadline();
      current.onclose = () => { if (socket === current) retry(); };
      current.onmessage = event => {
        if (socket !== current || stopped) return;
        let next;
        try {
          next = JSON.parse(event.data);
        } catch {
          retry();
          return;
        }
        if (!matches(next)) return;
        armDeadline();
        offline = false;
        pending?.abort();
        pending = null;
        clock.clearTimeout(pollTimer);
        delay = 1000;
        status("live");
        update(next);
      };
    } catch {
      retry();
    }
  }

  connect();
  return () => {
    stopped = true;
    pending?.abort();
    for (const timer of [retryTimer, deadline, pollTimer]) clock.clearTimeout(timer);
    socket?.close();
  };
}
