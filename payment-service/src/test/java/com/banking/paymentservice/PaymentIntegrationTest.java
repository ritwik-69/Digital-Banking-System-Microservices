package com.banking.paymentservice;

import com.banking.paymentservice.dto.CreatePaymentRequest;
import com.banking.paymentservice.service.OrderProvider;
import com.banking.paymentservice.service.PaymentService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:payments;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
    "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.open-in-view=false",
    "razorpay.webhook-secret=test-only", "spring.jpa.show-sql=false"
})
@AutoConfigureMockMvc
class PaymentIntegrationTest {
    @MockBean OrderProvider provider;
    @MockBean KafkaTemplate<String,Object> events;
    @Autowired PaymentService payments;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    private static final String PATH = "/api/v1/payments/create-order";

    private CreatePaymentRequest order() {
        return new CreatePaymentRequest("example", new BigDecimal("42.50"), "sample");
    }

    @Test void replayAndConflict() throws Exception {
        when(provider.create(any())).thenReturn("order-1");
        String body = json.writeValueAsString(order());
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(PATH).header("Idempotency-Key","repeat-001").contentType("application/json").content(body))
               .andExpect(status().isCreated()).andExpect(jsonPath("$.razorpayOrderId").value("order-1"));
        }
        mvc.perform(post(PATH).header("Idempotency-Key","repeat-001").contentType("application/json")
            .content(body.replace("42.50","43.50"))).andExpect(status().isConflict());
        mvc.perform(post(PATH).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        verify(provider,times(1)).create(any());
    }

    @Test void overlappingCallsDoNotRepeatProviderWork() throws Exception {
        CountDownLatch inside = new CountDownLatch(1), release = new CountDownLatch(1);
        when(provider.create(any())).thenAnswer(invocation -> {
            inside.countDown();
            assertTrue(release.await(10,TimeUnit.SECONDS));
            return "order-2";
        });
        var winner = CompletableFuture.supplyAsync(() -> payments.createPaymentOrder("race-001",order()));
        try {
            assertTrue(inside.await(10,TimeUnit.SECONDS));
            var e = assertThrows(ResponseStatusException.class, () -> payments.createPaymentOrder("race-001",order()));
            assertEquals(409,e.getStatusCode().value());
        } finally { release.countDown(); }
        assertEquals("order-2",winner.get(10,TimeUnit.SECONDS).getRazorpayOrderId());
        verify(provider,times(1)).create(any());
    }

    @Test void uncertainOrderIsNotReissued() throws Exception {
        when(provider.create(any())).thenThrow(new IllegalStateException());
        for (int expected : new int[]{503,409}) {
            var e = assertThrows(ResponseStatusException.class, () -> payments.createPaymentOrder("unknown-01",order()));
            assertEquals(expected,e.getStatusCode().value());
        }
        verify(provider,times(1)).create(any());
    }

    @Test void webhookVerifiesRawBodyAndIgnoresDuplicates() throws Exception {
        when(provider.create(any())).thenReturn("order-3");
        payments.createPaymentOrder("webhook-01",order());
        byte[] payload = """
            {"event":"payment.captured","payload":{"payment":{"entity":
              {"order_id":"order-3","id":"paid-3","amount":4250,"currency":"INR"}}}}
            """.getBytes();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("test-only".getBytes(),"HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal(payload));
        assertThrows(ResponseStatusException.class, () -> payments.handleWebhook("invalid",payload));
        when(events.send(anyString(),anyString(),any())).thenReturn(CompletableFuture.completedFuture(null));
        payments.handleWebhook(signature,payload);
        payments.handleWebhook(signature,payload);
        verify(events,times(1)).send(eq("payment.completed"),anyString(),any());
    }
}
