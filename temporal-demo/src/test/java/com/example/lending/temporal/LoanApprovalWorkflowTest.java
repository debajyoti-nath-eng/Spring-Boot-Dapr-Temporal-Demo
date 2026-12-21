package com.example.lending.temporal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.example.lending.temporal.LoanModel.LoanRequest;
import com.example.lending.temporal.LoanModel.LoanResult;
import com.example.lending.temporal.LoanModel.UnderwriterDecision;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Runs the real workflow on an in-memory Temporal service. Time skipping makes a
 * one-day timer finish in milliseconds.
 */
class LoanApprovalWorkflowTest {

    private TestWorkflowEnvironment env;
    private WorkflowClient client;
    private LoanActivities activities;

    @BeforeEach
    void setUp() {
        env = TestWorkflowEnvironment.newInstance();
        Worker worker = env.newWorker(LoanApprovalWorkflow.TASK_QUEUE);
        worker.registerWorkflowImplementationTypes(LoanApprovalWorkflowImpl.class);
        activities = spy(new LoanActivitiesImpl());
        worker.registerActivitiesImplementations(activities);
        env.start();
        client = env.getWorkflowClient();
    }

    @AfterEach
    void tearDown() {
        env.close();
    }

    private LoanApprovalWorkflow stub(String id) {
        return client.newWorkflowStub(LoanApprovalWorkflow.class, WorkflowOptions.newBuilder()
                .setWorkflowId(id).setTaskQueue(LoanApprovalWorkflow.TASK_QUEUE).build());
    }

    @Test
    void smallLoanWithGoodScoreIsApproved() {
        LoanResult r = stub("t1").process(new LoanRequest("t1", "alice", 20_000, 60));
        assertThat(r.status()).isEqualTo("APPROVED");
        verify(activities, never()).releaseFunds(anyString());
    }

    @Test
    void lowScoreIsRejected() {
        LoanResult r = stub("t2").process(new LoanRequest("t2", "erin", 20_000, 60));
        assertThat(r.status()).isEqualTo("REJECTED");
        assertThat(r.detail()).contains("560");
    }

    @Test
    void transientFailuresAreRetried() {
        LoanResult r = stub("t3").process(new LoanRequest("t3", "flaky-kim", 20_000, 60));
        assertThat(r.status()).isEqualTo("APPROVED");
    }

    @Test
    void nonRetryableFailureFailsFast() {
        LoanResult r = stub("t4").process(new LoanRequest("t4", "fraud-tom", 20_000, 60));
        assertThat(r.detail()).contains("fraud list");
    }

    @Test
    void largeLoanTimesOutWithoutUnderwriter() {
        long start = System.currentTimeMillis();
        LoanResult r = stub("t5").process(new LoanRequest("t5", "bob", 900_000, 86_400));
        assertThat(r.status()).isEqualTo("REJECTED");
        assertThat(r.detail()).contains("86400s");
        // a whole day of workflow time passed in well under a minute of wall time
        assertThat(System.currentTimeMillis() - start).isLessThan(30_000);
    }

    @Test
    void largeLoanApprovedBySignal() {
        LoanApprovalWorkflow wf = stub("t6");
        WorkflowClient.start(wf::process, new LoanRequest("t6", "bob", 900_000, 3_600));
        env.sleep(Duration.ofMinutes(5));
        assertThat(wf.getStatus()).isEqualTo("WAITING_FOR_UNDERWRITER");
        wf.underwriterDecision(new UnderwriterDecision(true, "uw-priya"));
        LoanResult r = client.newUntypedWorkflowStub("t6").getResult(LoanResult.class);
        assertThat(r.status()).isEqualTo("APPROVED");
    }

    @Test
    void failedDisbursementIsCompensated() {
        LoanResult r = stub("t7").process(new LoanRequest("t7", "nobank-ann", 20_000, 60));
        assertThat(r.status()).isEqualTo("COMPENSATED");
        verify(activities).releaseFunds(anyString());
    }
}
