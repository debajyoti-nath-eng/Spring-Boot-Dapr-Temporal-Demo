package com.example.lending.temporal;

import com.example.lending.temporal.LoanModel.LoanRequest;
import com.example.lending.temporal.LoanModel.LoanResult;
import com.example.lending.temporal.LoanModel.UnderwriterDecision;
import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.SignalMethod;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

@WorkflowInterface
public interface LoanApprovalWorkflow {

    String TASK_QUEUE = "LOAN_APPROVAL_TQ";

    /** The entry point. It may run for seconds or for months. */
    @WorkflowMethod
    LoanResult process(LoanRequest request);

    /** Signal: an external, asynchronous input that is written into the history. */
    @SignalMethod
    void underwriterDecision(UnderwriterDecision decision);

    /** Query: a read-only look at the workflow's state. It never changes the history. */
    @QueryMethod
    String getStatus();
}
