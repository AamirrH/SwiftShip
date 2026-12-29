package com.code.prodapp.routingservice.services;

import com.code.prodapp.routingservice.DTOs.*;
import com.code.prodapp.routingservice.clients.RouteFeignClient;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RoadSelectionTest {
    private final RouteFeignClient client = mock(RouteFeignClient.class);
    private final RoutingService service = new RoutingService(new DirectionsClient(client), null, null, null, null);

    @Test
    void retriesWithoutAlternativesWhenGeometryIsBroken() {
        RouteRequestDTO request = new RouteRequestDTO();
        request.setCoordinates(List.of(List.of(77., 12.), List.of(77.1, 12.1)));
        request.setAlternativeRoutes(new AlternativeRoutes(3, 1.6f));
        RouteRequestDTO single = new RouteRequestDTO();
        single.setCoordinates(request.getCoordinates());
        Summary summary = new Summary(1200., 120.);
        when(client.getAllRoutes(null, null, request))
                .thenReturn(new RouteResponseDTO(List.of(new Routes(summary, "???_"))));
        when(client.getAllRoutes(null, null, single))
                .thenReturn(new RouteResponseDTO(List.of(new Routes(summary, "??A??A"))));
        RouteServiceDTO route = service.getAllRoutes(request).getFirst();
        assertEquals("??A??A", route.getGeometry());
        assertEquals(1.2, route.getTotalDistance());
        assertEquals(2., route.getTimeToReach());
    }

    @Test
    void preservesEtaWithoutInventingRoads() {
        assertFalse(RoutingService.hasRoadGeometry("????"));
        assertFalse(RoutingService.hasRoadGeometry("??A?_"));
        assertNull(service.getAllRoutes(new RouteRequestDTO()).getFirst().getGeometry());
    }
}
