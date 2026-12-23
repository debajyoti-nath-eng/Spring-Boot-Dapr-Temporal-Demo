# Spring Boot + Dapr + Temporal Demo

One small lending domain (apply for a loan, score the applicant, decide, notify,
wait for an underwriter, disburse) built twice:

| Module | What it shows |
|---|---|
| `dapr-demo` | Dapr building blocks from Spring Boot: service invocation with a resiliency policy, state with ETags (first-write concurrency), pub/sub with CloudEvents and `@Topic`, a cron input binding, a scoped secret store, Zipkin tracing, and Dapr Workflow. One jar runs as four apps by Spring profile. |
| `temporal-demo` | Temporal durable execution: a `LoanApprovalWorkflow` with activity retries and timeouts, a non-retryable failure, a signal and a query, a durable timer that waits for an underwriter, and a Saga that compensates a failed disbursement. Seven JUnit tests run it in memory with time skipping. |

Stack: JDK 21, Spring Boot 3.5.16, Dapr 1.19.3 (Java SDK 1.19.3), Temporal Java SDK 1.42.0
with `temporal-spring-boot-starter`, Redis 7, Zipkin, Podman (Docker works the same).

## Layout

```
dapr-demo/
  src/main/java/com/example/lending/dapr/
    loan/          LoanController: invoke credit-service, save state, publish event
    credit/        CreditController: score; "flaky-*" applicants fail twice with 503
    notification/  @Topic subscriber and the cron binding endpoint
    workflow/      Dapr Workflow: LoanWorkflow, activities, WorkflowController
  components/      self-hosted components (dapr run -f dapr.yaml)
  podman/          compose.yaml: apps + daprd sidecars + Redis, Zipkin, placement, scheduler
temporal-demo/
  src/main/java/com/example/lending/temporal/
    LoanApprovalWorkflow(Impl), LoanActivities(Impl), LoanController
  src/test/java/.../LoanApprovalWorkflowTest.java
```

## Documentation

- [Architecture Overview](docs/ARCHITECTURE.md) - component diagrams, deployment,
  sequence flows, state machines, APIs, and reliability characteristics.
- [Business Concept and Loan Processing Guide](docs/BUSINESS.md) - participants,
  policy rules, customer journey, scenarios, outcomes, risks, and KPIs.

## Build and test

```bash
mvn package            # builds both modules and runs the Temporal tests
```

## Run the Dapr demo (containers)

Each app gets its own `daprd` sidecar sharing its network namespace, the same shape as a
Kubernetes pod with an injected sidecar.

```bash
mvn -pl dapr-demo -am package -DskipTests
podman compose -f dapr-demo/podman/compose.yaml up -d

# invocation + resiliency: flaky-kim fails twice at credit-service, the sidecar retries
curl -s localhost:8081/loans -H 'Content-Type: application/json' \
     -d '{"applicant":"flaky-kim","amount":40000}'

# state with ETag: read, then cancel with If-Match (a stale ETag gets 409)
curl -s localhost:8081/loans/<loanId>
curl -s -X PUT localhost:8081/loans/<loanId>/cancel -H 'If-Match: 1'

# Dapr Workflow: a large loan waits for an external event
curl -s localhost:8084/wf/loans -H 'Content-Type: application/json' \
     -d '{"applicant":"bob","amount":800000}'
curl -s -X POST "localhost:8084/wf/loans/<instanceId>/decision?approved=true"

# traces: http://localhost:9411
podman compose -f dapr-demo/podman/compose.yaml down
```

With the Dapr CLI installed you can instead run `dapr init` and `dapr run -f dapr.yaml`
from `dapr-demo/` (uses `components/` and Redis on localhost:6379).

The secret in `secrets/secrets.json` is a dummy value for the local file secret store.
Use a real secret store (Vault, Key Vault, Kubernetes secrets) for anything else.

## Run the Temporal demo

```bash
temporal server start-dev            # server on :7233, Web UI on http://localhost:8233
mvn -pl temporal-demo spring-boot:run   # REST on :8088, worker on LOAN_APPROVAL_TQ

curl -s localhost:8088/loans -H 'Content-Type: application/json' \
     -d '{"applicant":"alice","amount":25000}'
curl -s localhost:8088/loans/<workflowId>/result

# large loan: waits for a signal (or times out)
curl -s localhost:8088/loans -H 'Content-Type: application/json' \
     -d '{"applicant":"bob","amount":800000,"approvalTimeoutSeconds":3600}'
curl -s localhost:8088/loans/<workflowId>/status
curl -s -X POST localhost:8088/loans/<workflowId>/decision -H 'Content-Type: application/json' \
     -d '{"approved":true,"underwriter":"uw-priya"}'
```

Applicants that trigger behaviour: `flaky-*` (activity fails twice, then succeeds),
`fraud-*` (non-retryable failure), `nobank-*` (disbursement fails, Saga releases funds),
any applicant scoring below 650 is rejected.

Kill the app while a loan is waiting and start it again: the workflow resumes from its
event history without repeating completed activities.

## License

MIT
