package com.code.prodapp.trackingservice.services;

import com.code.prodapp.trackingservice.DTOs.TrackingSessionResponseDTO;
import com.code.prodapp.trackingservice.websocket.TrackingWebSocketHandler;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Instant;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TrackingWebSocketTest {
    @Test
    void sendsInitialAndLiveFramesForTheSubscribedOrderOnly() throws Exception {
        JsonMapper json = JsonMapper.builder().build();
        var publisher = new TrackingWebSocketPublisher(json);
        var state = mock(LiveTrackingStateService.class);
        var handler = new TrackingWebSocketHandler(state, publisher);
        var socket = mock(WebSocketSession.class);
        when(socket.getUri()).thenReturn(URI.create("ws://localhost/ws/tracking/orders/42"));
        when(socket.getAttributes()).thenReturn(new HashMap<>());
        when(socket.isOpen()).thenReturn(true);

        var delivery = new TrackingSessionResponseDTO();
        delivery.setOrderNumber(42L);
        delivery.setUpdatedAt(Instant.parse("2026-12-28T12:00:00Z"));
        delivery.setRouteGeometry("??gE??gE");
        when(state.getLatestState(42L)).thenReturn(delivery);
        handler.afterConnectionEstablished(socket);
        assertTrue(publisher.hasSubscribers(42L));
        delivery.setOrderNumber(43L);
        publisher.publish(delivery);
        delivery.setOrderNumber(42L);
        delivery.setUpdatedAt(delivery.getUpdatedAt().plusSeconds(5));
        publisher.publish(delivery);
        handler.afterConnectionClosed(socket, CloseStatus.NORMAL);
        assertFalse(publisher.hasSubscribers(42L));
        publisher.publish(delivery);

        var messages = ArgumentCaptor.forClass(TextMessage.class);
        verify(socket, times(2)).sendMessage(messages.capture());
        var first = json.readTree(messages.getAllValues().getFirst().getPayload());
        var second = json.readTree(messages.getValue().getPayload());
        assertEquals("2026-12-28T12:00:00Z", first.get("updatedAt").asString());
        assertEquals("2026-12-28T12:00:05Z", second.get("updatedAt").asString());
        assertEquals("??gE??gE", second.get("routeGeometry").asString());
        assertEquals(1L, first.get("sequenceId").asLong());
        assertEquals(2L, second.get("sequenceId").asLong());
        assertTrue(first.get("serverSentAt").asLong() > 0);
        assertTrue(second.get("serverSentAt").asLong() >= first.get("serverSentAt").asLong());
        assertEquals(42L, second.get("orderNumber").asLong());
    }
}
