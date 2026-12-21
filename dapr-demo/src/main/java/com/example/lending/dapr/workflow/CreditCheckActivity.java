package com.example.lending.dapr.workflow;

import com.example.lending.dapr.Model.LoanRequest;
import io.dapr.workflows.WorkflowActivity;
import io.dapr.workflows.WorkflowActivityContext;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Activity: side effects (I/O, randomness, clocks) belong here, never in the workflow body. */
public class CreditCheckActivity implements WorkflowActivity {

    private static final Map<String, AtomicInteger> ATTEMPTS = new ConcurrentHashMap<>();

    @Override
    public Object run(WorkflowActivityContext ctx) {
        LoanRequest req = ctx.getInput(LoanRequest.class);
        int attempt = ATTEMPTS.computeIfAbsent(req.applicant(), a -> new AtomicInteger())
                .incrementAndGet();
        ctx.getLogger().info("credit check for {} (attempt {})", req.applicant(), attempt);
        if (req.applicant().startsWith("flaky") && attempt <= 2) {
            throw new IllegalStateException("credit bureau timed out");
        }
        return 550 + Math.floorMod(req.applicant().hashCode(), 300);
    }
}
