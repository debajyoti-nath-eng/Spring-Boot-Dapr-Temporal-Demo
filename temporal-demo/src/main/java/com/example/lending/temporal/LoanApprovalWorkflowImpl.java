package com.example.lending.temporal;

import com.example.lending.temporal.LoanModel.LoanRequest;
import com.example.lending.temporal.LoanModel.LoanResult;
import com.example.lending.temporal.LoanModel.UnderwriterDecision;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.spring.boot.WorkflowImpl;
import io.temporal.workflow.Saga;
import io.temporal.workflow.Workflow;
import java.time.Duration;
import org.slf4j.Logger;

/**
 * Deterministic orchestration code. No threads, no I/O, no System.currentTimeMillis():
 * use Workflow.* APIs instead, because Temporal replays this method from history.
 */
@WorkflowImpl(taskQueues = LoanApprovalWorkflow.TASK_QUEUE)
public class LoanApprovalWorkflowImpl implements LoanApprovalWorkflow {

    private static final Logger log = Workflow.getLogger(LoanApprovalWorkflowImpl.class);
    private static final long UNDERWRITER_LIMIT = 500_000;

    private final LoanActivities activities = Workflow.newActivityStub(LoanActivities.class,
            ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofSeconds(10))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setInitialInterval(Duration.ofSeconds(1))
                            .setBackoffCoefficient(2.0)
                            .setMaximumAttempts(5)
                            .setDoNotRetry(IllegalArgumentException.class.getName())
                            .build())
                    .build());

    private String status = "RECEIVED";
    private UnderwriterDecision decision;

    @Override
    public LoanResult process(LoanRequest req) {
        status = "CREDIT_CHECK";
        int score;
        try {
            score = activities.checkCredit(req.applicant());
        } catch (ActivityFailure e) {
            return finish(req, "REJECTED", "credit check failed: " + e.getCause().getMessage());
        }
        log.info("{} score {}", req.loanId(), score);
        if (score < 650) {
            return finish(req, "REJECTED", "score " + score + " is below 650");
        }

        if (req.amount() > UNDERWRITER_LIMIT) {
            status = "WAITING_FOR_UNDERWRITER";
            // a durable timer: survives worker restarts, costs nothing while waiting
            boolean signalled = Workflow.await(Duration.ofSeconds(req.approvalTimeoutSeconds()),
                    () -> decision != null);
            if (!signalled) {
                return finish(req, "REJECTED", "no underwriter decision in "
                        + req.approvalTimeoutSeconds() + "s");
            }
            if (!decision.approved()) {
                return finish(req, "REJECTED", "declined by " + decision.underwriter());
            }
        }

        // Saga: every completed step registers its undo; on failure run them in reverse
        Saga saga = new Saga(new Saga.Options.Builder().setParallelCompensation(false).build());
        try {
            status = "RESERVING_FUNDS";
            String reservation = activities.reserveFunds(req);
            saga.addCompensation(activities::releaseFunds, reservation);

            status = "DISBURSING";
            String payment = activities.disburse(req, reservation);
            return finish(req, "APPROVED", "score " + score + ", payment " + payment);
        } catch (ActivityFailure e) {
            saga.compensate();
            return finish(req, "COMPENSATED", e.getCause().getMessage());
        }
    }

    private LoanResult finish(LoanRequest req, String outcome, String detail) {
        status = outcome;
        activities.notifyApplicant(req.applicant(), outcome + " - " + detail);
        return new LoanResult(req.loanId(), outcome, detail);
    }

    @Override
    public void underwriterDecision(UnderwriterDecision d) {
        this.decision = d;
    }

    @Override
    public String getStatus() {
        return status;
    }
}
