package com.example.lending.dapr;

/** Messages shared by the Dapr apps (plain records, serialised as JSON by the SDK). */
public final class Model {

    private Model() {
    }

    public record LoanRequest(String applicant, long amount) {
    }

    public record LoanApplication(String id, String applicant, long amount, int score,
                                  String status) {

        public LoanApplication withStatus(String newStatus) {
            return new LoanApplication(id, applicant, amount, score, newStatus);
        }
    }

    public record CreditScore(String applicant, int score) {
    }

    public record LoanDecisionEvent(String loanId, String applicant, long amount,
                                    String decision) {
    }
}
