package com.code.prodapp.trackingservice.services;

import com.code.prodapp.trackingservice.DTOs.TrackingSessionResponseDTO;
import com.code.prodapp.trackingservice.entities.Driver;
import com.code.prodapp.trackingservice.entities.TrackingSession;
import com.code.prodapp.trackingservice.entities.TrackingStatus;
import com.code.prodapp.trackingservice.repositories.TrackingSessionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeliveryProgressTest {
    private TrackingSession active(double distance, long secondsAgo) {
        TrackingSession session = new TrackingSession();
        session.setOrderNumber(1L);
        session.setDriver(new Driver());
        session.setTrackingStatus(TrackingStatus.IN_TRANSIT);
        session.setTotalDistanceKm(distance);
        session.setRemainingDistanceKm(distance);
        session.setUpdatedAt(Instant.now().minusSeconds(secondsAgo));
        session.setRouteGeometry("??gE??gE");
        return session;
    }

    @Test
    void advancesByElapsedTimeThroughCornerWithoutDirtyingCheckpoint() {
        TrackingSession session = active(1, 0);
        TrackingSessionResponseDTO state = new TrackingSessionMapper().mapToDTO(session);
        DeliveryProgress.project(state, session.getUpdatedAt().plusSeconds(90));
        assertEquals(.25, state.getRemainingDistanceKm(), .0001);
        assertEquals(.001, state.getCurrentLatitude(), .00001);
        assertEquals(.0005, state.getCurrentLongitude(), .00001);
        assertEquals(1., session.getRemainingDistanceKm());
        state.setRouteGeometry(null);
        DeliveryProgress.project(state, state.getUpdatedAt().plusSeconds(5));
        assertNull(state.getCurrentLatitude());
        assertNull(state.getCurrentLongitude());
    }

    @Test
    void broadcastsBetweenCheckpointsWithoutWriting() {
        var repo = mock(TrackingSessionRepository.class);
        var sockets = mock(TrackingWebSocketPublisher.class);
        var cache = mock(LiveTrackingStateService.class);
        var kafka = mock(KafkaTemplate.class);
        when(repo.findAllByTrackingStatus(TrackingStatus.IN_TRANSIT)).thenReturn(List.of(active(1, 5)));
        when(sockets.hasSubscribers(1L)).thenReturn(true);
        new TrackingSimulationService(new TrackingSessionMapper(), cache, sockets, repo, null, kafka)
                .simulateActiveDeliveries();
        verify(sockets).publish(any());
        verify(repo, never()).save(any());
        verifyNoInteractions(cache, kafka);
    }

    @Test
    void persistsCheckpointsAndShortTripsEvenWithoutSubscribers() {
        var repo = mock(TrackingSessionRepository.class);
        var sockets = mock(TrackingWebSocketPublisher.class);
        var drivers = mock(DriverService.class);
        var cache = mock(LiveTrackingStateService.class);
        var kafka = mock(KafkaTemplate.class);
        var shortTrip = active(.01, 5);
        var longTrip = active(3, 61);
        longTrip.setOrderNumber(2L);
        when(repo.findAllByTrackingStatus(TrackingStatus.IN_TRANSIT)).thenReturn(List.of(shortTrip, longTrip));
        when(cache.saveLatestState(any())).thenAnswer(call -> new TrackingSessionMapper().mapToDTO(call.getArgument(0)));
        TransactionSynchronizationManager.initSynchronization();
        try {
            new TrackingSimulationService(new TrackingSessionMapper(), cache, sockets, repo, drivers, kafka)
                    .simulateActiveDeliveries();
            verify(repo).save(shortTrip);
            verify(repo).save(longTrip);
            verify(drivers).releaseDriver(shortTrip.getDriver());
            assertEquals(TrackingStatus.DELIVERED, shortTrip.getTrackingStatus());
            assertEquals(TrackingStatus.IN_TRANSIT, longTrip.getTrackingStatus());
            verifyNoInteractions(cache, kafka);
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCommit());
            verify(sockets, times(2)).publish(any());
            verify(cache, times(2)).saveLatestState(any());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
