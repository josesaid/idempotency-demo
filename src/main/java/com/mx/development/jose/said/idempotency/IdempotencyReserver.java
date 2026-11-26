package com.mx.development.jose.said.idempotency;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cada método se ejecuta en su propia transacción (REQUIRES_NEW),
 * así la reserva queda confirmada antes de llamar al proveedor de pagos.
 * Debe ser un bean separado: si se llama desde la misma clase, Spring ignora @Transactional.
 */
@Service
public class IdempotencyReserver {

    private final IdempotencyRepository repo;

    public IdempotencyReserver(IdempotencyRepository repo) {
        this.repo = repo;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reserve(String key, String requestHash) {
        // saveAndFlush fuerza el INSERT ahora; si la clave ya existe, lanza DataIntegrityViolationException
        repo.saveAndFlush(new IdempotencyRecord(key, requestHash));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(String key, String responseJson) {
        IdempotencyRecord record = repo.findByKey(key).orElseThrow();
        record.setStatus(IdempotencyRecord.Status.COMPLETED);
        record.setResponseBody(responseJson);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void release(String key) {
        repo.findByKey(key).ifPresent(repo::delete);
    }
}
