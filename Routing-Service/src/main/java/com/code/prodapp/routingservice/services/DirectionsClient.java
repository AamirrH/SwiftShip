package com.code.prodapp.routingservice.services;

import com.code.prodapp.routingservice.DTOs.RouteRequestDTO;
import com.code.prodapp.routingservice.DTOs.RouteResponseDTO;
import com.code.prodapp.routingservice.clients.RouteFeignClient;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DirectionsClient {
    private final RouteFeignClient client;

    // Both Kafka and REST enter this proxy before the caller selects a local ETA.
    @Retry(name = "routingServiceRetry")
    @CircuitBreaker(name = "routingCircuitBreaker")
    @RateLimiter(name = "routingServiceRateLimiter")
    public RouteResponseDTO fetch(String key, String profile, RouteRequestDTO request) {
        return client.getAllRoutes(key, profile, request);
    }
}
