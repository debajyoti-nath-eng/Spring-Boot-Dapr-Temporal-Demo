package com.example.lending.dapr.workflow;

import com.example.lending.dapr.Model.LoanRequest;
import io.dapr.workflows.WorkflowActivity;
import io.dapr.workflows.WorkflowActivityContext;
import java.util.UUID;

public class DisburseActivity implements WorkflowActivity {

    @Override
    public Object run(WorkflowActivityContext ctx) {
        LoanRequest req = ctx.getInput(LoanRequest.class);
        String ref = "PAY-" + UUID.randomUUID().toString().substring(0, 6);
        ctx.getLogger().info("disbursing {} to {} ref {}", req.amount(), req.applicant(), ref);
        return ref;
    }
}
