# 5. Event-Driven Architecture (EDA)

> **One line:** Services communicate by **publishing events** ("something happened") to a broker; other services **subscribe** and react, without the publisher knowing who they are.

---

## Request-driven vs Event-driven

### Request-driven (synchronous)

```mermaid
sequenceDiagram
    participant O as Order Service
    participant P as Payment
    participant I as Inventory
    participant E as Email
    participant A as Analytics
    O->>P: charge()  (wait)
    O->>I: reserve() (wait)
    O->>E: sendEmail() (wait)
    O->>A: track()   (wait)
    Note over O: Order service knows about 4 services.<br/>If Email is down, ordering fails.<br/>Adding a new consumer = change Order code.
```

### Event-driven (asynchronous)

```mermaid
flowchart LR
    O[Order Service] -->|publish OrderPlaced| B[(Event Broker<br/>Kafka / RabbitMQ)]
    B --> P[Payment]
    B --> I[Inventory]
    B --> E[Email]
    B --> A[Analytics]
    B -.-> N[New: Loyalty Points<br/>just subscribes, no change in Order]
```

The order service just says **"OrderPlaced"** and moves on. It doesn't know or care who listens.

| | Request-driven | Event-driven |
|---|---|---|
| Coupling | Caller knows every callee | Publisher knows only the broker |
| Timing | Caller waits | Fire and forget, react later |
| Failure | Callee down → caller fails | Consumer down → events wait in the broker |
| Adding consumers | Change caller code | Just subscribe |
| Consistency | Immediate | **Eventual** |
| Debugging | Easy call stack | Harder; needs tracing |

---

## Core concepts

| Term | Meaning |
|---|---|
| **Event** | An immutable fact in the past tense: `OrderPlaced`, `PaymentFailed` |
| **Producer / Publisher** | Emits events |
| **Consumer / Subscriber** | Reacts to events |
| **Broker / Event bus** | Stores and delivers events (Kafka, RabbitMQ, AWS SNS/SQS, EventBridge, Pulsar) |
| **Topic / Channel** | Named stream of related events |
| **Consumer group** | Instances that share the work of one subscriber |

### Event vs Command vs Query

| Type | Meaning | Example | Receivers |
|---|---|---|---|
| **Event** | Something happened (fact) | `OrderPlaced` | 0..N, publisher doesn't care |
| **Command** | Please do this | `ChargePayment` | Exactly 1 handler, may be rejected |
| **Query** | Tell me something | `GetOrder` | 1, returns data |

---

## Messaging models

### Pub/Sub (topics): everyone gets a copy

```mermaid
flowchart LR
    P[Producer] --> T[(Topic: orders)]
    T --> C1[Email group]
    T --> C2[Analytics group]
    T --> C3[Inventory group]
```

### Point-to-point (queues): one consumer gets each message

```mermaid
flowchart LR
    P[Producer] --> Q[(Queue: jobs)]
    Q --> W1[Worker 1]
    Q --> W2[Worker 2]
    Q --> W3[Worker 3]
```

Kafka gives both: each **consumer group** gets every event (pub/sub), and instances within a group split the partitions (queue-like).

---

## Event styles: how much data goes in the event?

| Style | Payload | Pros | Cons |
|---|---|---|---|
| **Event notification** | `{ "orderId": 42 }` | Small, decoupled | Consumers must call back for details (extra load, coupling) |
| **Event-carried state transfer** | Full order: items, amount, customer | Consumers have all they need, can keep a local copy | Bigger events, schema evolution matters |
| **Event sourcing** | Events *are* the source of truth | Full history, replay, audit | Complex; needs snapshots and projections |

### Event sourcing in a picture

```
Instead of storing current state:   account 7 → balance = 70

Store every event:                   AccountOpened(7)
                                     MoneyDeposited(7, 100)
                                     MoneyWithdrawn(7, 50)
                                     MoneyDeposited(7, 20)
                                     ─────────────────────
                       replay  ──▶   balance = 70
```

Often combined with **CQRS** (see [06_CQRS_Pattern.md](06_CQRS_Pattern.md)).

---

## Example flow: e-commerce

```mermaid
sequenceDiagram
    participant U as User
    participant O as Order
    participant K as Kafka
    participant P as Payment
    participant I as Inventory
    participant N as Notification

    U->>O: POST /orders
    O->>O: save order (PENDING)
    O->>K: OrderPlaced
    O-->>U: 202 Accepted (order id)
    K->>P: OrderPlaced
    K->>I: OrderPlaced
    P->>K: PaymentCompleted
    I->>K: StockReserved
    K->>O: PaymentCompleted, StockReserved
    O->>O: order CONFIRMED
    O->>K: OrderConfirmed
    K->>N: OrderConfirmed → email / SMS
```

Note `202 Accepted`: the user gets a quick response; the rest happens asynchronously.

---

## Java example (Spring Boot + Kafka)

```java
// Producer
@Service
@RequiredArgsConstructor
public class OrderService {
    private final KafkaTemplate<String, OrderPlaced> kafka;

    public void place(Order o) {
        repo.save(o);
        kafka.send("orders", o.customerId(), new OrderPlaced(o.id(), o.items(), o.total()));
        // better: Outbox pattern, see below
    }
}

// Consumer
@Component
public class EmailListener {
    @KafkaListener(topics = "orders", groupId = "email-service")
    public void on(OrderPlaced e) {
        emailService.sendConfirmation(e.orderId());
    }
}
```

Broker-agnostic version with Spring Cloud Stream: [../SpringConcepts/06_Spring_Cloud_Stream.md](../SpringConcepts/06_Spring_Cloud_Stream.md)

---

## Hard parts and how to handle them

| Problem | Solution |
|---|---|
| DB saved but event not sent (or the opposite) | **Transactional Outbox** ([../../Microservices_Patterns/OUTBOX.md](../../Microservices_Patterns/OUTBOX.md)) or CDC (Debezium) |
| Same event delivered twice (at-least-once) | **Idempotent consumers**: store processed event IDs |
| Ordering | Use a **partition key** (e.g. orderId) so related events go to the same partition |
| Poison message keeps failing | Retries with backoff → **Dead Letter Queue** |
| Schema changes break consumers | Schema registry (Avro/Protobuf/JSON Schema), only backward-compatible changes |
| "Where did my order get stuck?" | **Distributed tracing** + correlation IDs ([09_Distributed_Tracing.md](09_Distributed_Tracing.md)) |
| Eventual consistency confuses users | Show status (`Processing…`), notify on completion |

### Idempotent consumer

```java
@KafkaListener(topics = "orders", groupId = "inventory")
@Transactional
public void on(OrderPlaced e) {
    if (processedRepo.existsById(e.eventId())) return;   // seen it already
    inventory.reserve(e.items());
    processedRepo.save(new ProcessedEvent(e.eventId()));
}
```

---

## Pros and cons

| ✅ Pros | ❌ Cons |
|---|---|
| Loose coupling; add consumers freely | Eventual consistency |
| Resilient: consumers can be down temporarily | Harder to debug and trace flows |
| Scales well; absorbs traffic spikes | Duplicate / out-of-order messages to handle |
| Natural audit log (with Kafka retention / event sourcing) | Broker is critical infrastructure |
| Real-time reactions | Schema management needed |

## When to use
- ✅ Many services must react to the same thing; spikes need buffering; audit/history needed.
- ❌ The user needs an immediate answer from the other service (e.g. "is this username free?"): use a synchronous call.

## Interview quick answers
- **Event vs message?** An event is a fact about the past; a message is the envelope; commands are messages too.
- **How to guarantee an event is published after a DB commit?** Transactional outbox or CDC.
- **Kafka vs RabbitMQ?** Kafka is a durable, replayable log (high throughput, ordering per partition). RabbitMQ is a flexible message router with queues (per-message acks, complex routing).
