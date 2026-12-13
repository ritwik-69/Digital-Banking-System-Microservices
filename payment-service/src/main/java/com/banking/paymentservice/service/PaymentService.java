package com.banking.paymentservice.service;

import com.banking.paymentservice.dto.CreatePaymentRequest;
import com.banking.paymentservice.dto.PaymentOrderResponse;
import com.banking.paymentservice.model.Payment;
import com.banking.paymentservice.model.PaymentStatus;
import com.banking.paymentservice.repository.PaymentRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.razorpay.RazorpayException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class PaymentService {
    private final PaymentRepository repository;
    private final KafkaTemplate<String, Object> events;
    private final OrderProvider provider;
    private final ObjectMapper json;
    @Value("${razorpay.webhook-secret}") private String webhookSecret;

    private String digest(String key) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{8,128}"))
            throw new ResponseStatusException(BAD_REQUEST, "Invalid Idempotency-Key");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    // Each repository save commits independently. Reserve before contacting the provider.
    public PaymentOrderResponse createPaymentOrder(String key, CreatePaymentRequest input) {
        String hash = digest(key);
        var existing = repository.findByRequestHash(hash);
        if (existing.isPresent()) return replay(existing.get(), input);
        Payment p = new Payment();
        p.setRequestHash(hash);
        p.setAccountNumber(input.getAccountNumber());
        p.setAmount(input.getAmount());
        p.setDescription(input.getDescription());
        p.setCurrency("INR");
        p.setStatus(PaymentStatus.PENDING);
        try {
            p = repository.saveAndFlush(p);
        } catch (DataIntegrityViolationException race) {
            return replay(repository.findByRequestHash(hash).orElseThrow(() -> race), input);
        }
        try {
            p.setRazorpayOrderId(provider.create(p));
        } catch (RazorpayException | RuntimeException failure) {
            // Unknown outcome. Do not blindly create another financial order.
            throw new ResponseStatusException(SERVICE_UNAVAILABLE, "Order needs reconciliation");
        }
        p.setStatus(PaymentStatus.CREATED);
        return response(repository.saveAndFlush(p));
    }

    private PaymentOrderResponse replay(Payment p, CreatePaymentRequest input) {
        if (!p.getAccountNumber().equals(input.getAccountNumber())
                || p.getAmount().compareTo(input.getAmount()) != 0
                || !Objects.equals(p.getDescription(), input.getDescription()))
            throw new ResponseStatusException(CONFLICT, "Key already used for another request");
        if (p.getRazorpayOrderId() == null)
            throw new ResponseStatusException(CONFLICT, "Order pending reconciliation");
        return response(p);
    }

    private PaymentOrderResponse response(Payment p) {
        return new PaymentOrderResponse(p.getId(), p.getRazorpayOrderId(), p.getAmount(),
            p.getCurrency(), provider.publicKey(), p.getStatus().name());
    }

    private boolean authentic(String signature, byte[] payload) {
        if (webhookSecret.isBlank() || signature == null || !signature.matches("[a-fA-F0-9]{64}")) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return MessageDigest.isEqual(mac.doFinal(payload), HexFormat.of().parseHex(signature));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional
    public void handleWebhook(String signature, byte[] payload) throws IOException {
        if (!authentic(signature, payload)) throw new ResponseStatusException(UNAUTHORIZED);
        var data = json.readTree(payload);
        String event = data.path("event").asText();
        boolean success = "payment.captured".equals(event);
        if (!success && !"payment.failed".equals(event)) return;
        var entity = data.at("/payload/payment/entity");
        var p = repository.findByRazorpayOrderId(entity.path("order_id").asText())
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (p.getStatus() == PaymentStatus.COMPLETED || p.getStatus() == PaymentStatus.REFUNDED) return;
        if (!success && p.getStatus() == PaymentStatus.FAILED) return;
        String id = entity.path("id").asText();
        if (id.isBlank() || !p.getCurrency().equals(entity.path("currency").asText())
                || entity.path("amount").asLong(-1) != p.getAmount().movePointRight(2).longValueExact())
            throw new ResponseStatusException(BAD_REQUEST);
        p.setRazorpayPaymentId(id);
        p.setStatus(success ? PaymentStatus.COMPLETED : PaymentStatus.FAILED);
        p.setFailureReason(success ? null : "Provider reported payment failure");
        var body = Map.<String,Object>of("paymentId", p.getId(), "accountNumber", p.getAccountNumber(),
            "amount", p.getAmount(), "razorpayPaymentId", id, "reason", success ? "Captured" : p.getFailureReason());
        try {
            events.send(success ? "payment.completed" : "payment.failed", p.getId(), body)
                .get(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        } catch (Exception e) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        }
    }
}
