# Business Concept and Loan Processing Guide

## Executive summary

The demo represents a small digital lending process that receives a loan request, obtains a credit score, applies an approval threshold, obtains additional review for high-value loans, disburses approved amounts, and notifies the applicant. It is designed to demonstrate workflow and integration patterns, not to model a production lending policy or make real credit decisions.

## Business goals

- Provide a fast, consistent initial decision.
- Preserve each loan's processing state and outcome.
- Route high-value requests to human underwriter review.
- Avoid losing progress when applications, workers, or services restart.
- Demonstrate retry, timeout, rejection, and compensation behavior.
- Show how business events can be published to downstream consumers.

## Participants

```mermaid
flowchart LR
    Applicant["Applicant"]
    API["Loan Application API"]
    Credit["Credit Bureau Adapter"]
    Underwriter["Underwriter"]
    Operations["Operations / Support"]
    Payment["Payment or Funding System"]
    Notify["Notification Channel"]

    Applicant -->|"loan request"| API
    API -->|"credit inquiry"| Credit
    Credit -->|"credit score"| API
    API -->|"high-value review"| Underwriter
    Underwriter -->|"approve / decline"| API
    API -->|"reserve and pay"| Payment
    API -->|"decision notification"| Notify
    Operations -->|"status / troubleshooting"| API
```

## Loan lifecycle

```mermaid
stateDiagram-v2
    [*] --> RECEIVED
    RECEIVED --> CREDIT_CHECK
    CREDIT_CHECK --> REJECTED: score below 650
    CREDIT_CHECK --> UNDERWRITER_REVIEW: amount above 500,000
    CREDIT_CHECK --> APPROVED: score at least 650
    UNDERWRITER_REVIEW --> APPROVED: underwriter approves
    UNDERWRITER_REVIEW --> REJECTED: underwriter declines
    UNDERWRITER_REVIEW --> REJECTED: review times out
    APPROVED --> CANCELLED: active loan is cancelled
    APPROVED --> FUNDS_DISBURSED
    FUNDS_DISBURSED --> [*]
    REJECTED --> [*]
    CANCELLED --> [*]
```

## Core decision rules

| Rule | Business behavior | Demo implementation |
|---|---|---|
| Credit threshold | A score of at least 650 is eligible for approval. | Rejection below 650 |
| High-value review | Amounts above 500,000 require underwriter review. | External event or Temporal signal |
| Underwriter approval | Approval allows disbursement. | Explicit approved decision |
| Underwriter decline | Loan is rejected. | Explicit declined decision |
| Underwriter timeout | No timely decision means rejection. | Dapr: 2 minutes; Temporal: configurable timeout |
| Disbursement | Approved loans receive a payment reference. | `PAY-*` demo reference |
| Cancellation | An existing loan can be cancelled by a caller holding the current ETag. | Dapr optimistic-concurrency state update |

## Standard processing journey

```mermaid
journey
    title Applicant loan journey
    section Request
      Submit applicant and amount: 5: Applicant
      Receive loan identifier: 4: Applicant, API
    section Assessment
      Check credit score: 3: Credit
      Apply policy threshold: 5: API
    section Additional Review
      Wait for underwriter: 2: Applicant, Underwriter
      Approve or decline: 4: Underwriter
    section Fulfilment
      Reserve and disburse funds: 4: Payment
      Return payment reference: 5: Applicant
    section Confirmation
      Publish or notify decision: 4: Applicant, Operations
```

## High-value approval journey

```mermaid
sequenceDiagram
    actor Applicant
    actor Underwriter
    participant API as Loan Workflow
    participant Credit as Credit Adapter
    participant Payment as Disbursement

    Applicant->>API: submit loan above 500,000
    API->>Credit: score applicant
    Credit-->>API: score
    alt score below 650
        API-->>Applicant: rejected
    else score eligible
        API-->>Applicant: waiting for underwriter
        Underwriter->>API: approve or decline
        alt approved
            API->>Payment: reserve and disburse
            Payment-->>API: payment reference
            API-->>Applicant: approved
        else declined
            API-->>Applicant: rejected
        else timeout
            API-->>Applicant: rejected
        end
    end
```

## Demo business scenarios

Applicant prefixes intentionally alter behavior for repeatable demonstrations.

| Scenario | Applicant prefix / condition | Outcome |
|---|---|---|
| Transient credit failure | `flaky-*` | First two credit attempts fail; later attempts succeed |
| Fraud detection | `fraud-*` | Temporal marks the credit failure non-retryable |
| Account failure | `nobank-*` | Temporal disbursement fails; fund reservation is compensated |
| Low credit score | Generated score below 650 | Rejected |
| High-value loan | Amount greater than 500,000 | Wait for underwriter |
| Standard loan | Amount at or below 500,000 and eligible score | Approved and disbursed |

## Risk and control matrix

| Risk | Control | Demo behavior |
|---|---|---|
| Credit provider unavailable | Retry with backoff and circuit breaker | Dapr resiliency policy |
| Worker or application restart | Durable workflow history and timers | Temporal event history; Dapr workflow runtime |
| Duplicate high-value decision | Workflow or workflow ID deduplicates execution | Temporal unique workflow ID; Dapr instance ID |
| Stale loan cancellation | Optimistic concurrency and ETag | HTTP 409 for stale ETag |
| Disbursement failure after reservation | Saga compensation | Temporal releases reserved funds |
| Excessive underwriter delay | Deadline / timeout | Dapr 2-minute event timeout; Temporal configurable timer |
| Inconsistent score formula | Centralized demo policy in the score implementation | Deterministic hash-based score |
| Fraudulent applicant | Non-retryable business failure | Temporal `FraudDetected` application failure |

## Outcomes

```mermaid
flowchart TD
    Start["Loan Request"]
    Start --> Score{"Score >= 650?"}
    Score -->|No| Low["REJECTED<br/>score below 650"]
    Score -->|Yes| High{"Amount > 500,000?"}
    High -->|No| Disburse["Approve and disburse"]
    High -->|Yes| Review{"Underwriter decision?"}
    Review -->|Approve| Disburse
    Review -->|Decline| Declined["REJECTED<br/>declined by underwriter"]
    Review -->|Timeout| Timeout["REJECTED<br/>no timely decision"]
    Disburse --> Result{"Disbursement succeeds?"}
    Result -->|Yes| Approved["APPROVED"]
    Result -->|No| Compensated["COMPENSATED<br/>reservation released"]
```

## Business events

The Dapr synchronous loan path publishes a `LoanDecisionEvent` after persisting the loan.

| Field | Meaning |
|---|---|
| `loanId` | Short identifier for the loan |
| `applicant` | Applicant identifier |
| `amount` | Requested amount |
| `decision` | `APPROVED` or `REJECTED` |

Potential consumers include notification, customer communications, audit, reporting, and operations systems. The notification service subscribes to `loan-decisions` and receives a CloudEvent.

## Suggested success measures

| Measure | Why it matters |
|---|---|
| Median time to initial decision | Measures policy and credit-provider responsiveness |
| High-value underwriter cycle time | Measures review speed and timeout risk |
| Workflow restart recovery rate | Measures durable execution reliability |
| Retry success rate | Measures recovery from transient credit failures |
| Disbursement success rate | Measures fulfillment reliability |
| Compensation success rate | Measures whether reservations are rolled back correctly |
| Cancellation conflict rate | Measures stale or concurrent update activity |
| Duplicate or orphaned workflow count | Measures idempotency and lifecycle integrity |

## Demo limitations

- Scores are deterministic hashes, not real bureau results.
- There is no KYC, AML, affordability, or credit agreement process.
- The payment system is simulated and creates text references.
- Applicant and underwriter data are identifiers, not customer records.
- Notifications only write to application logs.
- The Dapr demo does not perform a Dapr Saga for disbursement failure.
- The code is intended for local demonstration and architectural learning, not regulated financial production use.

