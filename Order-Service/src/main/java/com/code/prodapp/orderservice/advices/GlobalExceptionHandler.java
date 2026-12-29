package com.code.prodapp.orderservice.advices;

import com.code.prodapp.orderservice.exceptions.CustomerAddressNotFoundException;
import com.code.prodapp.orderservice.exceptions.CustomerNotFoundException;
import com.code.prodapp.orderservice.exceptions.GeocodingFailedException;
import com.code.prodapp.orderservice.exceptions.OrderAlreadyCancelledException;
import com.code.prodapp.orderservice.exceptions.OrderNotFoundException;
import com.code.prodapp.orderservice.service.InventoryStockCheck;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(OrderNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleOrderNotFound(OrderNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("message", exception.getMessage()));
    }

    @ExceptionHandler(CustomerNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleCustomerNotFound(CustomerNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("message", exception.getMessage()));
    }

    @ExceptionHandler(CustomerAddressNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleCustomerAddressNotFound(CustomerAddressNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("message", exception.getMessage()));
    }

    @ExceptionHandler(OrderAlreadyCancelledException.class)
    public ResponseEntity<Map<String, String>> handleOrderAlreadyCancelled(OrderAlreadyCancelledException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("message", exception.getMessage()));
    }

    @ExceptionHandler(GeocodingFailedException.class)
    public ResponseEntity<Map<String, String>> handleGeocodingFailed(GeocodingFailedException exception) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("message", exception.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException exception) {
        Map<String, String> errors = new HashMap<>();
        for (FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
            errors.put(fieldError.getField(), fieldError.getDefaultMessage());
        }
        return ResponseEntity.badRequest().body(errors);
    }

    @ExceptionHandler({InventoryStockCheck.Unavailable.class, CallNotPermittedException.class})
    public ResponseEntity<Map<String, Object>> inventoryFallback(RuntimeException failure) {
        String code = failure instanceof CallNotPermittedException
                ? "INVENTORY_CIRCUIT_OPEN" : "INVENTORY_UNAVAILABLE";
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("message", "Inventory temporarily unavailable", "errorCode", code, "fallback", true));
    }

    @ExceptionHandler(InventoryStockCheck.Rejected.class)
    public ResponseEntity<Map<String, String>> inventoryRejected(InventoryStockCheck.Rejected failure) {
        String code = switch (failure.status) {
            case 404 -> "PRODUCT_NOT_FOUND";
            case 429 -> "INVENTORY_RATE_LIMITED";
            default -> "STOCK_CHECK_REJECTED";
        };
        return ResponseEntity.status(failure.status).body(Map.of("message", failure.getMessage(), "errorCode", code));
    }

    @ExceptionHandler(RequestNotPermitted.class)
    public ResponseEntity<Map<String, String>> handleRateLimit(RequestNotPermitted exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("errorCode", "RATE_LIMIT_EXCEEDED", "message", "Too many requests. Please try again in a moment."));
    }
}
