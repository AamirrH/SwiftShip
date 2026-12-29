package com.code.prodapp.trackingservice.services;

import com.code.prodapp.trackingservice.DTOs.TrackingSessionResponseDTO;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
@Slf4j
public class TrackingWebSocketPublisher {

    private final JsonMapper objectMapper;
    private final ConcurrentHashMap<Long, Set<WebSocketSession>> sessionsByOrderNumber = new ConcurrentHashMap<>();

    public void register(Long orderNumber, WebSocketSession session) {
        sessionsByOrderNumber.compute(orderNumber, (key, current) -> {
            Set<WebSocketSession> sessions = current == null ? ConcurrentHashMap.newKeySet() : current;
            sessions.add(session);
            return sessions;
        });
        log.info("Tracking WebSocket connected orderNumber={} sessionId={}", orderNumber, session.getId());
    }

    public void unregister(Long orderNumber, WebSocketSession session) {
        sessionsByOrderNumber.computeIfPresent(orderNumber, (key, sessions) -> {
            sessions.remove(session);
            return sessions.isEmpty() ? null : sessions;
        });
        log.info("Tracking WebSocket disconnected orderNumber={} sessionId={}", orderNumber, session.getId());
    }

    public boolean hasSubscribers(Long orderNumber) {
        return !sessionsByOrderNumber.getOrDefault(orderNumber, Set.of()).isEmpty();
    }

    public void publish(TrackingSessionResponseDTO trackingState) {
        Set<WebSocketSession> sessions = sessionsByOrderNumber.get(trackingState.getOrderNumber());
        if (sessions == null || sessions.isEmpty()) {
            return;
        }

        sessions.removeIf(session -> !sendMessage(session, trackingState));
    }

    // The initial snapshot and live frames share one sequence per subscription.
    public boolean sendMessage(WebSocketSession session, TrackingSessionResponseDTO state) {
        synchronized (session) {
            if (!session.isOpen()) return false;
            try {
                var attributes = session.getAttributes();
                long sequence = (long) attributes.getOrDefault("trackingSequence", 0L) + 1;
                ObjectNode frame = (ObjectNode) objectMapper.valueToTree(state);
                frame.put("sequenceId", sequence);
                frame.put("serverSentAt", System.currentTimeMillis());
                session.sendMessage(new TextMessage(objectMapper.writeValueAsString(frame)));
                attributes.put("trackingSequence", sequence);
                return true;
            } catch (IOException | IllegalStateException | tools.jackson.core.JacksonException failure) {
                log.warn("Tracking send failed orderNumber={} sessionId={}", state.getOrderNumber(), session.getId());
                return false;
            }
        }
    }
}
