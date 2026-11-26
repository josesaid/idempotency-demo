package com.mx.development.jose.said.payment;

import com.mx.development.jose.said.idempotency.IdempotencyRecord;
import com.mx.development.jose.said.idempotency.IdempotencyRepository;
import com.mx.development.jose.said.idempotency.IdempotencyReserver;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;

@Service
public class PaymentFacade {

    private final IdempotencyRepository repo;
    private final IdempotencyReserver reserver;
    private final PaymentService paymentService;
    private final ObjectMapper mapper;

    public PaymentFacade(IdempotencyRepository repo,
                         IdempotencyReserver reserver,
                         PaymentService paymentService,
                         ObjectMapper mapper) {
        this.repo = repo;
        this.reserver = reserver;
        this.paymentService = paymentService;
        this.mapper = mapper;
    }

    public ResponseEntity<PaymentResponse> createPayment(String key, PaymentRequest request) {
        String hash = requestHash(request);

        Optional<IdempotencyRecord> existing = repo.findByKey(key);
        if (existing.isEmpty()) {
            try {
                reserver.reserve(key, hash);            // intentamos ser los primeros
            } catch (DataIntegrityViolationException e) {
                // Otra petición con la misma clave ganó la carrera: leemos su registro
                return handleExisting(repo.findByKey(key).orElseThrow(), hash);
            }
            return process(key, request);
        }
        return handleExisting(existing.get(), hash);
    }

    private ResponseEntity<PaymentResponse> process(String key, PaymentRequest request) {
        try {
            PaymentResponse response = paymentService.process(request);
            reserver.complete(key, toJson(response));
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        } catch (RuntimeException e) {
            reserver.release(key);                       // liberamos la clave para permitir reintento
            throw e;
        }
    }

    private ResponseEntity<PaymentResponse> handleExisting(IdempotencyRecord record, String hash) {
        if (!record.getRequestHash().equals(hash)) {
            return ResponseEntity.unprocessableEntity().build();   // misma clave, cuerpo distinto
        }
        if (record.getStatus() == IdempotencyRecord.Status.PROCESSING) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build(); // aún en curso
        }
        return ResponseEntity.ok(fromJson(record.getResponseBody()));  // repetir respuesta guardada
    }

    private String requestHash(PaymentRequest request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(mapper.writeValueAsBytes(request));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo calcular el hash de la petición", e);
        }
    }

    private String toJson(PaymentResponse response) {
        try {
            return mapper.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar la respuesta", e);
        }
    }

    private PaymentResponse fromJson(String json) {
        try {
            return mapper.readValue(json, PaymentResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo leer la respuesta guardada", e);
        }
    }
}
