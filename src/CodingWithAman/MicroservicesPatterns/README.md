# Microservices Patterns

Pattern-level notes with diagrams (Mermaid + ASCII). For Spring-specific implementation details, see [../SpringConcepts](../SpringConcepts/README.md).

| # | Pattern | Problem it solves |
|---|---|---|
| 1 | [API Gateway](01_API_Gateway_Pattern.md) | Clients shouldn't know about every service; cross-cutting concerns in one place |
| 2 | [Service Discovery](02_Service_Discovery_Pattern.md) | Instances and IPs change constantly; find services by name |
| 3 | [Circuit Breaker](03_Circuit_Breaker_Pattern.md) | A failing dependency causes cascading failures |
| 4 | [Saga](04_Saga_Pattern.md) | Transactions that span several services' databases |
| 5 | [Event-Driven Architecture](05_Event_Driven_Architecture.md) | Tight coupling of synchronous calls; reacting to changes |
| 6 | [CQRS](06_CQRS_Pattern.md) | One model can't serve both complex writes and fast, cross-service reads |
| 7 | [Sidecar](07_Sidecar_Pattern.md) | Repeating plumbing (mTLS, logs, metrics) in every service and language |
| 8 | [Bulkhead](08_Bulkhead_Pattern.md) | One overloaded dependency uses up all threads/connections |
| 9 | [Distributed Tracing](09_Distributed_Tracing.md) | Can't see where a request was slow or failed across services |

## How they work together

```mermaid
flowchart TB
    C[Clients] --> GW[1 · API Gateway]
    GW -->|2 · discover by name| O[order-service]
    O -->|3 · circuit breaker<br/>8 · bulkhead| P[payment-service]
    O -->|5 · publish events| K[(Kafka)]
    K --> I[inventory-service]
    K --> Q[6 · CQRS read model<br/>order-history view]
    O -. 4 · saga coordinates<br/>order → stock → payment .- I
    subgraph Pod
        O
        SC[7 · sidecar proxy]
    end
    GW & O & P & I -. 9 · spans with traceId .-> T[Tracing backend]
```

Older notes in the repo: [Saga](../../Microservices_Patterns/SAGA.md), [Outbox](../../Microservices_Patterns/OUTBOX.md).
