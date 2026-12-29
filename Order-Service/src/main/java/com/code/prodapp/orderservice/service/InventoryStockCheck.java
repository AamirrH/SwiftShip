package com.code.prodapp.orderservice.service;

import com.code.prodapp.orderservice.DTOs.ReturnedItemsDTO;
import com.code.prodapp.orderservice.DTOs.StockCheckDTO;
import com.code.prodapp.orderservice.clients.InventoryClient;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class InventoryStockCheck {
    private final InventoryClient client;

    // Retry only the read, never the order transaction.
    @Retry(name = "orderServiceRetry")
    @CircuitBreaker(name = "orderCircuitBreaker")
    public List<ReturnedItemsDTO> verify(List<StockCheckDTO> items) {
        try {
            return client.InStockAndReturnPrices(items);
        } catch (FeignException failure) {
            switch (failure.status()) {
                case -1, 500, 502, 503, 504 -> throw new Unavailable(failure);
                case 400, 404, 429 -> throw new Rejected(failure);
                default -> throw failure;
            }
        }
    }

    public static class Unavailable extends RuntimeException {
        Unavailable(FeignException cause) {
            super("Inventory unavailable", cause);
        }
    }

    public static class Rejected extends RuntimeException {
        public final int status;

        Rejected(FeignException cause) {
            super("Inventory rejected stock check", cause);
            status = cause.status();
        }
    }
}
