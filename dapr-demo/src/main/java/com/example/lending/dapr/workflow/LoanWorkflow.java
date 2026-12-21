package com.example.lending.dapr.workflow;

import com.example.lending.dapr.Model.LoanRequest;
import io.dapr.durabletask.TaskCanceledException;
import io.dapr.workflows.Workflow;
import io.dapr.workflows.WorkflowStub;
import io.dapr.workflows.WorkflowTaskOptions;
import io.dapr.workflows.WorkflowTaskRetryPolicy;
import java.time.Duration;

/**
 * Dapr Workflow: the same loan-approval steps as the Temporal sample, written against the
 * Dapr Workflow SDK. The code must be deterministic: it is replayed from history after a
 * restart.
 */
public class LoanWorkflow implements Workflow {

    static final String UNDERWRITER_EVENT = "underwriter-decision";

    @Override
    public WorkflowStub create() {
        return ctx -> {
            LoanRequest req = ctx.getInput(LoanRequest.class);
            var retry = new WorkflowTaskOptions(WorkflowTaskRetryPolicy.newBuilder()
                    .setMaxNumberOfAttempts(5)
                    .setFirstRetryInterval(Duration.ofSeconds(1))
                    .setBackoffCoefficient(2.0)
                    .build());

            int score = ctx.callActivity(CreditCheckActivity.class.getName(), req, retry,
                    Integer.class).await();
            if (!ctx.isReplaying()) {
                ctx.getLogger().info("{}: score {}", ctx.getInstanceId(), score);
            }
            if (score < 650) {
                ctx.complete("REJECTED: score " + score);
                return;
            }

            if (req.amount() > 500_000) {
                ctx.setCustomStatus("WAITING_FOR_UNDERWRITER");
                try {
                    boolean approved = ctx.waitForExternalEvent(UNDERWRITER_EVENT,
                            Duration.ofMinutes(2), Boolean.class).await();
                    if (!approved) {
                        ctx.complete("REJECTED: by underwriter");
                        return;
                    }
                } catch (TaskCanceledException timeout) {
                    ctx.complete("REJECTED: no underwriter decision within 2 minutes");
                    return;
                }
            }

            String ref = ctx.callActivity(DisburseActivity.class.getName(), req, String.class)
                    .await();
            ctx.complete("APPROVED: disbursed " + req.amount() + " ref " + ref);
        };
    }
}
