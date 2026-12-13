package com.banking.frauddetectionservice.service;

import com.banking.frauddetectionservice.client.AccountServiceClient;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BalanceReaderTest {
    private final AccountServiceClient client = mock(AccountServiceClient.class);
    private final BalanceReader reader = new BalanceReader(client);

    private FeignException failure(int code) {
        FeignException e = mock(FeignException.class);
        when(e.status()).thenReturn(code);
        return e;
    }

    @Test void retriesOnlyTemporaryFailures() {
        var error = failure(503);
        when(client.getBalance("a")).thenThrow(error).thenReturn(BigDecimal.TEN);
        assertEquals(BigDecimal.TEN, reader.getBalance("a"));
        verify(client,times(2)).getBalance("a");
    }

    @Test void rejectsInvalidRequestOnce() {
        var error = failure(404);
        when(client.getBalance("b")).thenThrow(error);
        assertThrows(FeignException.class, () -> reader.getBalance("b"));
        verify(client).getBalance("b");
    }

    @Test void opensAfterFiveExhaustedCalls() {
        var error = failure(502);
        when(client.getBalance("c")).thenThrow(error);
        for (int i=0; i<5; i++) assertThrows(FeignException.class, () -> reader.getBalance("c"));
        assertThrows(CallNotPermittedException.class, () -> reader.getBalance("c"));
        verify(client,times(15)).getBalance("c");
    }
}
