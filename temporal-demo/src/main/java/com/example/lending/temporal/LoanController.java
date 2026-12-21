package com.example.lending.temporal;

import com.example.lending.temporal.LoanModel.LoanRequest;
import com.example.lending.temporal.LoanModel.LoanResult;
import com.example.lending.temporal.LoanModel.UnderwriterDecision;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.web.bind.annotation.*;

/** Client side: starts workflows, sends signals, runs queries. It runs no workflow code. */
@RestController
@RequestMapping("/loans")
public class LoanController {

    private final WorkflowClient client;

    public LoanController(WorkflowClient client) {
        this.client = client;
    }

    public record StartLoan(String applicant, long amount, Long approvalTimeoutSeconds) {
    }

    @PostMapping
    public Map<String, String> start(@RequestBody StartLoan body) {
        String loanId = "loan-" + UUID.randomUUID().toString().substring(0, 8);
        long timeout = body.approvalTimeoutSeconds() == null ? 3600
                : body.approvalTimeoutSeconds();
        LoanApprovalWorkflow wf = client.newWorkflowStub(LoanApprovalWorkflow.class,
                WorkflowOptions.newBuilder()
                        // business id: a second start while this one runs is rejected
                        .setWorkflowId(loanId)
                        .setTaskQueue(LoanApprovalWorkflow.TASK_QUEUE)
                        .setWorkflowExecutionTimeout(Duration.ofDays(30))
                        .build());
        WorkflowExecution run = WorkflowClient.start(wf::process,
                new LoanRequest(loanId, body.applicant(), body.amount(), timeout));
        return Map.of("workflowId", run.getWorkflowId(), "runId", run.getRunId());
    }

    @GetMapping("/{id}/status")
    public Map<String, String> status(@PathVariable String id) {
        LoanApprovalWorkflow wf = client.newWorkflowStub(LoanApprovalWorkflow.class, id);
        return Map.of("workflowId", id, "status", wf.getStatus());
    }

    @PostMapping("/{id}/decision")
    public Map<String, Object> decide(@PathVariable String id,
                                      @RequestBody UnderwriterDecision d) {
        client.newWorkflowStub(LoanApprovalWorkflow.class, id).underwriterDecision(d);
        return Map.of("workflowId", id, "signalled", d);
    }

    @GetMapping("/{id}/result")
    public LoanResult result(@PathVariable String id) throws Exception {
        WorkflowStub stub = client.newUntypedWorkflowStub(id);
        return stub.getResult(30, TimeUnit.SECONDS, LoanResult.class);
    }
}
