package com.code.prodapp.trackingservice.services;

import com.code.prodapp.trackingservice.DTOs.TrackingSessionResponseDTO;
import com.code.prodapp.trackingservice.entities.TrackingSession;
import com.code.prodapp.trackingservice.entities.TrackingStatus;
import com.code.prodapp.trackingservice.events.EtaUpdatedEvent;
import com.code.prodapp.trackingservice.events.OrderDeliveredEvent;
import com.code.prodapp.trackingservice.exceptions.TrackingSessionNotFoundException;
import com.code.prodapp.trackingservice.repositories.TrackingSessionRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@RequiredArgsConstructor
@Slf4j
public class TrackingSimulationService {

    private static final String TRACKING_EVENTS_TOPIC = "tracking-events";
    private static final String ETA_UPDATED_EVENT = "ETA_UPDATED";
    private static final String ORDER_DELIVERED_EVENT = "ORDER_DELIVERED";
    private final TrackingSessionMapper mapper;
    private final LiveTrackingStateService liveTrackingStateService;
    private final TrackingWebSocketPublisher trackingWebSocketPublisher;
    private final TrackingSessionRepository trackingSessionRepository;
    private final DriverService driverService;
    private final KafkaTemplate<String, Object> trackingKafkaTemplate;

    @Transactional
    public void startDelivery(Long orderNumber) {
        TrackingSession session = requireSession(orderNumber);
        if (session.getTrackingStatus() != TrackingStatus.DRIVER_ASSIGNED
                && session.getTrackingStatus() != TrackingStatus.PAUSED) return;
        Instant now = Instant.now();
        session.setTrackingStatus(TrackingStatus.IN_TRANSIT);
        session.setUpdatedAt(now);
        checkpoint(session, DeliveryProgress.project(mapper.mapToDTO(session), now), false);
    }

    @Transactional
    public void pauseDelivery(Long orderNumber) {
        TrackingSession session = requireSession(orderNumber);
        if (session.getTrackingStatus() != TrackingStatus.IN_TRANSIT) return;
        TrackingSessionResponseDTO state = DeliveryProgress.project(mapper.mapToDTO(session), Instant.now());
        session.setTrackingStatus(TrackingStatus.PAUSED);
        checkpoint(session, state, false);
    }

    private TrackingSession requireSession(Long orderNumber) {
        return trackingSessionRepository.findByOrderNumber(orderNumber).orElseThrow(
                () -> new TrackingSessionNotFoundException("Tracking session not found for order " + orderNumber));
    }

    @Transactional
    @Scheduled(fixedRate = 5000)
    public void simulateActiveDeliveries() {
        Instant now = Instant.now();
        for (TrackingSession session : trackingSessionRepository.findAllByTrackingStatus(TrackingStatus.IN_TRANSIT)) {
            boolean due = !now.isBefore(session.getUpdatedAt().plusSeconds(60));
            if (!due && !trackingWebSocketPublisher.hasSubscribers(session.getOrderNumber())
                    && now.isBefore(session.getUpdatedAt().plusMillis(
                            DeliveryProgress.millisToArrival(session.getRemainingDistanceKm())))) continue;

            TrackingSessionResponseDTO state = DeliveryProgress.project(mapper.mapToDTO(session), now);
            if (due || state.getRemainingDistanceKm() <= 0) {
                checkpoint(session, state, true);
            } else {
                trackingWebSocketPublisher.publish(state);
            }
        }
    }

    private void checkpoint(TrackingSession session, TrackingSessionResponseDTO state, boolean sendEta) {
        session.setUpdatedAt(state.getUpdatedAt());
        session.setRemainingDistanceKm(state.getRemainingDistanceKm());
        session.setCurrentEtaMinutes(state.getCurrentEtaMinutes());
        if (state.getCurrentLatitude() != null) {
            session.setCurrentLatitude(state.getCurrentLatitude());
            session.setCurrentLongitude(state.getCurrentLongitude());
        }
        boolean delivered = state.getRemainingDistanceKm() <= 0;
        if (delivered) markDeliveryComplete(session);
        trackingSessionRepository.save(session);

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                TrackingSessionResponseDTO saved = liveTrackingStateService.saveLatestState(session);
                trackingWebSocketPublisher.publish(saved);
                if (sendEta || delivered) publishEtaUpdatedEvent(session);
                if (delivered) publishOrderDeliveredEvent(session);
            }
        });
    }

    private void markDeliveryComplete(TrackingSession trackingSession) {
        trackingSession.setCurrentLatitude(trackingSession.getCustomerLatitude());
        trackingSession.setCurrentLongitude(trackingSession.getCustomerLongitude());
        trackingSession.setRemainingDistanceKm(0.0);
        trackingSession.setCurrentEtaMinutes(0.0);
        trackingSession.setTrackingStatus(TrackingStatus.DELIVERED);
        driverService.releaseDriver(trackingSession.getDriver());
    }

    private void publishEtaUpdatedEvent(TrackingSession trackingSession) {
        EtaUpdatedEvent etaUpdatedEvent = new EtaUpdatedEvent();
        etaUpdatedEvent.setEventType(ETA_UPDATED_EVENT);
        etaUpdatedEvent.setOrderNumber(trackingSession.getOrderNumber());
        etaUpdatedEvent.setCustomerId(trackingSession.getCustomerId());
        etaUpdatedEvent.setCustomerEmail(trackingSession.getCustomerEmail());
        etaUpdatedEvent.setDriverId(trackingSession.getDriver().getDriverId());
        etaUpdatedEvent.setCurrentLatitude(trackingSession.getCurrentLatitude());
        etaUpdatedEvent.setCurrentLongitude(trackingSession.getCurrentLongitude());
        etaUpdatedEvent.setRemainingDistanceKm(trackingSession.getRemainingDistanceKm());
        etaUpdatedEvent.setEtaMinutes(trackingSession.getCurrentEtaMinutes());
        etaUpdatedEvent.setTrackingStatus(trackingSession.getTrackingStatus().name());
        etaUpdatedEvent.setUpdatedAt(trackingSession.getUpdatedAt());

        log.info("Kafka send topic={} eventType={} orderNumber={} etaMinutes={} remainingDistanceKm={}",
                TRACKING_EVENTS_TOPIC,
                etaUpdatedEvent.getEventType(),
                etaUpdatedEvent.getOrderNumber(),
                etaUpdatedEvent.getEtaMinutes(),
                etaUpdatedEvent.getRemainingDistanceKm());
        trackingKafkaTemplate.send(
                TRACKING_EVENTS_TOPIC,
                trackingSession.getOrderNumber().toString(),
                etaUpdatedEvent
        );
    }

    private void publishOrderDeliveredEvent(TrackingSession trackingSession) {
        OrderDeliveredEvent orderDeliveredEvent = new OrderDeliveredEvent();
        orderDeliveredEvent.setEventType(ORDER_DELIVERED_EVENT);
        orderDeliveredEvent.setOrderNumber(trackingSession.getOrderNumber());
        orderDeliveredEvent.setCustomerId(trackingSession.getCustomerId());
        orderDeliveredEvent.setCustomerEmail(trackingSession.getCustomerEmail());
        orderDeliveredEvent.setDriverId(trackingSession.getDriver().getDriverId());
        orderDeliveredEvent.setDeliveredLatitude(trackingSession.getCurrentLatitude());
        orderDeliveredEvent.setDeliveredLongitude(trackingSession.getCurrentLongitude());
        orderDeliveredEvent.setTrackingStatus(trackingSession.getTrackingStatus().name());
        orderDeliveredEvent.setDeliveredAt(trackingSession.getUpdatedAt());

        log.info("Kafka send topic={} eventType={} orderNumber={} driverId={}",
                TRACKING_EVENTS_TOPIC,
                orderDeliveredEvent.getEventType(),
                orderDeliveredEvent.getOrderNumber(),
                orderDeliveredEvent.getDriverId());
        trackingKafkaTemplate.send(
                TRACKING_EVENTS_TOPIC,
                trackingSession.getOrderNumber().toString(),
                orderDeliveredEvent
        );
    }










}
