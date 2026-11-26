package com.mx.development.jose.said.payment;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentResponse(
        String paymentId,
        String status,
        BigDecimal amount,
        String currency,
        Instant processedAt) {
}
