package com.example.lending.temporal;

import com.example.lending.temporal.LoanModel.LoanRequest;
import io.temporal.activity.ActivityInterface;

/** Activities do the real work (HTTP, DB, messaging). Temporal retries them on failure. */
@ActivityInterface
public interface LoanActivities {

    int checkCredit(String applicant);

    String reserveFunds(LoanRequest request);

    void releaseFunds(String reservationId);

    String disburse(LoanRequest request, String reservationId);

    void notifyApplicant(String applicant, String message);
}
