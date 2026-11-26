package com.mx.development.jose.said.payment;

import java.math.BigDecimal;

public record PaymentRequest(
        String accountFrom,
        String accountTo,
        BigDecimal amount,
        String currency) {
}
