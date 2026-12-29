package com.code.prodapp.routingservice.services;

import com.code.prodapp.routingservice.DTOs.RouteRequestDTO;
import com.code.prodapp.routingservice.clients.RouteFeignClient;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import io.github.resilience4j.springboot3.circuitbreaker.autoconfigure.CircuitBreakerAutoConfiguration;
import io.github.resilience4j.springboot3.ratelimiter.autoconfigure.RateLimiterAutoConfiguration;
import io.github.resilience4j.springboot3.retry.autoconfigure.RetryAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DirectionsClientTest {
    @Configuration
    @EnableAspectJAutoProxy
    static class Proxies {}

    @Test
    void protectsActualDirectionsCalls() throws IOException {
        var client = mock(RouteFeignClient.class);
        var request = new RouteRequestDTO();
        var config = new YamlPropertySourceLoader().load("limits", new ClassPathResource("application.yml")).getFirst();
        new ApplicationContextRunner()
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addLast(config))
                .withPropertyValues("resilience4j.retry.configs.default.wait-duration=1ms",
                        "resilience4j.ratelimiter.instances.routingServiceRateLimiter.limit-for-period=3",
                        "resilience4j.ratelimiter.instances.routingServiceRateLimiter.limit-refresh-period=1m",
                        "resilience4j.ratelimiter.instances.routingServiceRateLimiter.timeout-duration=0s")
                .withConfiguration(AutoConfigurations.of(RetryAutoConfiguration.class,
                        CircuitBreakerAutoConfiguration.class, RateLimiterAutoConfiguration.class))
                .withUserConfiguration(Proxies.class)
                .withBean(RouteFeignClient.class, () -> client)
                .withBean(DirectionsClient.class)
                .run(ctx -> {
                    var proxy = ctx.getBean(DirectionsClient.class);
                    var breaker = ctx.getBean(CircuitBreakerRegistry.class).circuitBreaker("routingCircuitBreaker");
                    var bad = mock(FeignException.BadRequest.class);
                    var down = mock(FeignException.ServiceUnavailable.class);
                    when(client.getAllRoutes(null, null, request)).thenThrow(bad).thenThrow(down).thenReturn(null);
                    assertThrows(FeignException.BadRequest.class, () -> proxy.fetch(null, null, request));
                    assertEquals(0, breaker.getMetrics().getNumberOfBufferedCalls());
                    assertNull(proxy.fetch(null, null, request));
                    assertEquals(1, breaker.getMetrics().getNumberOfFailedCalls());
                    assertThrows(RequestNotPermitted.class, () -> proxy.fetch(null, null, request));
                    verify(client, times(3)).getAllRoutes(null, null, request);
                    var service = new RoutingService(proxy, null, null, null, null);
                    assertNull(service.getAllRoutes(request).getFirst().getGeometry());
                });
    }
}
