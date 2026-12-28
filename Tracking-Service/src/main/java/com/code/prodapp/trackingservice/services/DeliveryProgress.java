package com.code.prodapp.trackingservice.services;

import com.code.prodapp.trackingservice.DTOs.TrackingSessionResponseDTO;
import com.code.prodapp.trackingservice.entities.TrackingStatus;

import java.time.Duration;
import java.time.Instant;

final class DeliveryProgress {
    private static final double KM_PER_HOUR = 30.0;

    private DeliveryProgress() {}

    static long millisToArrival(double remainingKm) {
        return (long) Math.ceil(remainingKm * 3600000 / KM_PER_HOUR);
    }

    // Only mutate a detached response, never the managed database checkpoint.
    static TrackingSessionResponseDTO project(TrackingSessionResponseDTO state, Instant now) {
        if (state.getTrackingStatus() != TrackingStatus.IN_TRANSIT) return state;
        double seconds = Math.max(0, Duration.between(state.getUpdatedAt(), now).toMillis()) / 1000.0;
        double remaining = Math.max(0, state.getRemainingDistanceKm() - seconds * KM_PER_HOUR / 3600);
        state.setRemainingDistanceKm(remaining);
        state.setCurrentEtaMinutes(remaining * 60 / KM_PER_HOUR);
        state.setUpdatedAt(now);
        double progress = state.getTotalDistanceKm() > 0 ? 1 - remaining / state.getTotalDistanceKm() : 1;
        RoadPath.position(state.getRouteGeometry(), progress).ifPresentOrElse(point -> {
            state.setCurrentLatitude(point.latitude());
            state.setCurrentLongitude(point.longitude());
        }, () -> {
            // ETA-only deliveries must never report a fabricated driver position.
            state.setCurrentLatitude(null);
            state.setCurrentLongitude(null);
        });
        return state;
    }
}
