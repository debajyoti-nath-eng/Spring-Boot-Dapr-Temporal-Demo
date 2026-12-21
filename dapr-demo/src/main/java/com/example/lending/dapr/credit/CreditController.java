package com.example.lending.dapr.credit;

import com.example.lending.dapr.Model.CreditScore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * credit-service: a plain REST endpoint. It knows nothing about Dapr; its sidecar
 * receives the invocation from loan-service's sidecar and forwards it here.
 */
@RestController
@Profile("credit")
public class CreditController {

    private static final Logger log = LoggerFactory.getLogger(CreditController.class);
    private final Map<String, AtomicInteger> calls = new ConcurrentHashMap<>();

    @GetMapping("/score/{applicant}")
    public ResponseEntity<CreditScore> score(@PathVariable String applicant) {
        int attempt = calls.computeIfAbsent(applicant, a -> new AtomicInteger())
                .incrementAndGet();
        log.info("score request for {} (attempt {})", applicant, attempt);

        // "flaky-*" applicants fail twice, so the Dapr resiliency retry policy has work to do
        if (applicant.startsWith("flaky") && attempt <= 2) {
            return ResponseEntity.status(503).build();
        }
        int score = 550 + Math.floorMod(applicant.hashCode(), 300);
        return ResponseEntity.ok(new CreditScore(applicant, score));
    }
}
