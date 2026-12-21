package com.example.lending.dapr.loan;

import com.example.lending.dapr.Model.CreditScore;
import com.example.lending.dapr.Model.LoanApplication;
import com.example.lending.dapr.Model.LoanDecisionEvent;
import com.example.lending.dapr.Model.LoanRequest;
import io.dapr.client.DaprClient;
import io.dapr.client.domain.State;
import io.dapr.client.domain.StateOptions;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

/**
 * loan-service: uses four Dapr building blocks through the sidecar.
 * Service invocation (credit-service), state (statestore), pub/sub (pubsub) and secrets.
 */
@RestController
@Profile("loan")
@RequestMapping("/loans")
public class LoanController {

    private static final Logger log = LoggerFactory.getLogger(LoanController.class);
    static final String STATE_STORE = "statestore";
    static final String PUBSUB = "pubsub";
    static final String TOPIC = "loan-decisions";

    private final DaprClient dapr;
    private final RestClient sidecar;

    public LoanController(DaprClient dapr, RestClient.Builder builder) {
        this.dapr = dapr;
        // "dapr run" tells the app where its sidecar listens
        String port = System.getenv().getOrDefault("DAPR_HTTP_PORT", "3500");
        this.sidecar = builder.baseUrl("http://localhost:" + port).build();
    }

    @PostMapping
    public LoanApplication apply(@RequestBody LoanRequest req) {
        String id = UUID.randomUUID().toString().substring(0, 8);

        // 1. Service invocation: plain HTTP to OUR sidecar; the dapr-app-id header names the
        //    target app. The sidecar finds it, adds mTLS, retries and tracing.
        CreditScore credit = sidecar.get().uri("/score/{applicant}", req.applicant())
                .header("dapr-app-id", "credit-service")
                .retrieve().body(CreditScore.class);

        String decision = credit.score() >= 650 ? "APPROVED" : "REJECTED";
        var loan = new LoanApplication(id, req.applicant(), req.amount(), credit.score(),
                decision);

        // 2. State: save under key "loan-<id>" in whatever store "statestore" points to
        dapr.saveState(STATE_STORE, "loan-" + id, loan).block();

        // 3. Pub/sub: publish an event; Dapr wraps it in a CloudEvent
        var event = new LoanDecisionEvent(id, req.applicant(), req.amount(), decision);
        dapr.publishEvent(PUBSUB, TOPIC, event).block();

        log.info("loan {} for {} -> score {} -> {}", id, req.applicant(), credit.score(),
                decision);
        return loan;
    }

    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable String id) {
        State<LoanApplication> s = dapr.getState(STATE_STORE, "loan-" + id,
                LoanApplication.class).block();
        if (s.getValue() == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(Map.of("etag", s.getEtag(), "loan", s.getValue()));
    }

    /** Optimistic concurrency: the write succeeds only if the caller's ETag is current. */
    @PutMapping("/{id}/cancel")
    public ResponseEntity<Object> cancel(@PathVariable String id,
                                         @RequestHeader("If-Match") String etag) {
        State<LoanApplication> s = dapr.getState(STATE_STORE, "loan-" + id,
                LoanApplication.class).block();
        var options = new StateOptions(StateOptions.Consistency.STRONG,
                StateOptions.Concurrency.FIRST_WRITE);
        try {
            dapr.saveState(STATE_STORE, "loan-" + id, etag,
                    s.getValue().withStatus("CANCELLED"), options).block();
            return ResponseEntity.ok(Map.of("cancelled", id));
        } catch (RuntimeException e) {
            log.warn("cancel {} refused: {}", id, e.getMessage());
            return ResponseEntity.status(409).body(Map.of("error", "stale ETag " + etag));
        }
    }

    /** Secrets: from the "secretstore" component (a local file here, Vault in production). */
    @GetMapping("/bureau-key")
    public Map<String, Object> bureauKey() {
        Map<String, String> secret = dapr.getSecret("secretstore", "bureau-api-key").block();
        String value = secret.get("bureau-api-key");
        return Map.of("key", "bureau-api-key", "length", value.length(),
                "preview", value.substring(0, 4) + "****");
    }
}
