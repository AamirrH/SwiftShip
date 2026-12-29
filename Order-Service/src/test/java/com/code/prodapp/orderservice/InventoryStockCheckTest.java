package com.code.prodapp.orderservice;

import com.code.prodapp.orderservice.advices.GlobalExceptionHandler;
import com.code.prodapp.orderservice.clients.InventoryClient;
import com.code.prodapp.orderservice.service.InventoryStockCheck;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.springboot3.circuitbreaker.autoconfigure.CircuitBreakerAutoConfiguration;
import io.github.resilience4j.springboot3.retry.autoconfigure.RetryAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryStockCheckTest {
    @Configuration
    @EnableAspectJAutoProxy
    static class Proxies {}

    @Test
    void classifiesStockResponsesThroughSpringProxy() throws IOException {
        var client = mock(InventoryClient.class);
        var advice = new GlobalExceptionHandler();
        var config = new YamlPropertySourceLoader().load("limits", new ClassPathResource("application.yml")).getFirst();
        new ApplicationContextRunner()
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addLast(config))
                .withPropertyValues("resilience4j.retry.configs.default.wait-duration=1ms")
                .withConfiguration(AutoConfigurations.of(RetryAutoConfiguration.class, CircuitBreakerAutoConfiguration.class))
                .withUserConfiguration(Proxies.class)
                .withBean(InventoryClient.class, () -> client)
                .withBean(InventoryStockCheck.class)
                .run(ctx -> {
                    var check = ctx.getBean(InventoryStockCheck.class);
                    var breaker = ctx.getBean(CircuitBreakerRegistry.class).circuitBreaker("orderCircuitBreaker");
                    for (int status : new int[]{400, 404, 429}) {
                        doThrow(error(status)).when(client).InStockAndReturnPrices(anyList());
                        var failure = assertThrows(InventoryStockCheck.Rejected.class, () -> check.verify(List.of()));
                        assertEquals(status, advice.inventoryRejected(failure).getStatusCode().value());
                    }
                    verify(client, times(3)).InStockAndReturnPrices(anyList());
                    assertEquals(0, breaker.getMetrics().getNumberOfBufferedCalls());
                    doThrow(error(503)).when(client).InStockAndReturnPrices(anyList());
                    var failure = assertThrows(InventoryStockCheck.Unavailable.class, () -> check.verify(List.of()));
                    assertEquals(503, advice.inventoryFallback(failure).getStatusCode().value());
                    assertEquals("INVENTORY_UNAVAILABLE", advice.inventoryFallback(failure).getBody().get("errorCode"));
                    verify(client, times(5)).InStockAndReturnPrices(anyList());
                    breaker.transitionToOpenState();
                    var open = assertThrows(CallNotPermittedException.class, () -> check.verify(List.of()));
                    assertEquals("INVENTORY_CIRCUIT_OPEN", advice.inventoryFallback(open).getBody().get("errorCode"));
                    verifyNoMoreInteractions(client);
                    breaker.transitionToClosedState();
                    doThrow(error(-1)).doReturn(List.of()).when(client).InStockAndReturnPrices(anyList());
                    assertTrue(check.verify(List.of()).isEmpty());
                    verify(client, times(7)).InStockAndReturnPrices(anyList());
                });
    }

    private FeignException error(int status) {
        var failure = mock(FeignException.class);
        when(failure.status()).thenReturn(status);
        return failure;
    }
}
