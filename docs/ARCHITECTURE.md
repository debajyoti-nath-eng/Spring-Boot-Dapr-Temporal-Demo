# Architecture Overview

## Purpose

This repository demonstrates two approaches to durable loan approval processing in Spring Boot:

| Module | Orchestration platform | Primary demonstration |
|---|---|---|
| `dapr-demo` | Dapr building blocks and Dapr Workflow | Sidecars, service invocation, state, pub/sub, bindings, secrets, tracing, and workflow timers |
| `temporal-demo` | Temporal Server | Durable workflow history, activity retries, signals, queries, timers, and compensation |

Both modules implement the same lending concepts while deliberately showing different infrastructure models.

## System context

```mermaid
flowchart LR
    Client["API Client / Demo User"]

    subgraph Dapr["Dapr Lending Demonstration"]
        DLoan["Loan Service<br/>:8081"]
        DCredit["Credit Service<br/>:8082"]
        DNotify["Notification Service<br/>:8083"]
        DWorkflow["Workflow Service<br/>:8084"]
        Redis[("Redis State Store")]
        Zipkin["Zipkin Tracing"]
    end

    subgraph Temporal["Temporal Lending Demonstration"]
        TAPI["Loan REST API<br/>:8088"]
        TWorker["Workflow + Activities<br/>Worker"]
        TServer[("Temporal Server")]
        THistory[("Durable Event History")]
    end

    Client --> DLoan
    Client --> DWorkflow
    Client --> TAPI
    DLoan --> DCredit
    DLoan --> Redis
    DLoan -. loan decision .-> DNotify
    DLoan -. traces .-> Zipkin
    DWorkflow -. traces .-> Zipkin
    TAPI --> TServer
    TServer --> TWorker
    TServer --> THistory
```

## Dapr container architecture

```mermaid
flowchart TB
    subgraph PodA["Pod-like network namespace"]
        LA["Loan Spring App<br/>port 8081"]
        LD["loan-service daprd"]
        LA <-->|"HTTP 8081"| LD
    end

    subgraph PodB["Pod-like network namespace"]
        CA["Credit Spring App<br/>port 8082"]
        CD["credit-service daprd"]
        CA <-->|"HTTP 8082"| CD
    end

    subgraph PodC["Pod-like network namespace"]
        NA["Notification Spring App<br/>port 8083"]
        ND["notification-service daprd"]
        NA <-->|"HTTP 8083"| ND
    end

    subgraph PodD["Pod-like network namespace"]
        WA["Workflow Spring App<br/>port 8084"]
        WD["workflow-service daprd"]
        WA <-->|"HTTP 8084"| WD
    end

    LD <-->|"service invocation"| CD
    LD -->|"state API"| Redis[("Redis")]
    LD -->|"pub/sub"| ND
    LD -->|"secret API"| Secret[("File Secret Store")]
    ND -. "cron binding" .-> Cron["reminder-cron"]
    WD --> Placement["Dapr Placement"]
    WD --> Scheduler["Dapr Scheduler"]
    LD -. traces .-> Zipkin["Zipkin"]
    CD -. traces .-> Zipkin
    ND -. traces .-> Zipkin
    WD -. traces .-> Zipkin
```

Each application and its Dapr sidecar share a network namespace in the Podman Compose deployment, mirroring Kubernetes pod-sidecar behavior.

## Dapr synchronous loan flow

```mermaid
sequenceDiagram
    actor User
    participant Loan as Loan API
    participant LSidecar as loan daprd
    participant CSidecar as credit daprd
    participant Credit as Credit API
    participant State as Redis
    participant Bus as Pub/Sub
    participant Notify as Notification Service

    User->>Loan: POST /loans
    Loan->>LSidecar: GET /score/{applicant}
    LSidecar->>CSidecar: resolve credit-service + invoke
    CSidecar->>Credit: GET /score/{applicant}
    Credit-->>CSidecar: score or 503
    CSidecar-->>LSidecar: score
    LSidecar-->>Loan: CreditScore
    Loan->>Loan: APPROVED >= 650; otherwise REJECTED
    Loan->>State: save loan with ETag
    Loan->>Bus: publish LoanDecisionEvent
    Bus-->>Notify: CloudEvent
    Notify-->>Notify: log decision notification
    Loan-->>User: LoanApplication
```

## Dapr workflow model

```mermaid
stateDiagram-v2
    [*] --> CreditCheck
    CreditCheck --> RejectedLowScore: score < 650
    CreditCheck --> UnderwriterReview: score >= 650 and amount > 500,000
    CreditCheck --> Disbursement: score >= 650 and amount <= 500,000
    UnderwriterReview --> RejectedUnderwriter: declined
    UnderwriterReview --> RejectedTimeout: no decision in 2 minutes
    UnderwriterReview --> Disbursement: approved
    Disbursement --> Approved: payment reference created
    RejectedLowScore --> [*]
    RejectedUnderwriter --> [*]
    RejectedTimeout --> [*]
    Approved --> [*]
```

The workflow uses a durable external event named `underwriter-decision`. Credit checking is retried up to five workflow activity attempts with exponential backoff. Workflow completion output and custom status are exposed by the REST status endpoint.

## Temporal architecture

```mermaid
flowchart LR
    Client["REST Client"]
    API["LoanController<br/>Spring REST :8088"]
    Client -->|"start / signal / query"| API

    API -->|"workflow / signal APIs"| Temporal["Temporal Frontend"]
    Temporal --> History[("Workflow History")]
    Temporal --> Queue["Task Queue<br/>LOAN_APPROVAL_TQ"]

    subgraph Worker["Spring Worker"]
        Engine["Workflow implementation"]
        Activities["Activity implementation"]
    end

    Queue --> Engine
    Engine -->|"schedule activity"| Queue
    Queue --> Activities
    Activities -->|"credit, funds, notification"| Engine
```

Temporal is the source of orchestration truth. The REST controller starts workflows and sends signals; it does not execute business workflow logic.

## Temporal workflow execution

```mermaid
sequenceDiagram
    actor User
    participant API as REST API
    participant Server as Temporal Server
    participant Worker as Loan Worker
    participant Acts as Loan Activities

    User->>API: POST /loans
    API->>Server: start workflow
    Server-->>API: workflowId, runId
    Server->>Worker: workflow task
    Worker->>Acts: checkCredit
    Acts-->>Worker: score

    alt score < 650
        Worker->>Acts: notify rejected
    else score >= 650 and amount > 500,000
        Worker->>Server: durable await / timer
        User->>API: POST .../decision
        API->>Server: underwriter signal
        Server->>Worker: signal
        alt approved
            Worker->>Acts: reserve and disburse
        else declined or timeout
            Worker->>Acts: notify rejected
        end
    else standard loan
        Worker->>Acts: reserve and disburse
    end
```

## Temporal state machine and compensation

```mermaid
stateDiagram-v2
    [*] --> RECEIVED
    RECEIVED --> CREDIT_CHECK
    CREDIT_CHECK --> REJECTED: score < 650
    CREDIT_CHECK --> REJECTED: fraud or credit failure
    CREDIT_CHECK --> WAITING_FOR_UNDERWRITER: amount > 500,000
    CREDIT_CHECK --> RESERVING_FUNDS: standard loan
    WAITING_FOR_UNDERWRITER --> REJECTED: declined or timeout
    WAITING_FOR_UNDERWRITER --> RESERVING_FUNDS: approved
    RESERVING_FUNDS --> DISBURSING
    DISBURSING --> APPROVED
    DISBURSING --> COMPENSATED: disbursement failure
    COMPENSATED --> [*]
    REJECTED --> [*]
    APPROVED --> [*]
```

The Temporal Saga records `releaseFunds` as compensation after `reserveFunds` succeeds. If disbursement fails, compensation runs in reverse order. Notifications are also an activity, allowing retries and durable replay.

## Component and responsibility boundaries

| Area | Dapr implementation | Temporal implementation |
|---|---|---|
| REST entry point | Spring profiles: loan, credit, notification, workflow | `LoanController` on port 8088 |
| Credit policy | 550 + applicant hash modulo 300, demo-specific score | Same demo formula |
| Standard approval threshold | 650 | 650 |
| High-value threshold | More than 500,000 | More than 500,000 |
| Underwriter wait | Dapr external event, 2-minute timeout | Signal plus configurable durable timer |
| Retry behavior | Sidecar resiliency for service calls; workflow activity retry policy | Activity retry policy, up to five attempts |
| Non-retryable errors | Not implemented explicitly in the workflow demo | Fraud and account-closed failures |
| State | Redis through Dapr State API | Workflow event history in Temporal |
| Messaging | Dapr pub/sub + CloudEvents | Not used |
| Compensation | Not implemented | Temporal Saga |

## Infrastructure and deployment

### Dapr

- One JAR is started four times with Spring profiles.
- Each Spring app shares a namespace with a `daprd` sidecar.
- Redis provides state.
- Placement and Scheduler support workflow actors and durable timers.
- Zipkin collects distributed traces.
- Components are supplied from `dapr-demo/components/` or `dapr-demo/podman/components/`.

### Temporal

- Spring Boot API and worker run on port 8088.
- Temporal Server runs on port 7233.
- The worker uses task queue `LOAN_APPROVAL_TQ`.
- Temporal Web UI is available on port 8233 in local development mode.

## API surface

| Method | Path | Module | Purpose |
|---|---|---|---|
| `POST` | `/loans` | Dapr loan | Credit check, state persistence, decision publication |
| `GET` | `/loans/{id}` | Dapr loan | Read loan and ETag |
| `PUT` | `/loans/{id}/cancel` | Dapr loan | Cancel with an optimistic-concurrency ETag |
| `GET` | `/loans/bureau-key` | Dapr loan | Demonstrate secret retrieval safely |
| `POST` | `/wf/loans` | Dapr workflow | Start a durable workflow |
| `POST` | `/wf/loans/{id}/decision` | Dapr workflow | Raise underwriter event |
| `GET` | `/wf/loans/{id}` | Dapr workflow | Read workflow status/output |
| `POST` | `/loans` | Temporal | Start a loan workflow |
| `POST` | `/loans/{id}/decision` | Temporal | Signal underwriter decision |
| `GET` | `/loans/{id}/status` | Temporal | Query workflow status |
| `GET` | `/loans/{id}/result` | Temporal | Wait for workflow result |

## Reliability and operational characteristics

- **Dapr retries:** 3 retries with exponential backoff and circuit-breaker policy for `credit-service` calls.
- **Dapr workflow:** credit activity can be attempted five times.
- **Temporal retries:** activity start-to-close timeout is 10 seconds; retry backoff is exponential with a maximum of five attempts.
- **Temporal fraud handling:** fraud applicants produce a non-retryable application failure.
- **Temporal disbursement handling:** `nobank-*` applicants trigger an account-closed failure and Saga compensation.
- **State consistency:** Dapr loan cancellation uses first-write concurrency with a required ETag.
- **Restart durability:** Temporal workflows resume from event history; the Dapr workflow runtime also persists workflow history and timers through its sidecar infrastructure.
- **Tracing:** Dapr components export tracing to Zipkin.

## Architectural decisions

1. **Sidecar abstraction:** Dapr application code calls standardized APIs rather than Redis, pub/sub, or secret SDKs directly.
2. **Deterministic workflows:** Workflow bodies contain no direct I/O, random values, or wall-clock calls.
3. **Activities for side effects:** Credit checks, disbursement, notifications, and compensation belong in activity implementations.
4. **History as operational evidence:** Temporal status and results are derived from durable workflow state rather than mutable application state.
5. **Demo fault injection:** Applicant-name prefixes create repeatable success, retry, fraud, timeout, and compensation scenarios.

