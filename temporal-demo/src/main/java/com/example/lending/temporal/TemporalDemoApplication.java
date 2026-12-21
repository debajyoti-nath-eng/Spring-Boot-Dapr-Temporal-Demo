package com.example.lending.temporal;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Client and worker in one process. The starter creates the WorkflowClient, finds the
 * @WorkflowImpl / @ActivityImpl classes and starts a worker polling LOAN_APPROVAL_TQ.
 */
@SpringBootApplication
public class TemporalDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(TemporalDemoApplication.class, args);
    }
}
