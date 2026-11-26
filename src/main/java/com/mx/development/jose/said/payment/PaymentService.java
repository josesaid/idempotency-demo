package com.mx.development.jose.said.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Simula el cobro en un proveedor externo.
 * Cuenta cuántas veces se ejecutó realmente, para comprobar que no hay cobros duplicados.
 */
@Service
public class PaymentService {

    private final long delayMs;
    private final AtomicInteger executions = new AtomicInteger();

    public PaymentService(@Value("${app.payment.delay-ms:0}") long delayMs) {
        this.delayMs = delayMs;
    }

    public PaymentResponse process(PaymentRequest request) {
        executions.incrementAndGet();
        simulateLatency();
        return new PaymentResponse(
                UUID.randomUUID().toString(),
                "APPROVED",
                request.amount(),
                request.currency(),
                Instant.now());
    }

    public int getExecutions() {
        return executions.get();
    }

    private void simulateLatency() {
        if (delayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido durante el cobro", e);
        }
    }
}
