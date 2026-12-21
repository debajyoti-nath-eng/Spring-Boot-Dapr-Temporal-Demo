package com.example.lending.temporal;

import com.example.lending.temporal.LoanModel.LoanRequest;
import io.temporal.activity.Activity;
import io.temporal.failure.ApplicationFailure;
import io.temporal.spring.boot.ActivityImpl;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** A normal Spring bean: it can inject repositories, RestClient, KafkaTemplate and so on. */
@Component
@ActivityImpl(taskQueues = LoanApprovalWorkflow.TASK_QUEUE)
public class LoanActivitiesImpl implements LoanActivities {

    private static final Logger log = LoggerFactory.getLogger(LoanActivitiesImpl.class);

    @Override
    public int checkCredit(String applicant) {
        int attempt = Activity.getExecutionContext().getInfo().getAttempt();
        log.info("checkCredit({}) attempt {}", applicant, attempt);
        if (applicant.startsWith("flaky") && attempt <= 2) {
            // a transient failure: Temporal will retry it with back-off
            throw new IllegalStateException("credit bureau timed out");
        }
        if (applicant.startsWith("fraud")) {
            // a business failure: marked non-retryable, so it fails at once
            throw ApplicationFailure.newNonRetryableFailure("applicant on fraud list",
                    "FraudDetected");
        }
        return 550 + Math.floorMod(applicant.hashCode(), 300);
    }

    @Override
    public String reserveFunds(LoanRequest request) {
        String id = "RSV-" + UUID.randomUUID().toString().substring(0, 6);
        log.info("reserveFunds({}) -> {}", request.amount(), id);
        return id;
    }

    @Override
    public void releaseFunds(String reservationId) {
        log.info("COMPENSATE releaseFunds({})", reservationId);
    }

    @Override
    public String disburse(LoanRequest request, String reservationId) {
        log.info("disburse({}, {})", request.amount(), reservationId);
        if (request.applicant().startsWith("nobank")) {
            throw ApplicationFailure.newNonRetryableFailure("beneficiary account closed",
                    "AccountClosed");
        }
        return "PAY-" + UUID.randomUUID().toString().substring(0, 6);
    }

    @Override
    public void notifyApplicant(String applicant, String message) {
        log.info("notify {}: {}", applicant, message);
    }
}
