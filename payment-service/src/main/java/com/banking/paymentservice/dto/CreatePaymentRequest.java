package com.banking.paymentservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CreatePaymentRequest {

    @NotBlank(message = "Account number is required")
    @jakarta.validation.constraints.Size(max = 100)
    private String accountNumber;

    @NotNull(message = "Amount is required")
    @jakarta.validation.constraints.Digits(integer = 13, fraction = 2)
    @Positive(message = "Amount must be positive")
    private BigDecimal amount;

    @jakarta.validation.constraints.Size(max = 255)
    private String description;
}
