package com.mx.development.jose.said.payment;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class PaymentController {

    private final PaymentFacade facade;
    private final PaymentService paymentService;

    public PaymentController(PaymentFacade facade, PaymentService paymentService) {
        this.facade = facade;
        this.paymentService = paymentService;
    }

    @PostMapping("/payments")
    public ResponseEntity<PaymentResponse> createPayment(
            @RequestHeader("Idempotency-Key") String key,
            @RequestBody PaymentRequest request) {
        return facade.createPayment(key, request);
    }

    // Endpoint de apoyo para la demo: cuántos cobros se ejecutaron realmente
    @GetMapping("/payments/executions")
    public Map<String, Integer> executions() {
        return Map.of("executions", paymentService.getExecutions());
    }
}
