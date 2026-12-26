package com.code.prodapp.trackingservice.services;

import java.util.ArrayList;
import java.util.Optional;

final class RoadPath {
    record Point(double latitude, double longitude) {
        double distanceTo(Point other) {
            double lat = Math.toRadians(other.latitude - latitude);
            double lng = Math.toRadians(other.longitude - longitude);
            double a = Math.pow(Math.sin(lat / 2), 2)
                    + Math.cos(Math.toRadians(latitude)) * Math.cos(Math.toRadians(other.latitude))
                    * Math.pow(Math.sin(lng / 2), 2);
            return 2 * Math.asin(Math.sqrt(Math.min(1, a)));
        }

        Point towards(Point other, double fraction) {
            return new Point(latitude + fraction * (other.latitude - latitude),
                    longitude + fraction * (other.longitude - longitude));
        }
    }

    private final String encoded;
    private int cursor;

    private RoadPath(String encoded) {
        this.encoded = encoded;
    }

    // ORS directions JSON uses signed latitude/longitude deltas in units of 1e-5 degrees.
    private int delta() {
        int value = 0;
        for (int shift = 0; shift <= 25 && cursor < encoded.length(); shift += 5) {
            int chunk = encoded.charAt(cursor++) - 63;
            if (chunk < 0 || chunk > 63) break;
            value |= (chunk & 31) << shift;
            if (chunk < 32) return (value >>> 1) ^ -(value & 1);
        }
        throw new IllegalArgumentException("Invalid route geometry");
    }

    static Optional<Point> position(String encoded, double progress) {
        if (encoded == null || encoded.isBlank()) return Optional.empty();
        RoadPath path = new RoadPath(encoded);
        var points = new ArrayList<Point>();
        double length = 0;
        int lat = 0;
        int lng = 0;
        try {
            while (path.cursor < encoded.length()) {
                lat += path.delta();
                lng += path.delta();
                if (Math.abs(lat) > 9000000 || Math.abs(lng) > 18000000) return Optional.empty();
                Point point = new Point(lat / 100000.0, lng / 100000.0);
                if (!points.isEmpty()) length += points.getLast().distanceTo(point);
                points.add(point);
            }
        } catch (IllegalArgumentException invalidGeometry) {
            return Optional.empty();
        }
        if (length == 0) return Optional.empty();

        double remaining = length * Math.clamp(progress, 0, 1);
        for (int i = 1; i < points.size(); i++) {
            Point start = points.get(i - 1);
            Point end = points.get(i);
            double segment = start.distanceTo(end);
            if (segment > 0 && remaining <= segment) {
                return Optional.of(start.towards(end, remaining / segment));
            }
            remaining -= segment;
        }
        return Optional.of(points.getLast());
    }
}
