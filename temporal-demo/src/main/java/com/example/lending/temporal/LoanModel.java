package com.example.lending.temporal;

/** Workflow inputs and outputs. Temporal serialises them as JSON into the event history. */
public final class LoanModel {

    private LoanModel() {
    }

    /** approvalTimeoutSeconds: how long to wait for an underwriter on a large loan. */
    public record LoanRequest(String loanId, String applicant, long amount,
                              long approvalTimeoutSeconds) {
    }

    public record LoanResult(String loanId, String status, String detail) {
    }

    public record UnderwriterDecision(boolean approved, String underwriter) {
    }
}
