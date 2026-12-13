package com.banking.frauddetectionservice.service;

import com.banking.frauddetectionservice.client.AccountServiceClient;
import feign.FeignException;
import feign.RetryableException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;
import java.time.Duration;

// Only reads are safe to repeat. An unavailable balance never implies fraud clearance.
@Component
public class BalanceReader {
    private final AccountServiceClient accounts;
    private final Retry retry = Retry.of("balance", RetryConfig.custom()
        .maxAttempts(3)
        .intervalFunction(IntervalFunction.ofExponentialBackoff(150L, 2.0))
        .retryOnException(BalanceReader::temporary).build());
    private final CircuitBreaker breaker = CircuitBreaker.of("balance",
        CircuitBreakerConfig.custom().slidingWindowSize(10).minimumNumberOfCalls(5)
            .failureRateThreshold(50).waitDurationInOpenState(Duration.ofSeconds(20))
            .permittedNumberOfCallsInHalfOpenState(2)
            .ignoreException(e -> !temporary(e)).build());

    public BalanceReader(AccountServiceClient accounts) { this.accounts = accounts; }

    private static boolean temporary(Throwable e) {
        return e instanceof RetryableException ||
            (e instanceof FeignException f && f.status() >= 500);
    }

    public BigDecimal getBalance(String account) {
        return breaker.executeSupplier(() -> retry.executeSupplier(() -> accounts.getBalance(account)));
    }
}
