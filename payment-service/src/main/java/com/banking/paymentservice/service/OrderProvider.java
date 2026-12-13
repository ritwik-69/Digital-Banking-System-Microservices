package com.banking.paymentservice.service;

import com.banking.paymentservice.model.Payment;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class OrderProvider {
    @Value("${razorpay.key-id}") private String keyId;
    @Value("${razorpay.key-secret}") private String keySecret;
    @Value("${payments.mock:false}") private boolean mock;

    public String create(Payment payment) throws RazorpayException {
        if (mock) return "mock_" + payment.getId();
        if (keyId.isBlank() || keySecret.isBlank()) {
            throw new IllegalStateException("Order provider not configured");
        }
        JSONObject body = new JSONObject();
        body.put("amount", payment.getAmount().movePointRight(2).longValueExact());
        body.put("currency", payment.getCurrency());
        body.put("receipt", payment.getId());
        return new RazorpayClient(keyId, keySecret).orders.create(body).get("id");
    }

    public String publicKey() {
        return mock ? "local-mock" : keyId;
    }
}
