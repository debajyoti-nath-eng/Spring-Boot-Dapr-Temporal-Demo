package com.example.lending.dapr.workflow;

import com.example.lending.dapr.Model.LoanRequest;
import io.dapr.workflows.client.DaprWorkflowClient;
import io.dapr.workflows.client.WorkflowState;
import io.dapr.workflows.runtime.WorkflowRuntime;
import io.dapr.workflows.runtime.WorkflowRuntimeBuilder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("workflow")
@RequestMapping("/wf/loans")
public class WorkflowController {

    private final DaprWorkflowClient client;

    public WorkflowController(DaprWorkflowClient client) {
        this.client = client;
    }

    @PostMapping
    public Map<String, String> start(@RequestBody LoanRequest req) {
        String id = "loan-" + UUID.randomUUID().toString().substring(0, 8);
        client.scheduleNewWorkflow(LoanWorkflow.class, req, id);
        return Map.of("instanceId", id);
    }

    @PostMapping("/{id}/decision")
    public Map<String, Object> decide(@PathVariable String id, @RequestParam boolean approved) {
        client.raiseEvent(id, LoanWorkflow.UNDERWRITER_EVENT, approved);
        return Map.of("instanceId", id, "eventRaised", approved);
    }

    @GetMapping("/{id}")
    public Map<String, Object> status(@PathVariable String id) {
        WorkflowState s = client.getWorkflowState(id, true);
        var body = new LinkedHashMap<String, Object>();
        body.put("instanceId", id);
        body.put("status", s.getRuntimeStatus());
        body.put("output", s.isCompleted() ? s.readOutputAs(String.class) : null);
        return body;
    }

    /** Registers the workflow and activities with the sidecar's workflow engine. */
    @Configuration
    @Profile("workflow")
    static class WorkflowConfig {

        @Bean(destroyMethod = "close")
        WorkflowRuntime workflowRuntime() {
            WorkflowRuntime runtime = new WorkflowRuntimeBuilder()
                    .registerWorkflow(LoanWorkflow.class)
                    .registerActivity(CreditCheckActivity.class)
                    .registerActivity(DisburseActivity.class)
                    .build();
            runtime.start(false); // false = don't block the Spring start-up thread
            return runtime;
        }

        @Bean(destroyMethod = "close")
        DaprWorkflowClient daprWorkflowClient() {
            return new DaprWorkflowClient();
        }
    }
}
