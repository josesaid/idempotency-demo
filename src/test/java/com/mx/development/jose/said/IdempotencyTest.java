package com.mx.development.jose.said;

import com.mx.development.jose.said.payment.PaymentRequest;
import com.mx.development.jose.said.payment.PaymentResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.payment.delay-ms=300")
class IdempotencyTest {

    @Autowired
    private TestRestTemplate rest;

    private static PaymentRequest request(String amount) {
        return new PaymentRequest("ACC-1", "ACC-2", new BigDecimal(amount), "MXN");
    }

    private ResponseEntity<PaymentResponse> post(String key, PaymentRequest body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return rest.exchange("/payments", org.springframework.http.HttpMethod.POST,
                new HttpEntity<>(body, headers), PaymentResponse.class);
    }

    private int executions() {
        return rest.getForObject("/payments/executions", Map.class).get("executions") instanceof Integer i ? i : -1;
    }

    @Test
    void primeraPeticionCobra_reintentoDevuelveLoMismo() {
        String key = UUID.randomUUID().toString();
        int before = executions();

        ResponseEntity<PaymentResponse> first = post(key, request("150.00"));
        ResponseEntity<PaymentResponse> second = post(key, request("150.00"));

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody().paymentId()).isEqualTo(first.getBody().paymentId());
        assertThat(executions() - before).isEqualTo(1);
    }

    @Test
    void mismaClaveConOtroCuerpo_devuelve422() {
        String key = UUID.randomUUID().toString();
        post(key, request("100.00"));

        ResponseEntity<PaymentResponse> conflicto = post(key, request("999.00"));

        assertThat(conflicto.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void peticionesConcurrentesMismaClave_cobranUnaSolaVez() throws Exception {
        String key = UUID.randomUUID().toString();
        int before = executions();
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);

        List<Callable<ResponseEntity<PaymentResponse>>> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            tasks.add(() -> post(key, request("250.00")));
        }
        List<Future<ResponseEntity<PaymentResponse>>> futures = pool.invokeAll(tasks);
        pool.shutdown();

        List<HttpStatus> statuses = new ArrayList<>();
        for (Future<ResponseEntity<PaymentResponse>> f : futures) {
            statuses.add((HttpStatus) f.get().getStatusCode());
        }

        assertThat(executions() - before).as("cobros reales ejecutados").isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == HttpStatus.CREATED).count()).isEqualTo(1);
        assertThat(statuses).allMatch(s -> s == HttpStatus.CREATED
                || s == HttpStatus.OK || s == HttpStatus.CONFLICT);
    }
}
