# 4. Saga Pattern

> **One line:** Run a business transaction that spans several services as a **sequence of local transactions**. If a step fails, run **compensating actions** to undo the earlier steps.

---

## The problem: no distributed transaction

In a monolith, placing an order is one database transaction:

```sql
BEGIN;
  INSERT INTO orders ...;
  UPDATE inventory SET qty = qty - 1 ...;
  INSERT INTO payments ...;
COMMIT;   -- all or nothing
```

In microservices, each service owns its **own database**:

```
order-service  → orders DB
inventory-svc  → inventory DB
payment-svc    → payments DB
```

There's no single `BEGIN ... COMMIT` across three databases. Two-phase commit (2PC) exists but is slow, blocks resources, needs every participant to support it, and doesn't work with most message brokers and NoSQL stores. So we need another way to keep data consistent.

---

## The solution: a chain of local transactions + compensations

```mermaid
flowchart LR
    T1[T1: Create order<br/>PENDING] --> T2[T2: Reserve stock] --> T3[T3: Charge payment] --> T4[T4: Approve order]
    T3 -. fails .-> C2[C2: Release stock] -.-> C1[C1: Cancel order]
```

- Each step **T** commits in its own service's DB and then triggers the next step.
- Each step has a **compensating transaction C** that semantically undoes it.
- If step 3 fails, run C2 then C1 (reverse order).

| Step | Action | Compensation |
|---|---|---|
| T1 | Create order (PENDING) | C1: Mark order CANCELLED |
| T2 | Reserve 1 item | C2: Release the item |
| T3 | Charge ₹500 | C3: Refund ₹500 |
| T4 | Mark order APPROVED | (last step, nothing after it can fail) |

> Compensation is **not a rollback**. The charge really happened; we issue a refund. Others may have seen the intermediate state.

---

## Two ways to coordinate

### A. Choreography: services react to events (no boss)

```mermaid
sequenceDiagram
    participant O as Order Service
    participant MQ as Message Broker
    participant I as Inventory Service
    participant P as Payment Service

    O->>O: create order (PENDING)
    O->>MQ: OrderCreated
    MQ->>I: OrderCreated
    I->>I: reserve stock
    I->>MQ: StockReserved
    MQ->>P: StockReserved
    P->>P: charge card
    alt payment ok
        P->>MQ: PaymentCompleted
        MQ->>O: PaymentCompleted
        O->>O: order APPROVED ✅
    else payment failed
        P->>MQ: PaymentFailed
        MQ->>I: PaymentFailed
        I->>I: release stock (compensate)
        I->>MQ: StockReleased
        MQ->>O: StockReleased
        O->>O: order CANCELLED ❌
    end
```

- ✅ Simple for 2–4 steps, loose coupling, no central component.
- ❌ Hard to see the whole flow ("who listens to what?"), risk of cyclic dependencies, harder to debug as it grows.

### B. Orchestration: a central coordinator tells each service what to do

```mermaid
sequenceDiagram
    participant OR as Order Saga Orchestrator
    participant I as Inventory Service
    participant P as Payment Service
    participant O as Order Service

    OR->>O: CreateOrder (PENDING)
    O-->>OR: OrderCreated
    OR->>I: ReserveStock
    I-->>OR: StockReserved
    OR->>P: ChargePayment
    alt success
        P-->>OR: PaymentCompleted
        OR->>O: ApproveOrder ✅
    else failure
        P-->>OR: PaymentFailed
        OR->>I: ReleaseStock (compensate)
        OR->>O: CancelOrder ❌
    end
```

The orchestrator is a **state machine**:

```mermaid
stateDiagram-v2
    [*] --> ORDER_CREATED
    ORDER_CREATED --> STOCK_RESERVED : StockReserved
    ORDER_CREATED --> CANCELLED : StockUnavailable
    STOCK_RESERVED --> PAID : PaymentCompleted
    STOCK_RESERVED --> COMPENSATING : PaymentFailed
    COMPENSATING --> CANCELLED : StockReleased
    PAID --> APPROVED
    APPROVED --> [*]
    CANCELLED --> [*]
```

- ✅ The whole flow is in one place, easy to understand, test and monitor; easy to add steps.
- ❌ The orchestrator is extra infrastructure and can become too "smart" (business logic should stay in services).

### Which to choose?

| | Choreography | Orchestration |
|---|---|---|
| Steps | Few (2–4) | Many / complex branching |
| Coupling | Very loose | Services depend on orchestrator's commands |
| Visibility | Spread across services | One place |
| Tools | Kafka / RabbitMQ events | Temporal, Camunda, Netflix Conductor, AWS Step Functions, Axon, custom state machine |

---

## Things you must get right

1. **Idempotency**: messages can arrive twice. "Reserve stock for order 42" must not reserve twice. Store processed message IDs.
2. **Reliable publishing**: saving to the DB and publishing the event must not get out of sync → use the **Outbox pattern** (see [../../Microservices_Patterns/OUTBOX.md](../../Microservices_Patterns/OUTBOX.md)).
3. **Compensations can fail too**: retry them until they succeed; they must be idempotent.
4. **Isolation is weak (no "I" in ACID)**: others may see intermediate states. Countermeasures:
   - **Semantic lock**: status `PENDING` so other operations know it's in progress.
   - **Commutative updates**: designs where order of operations doesn't matter.
   - **Re-read value** before committing a step.
5. **Pivot transaction**: order steps so that the risky, non-compensatable step (e.g. shipping) is last.
6. **Timeouts**: if no reply arrives, the orchestrator decides (retry or compensate).

```
Steps before pivot: compensatable    Pivot: point of no return     After pivot: retriable (must succeed)
 create order, reserve stock    →     charge payment          →     approve order, send email
```

---

## Small orchestrator sketch (Java)

```java
@Service
@RequiredArgsConstructor
public class OrderSaga {
    private final SagaRepository repo;
    private final CommandPublisher commands;

    public void start(Order order) {
        repo.save(new SagaState(order.id(), Step.RESERVE_STOCK));
        commands.send("inventory-commands", new ReserveStock(order.id(), order.items()));
    }

    @KafkaListener(topics = "saga-replies")
    public void onReply(SagaReply reply) {
        SagaState s = repo.findById(reply.orderId()).orElseThrow();
        if (s.alreadyHandled(reply.messageId())) return;           // idempotency

        switch (reply) {
            case StockReserved r    -> next(s, Step.CHARGE, new ChargePayment(r.orderId()));
            case PaymentCompleted r -> next(s, Step.APPROVE, new ApproveOrder(r.orderId()));
            case PaymentFailed r    -> next(s, Step.COMPENSATE, new ReleaseStock(r.orderId()));
            case StockReleased r    -> next(s, Step.CANCELLED, new CancelOrder(r.orderId()));
            default -> throw new IllegalStateException();
        }
    }
}
```

More: [../../Microservices_Patterns/SAGA.md](../../Microservices_Patterns/SAGA.md)

---

## Pros and cons

| ✅ Pros | ❌ Cons |
|---|---|
| Data consistency across services without 2PC | **Eventual** consistency, not immediate |
| Each service keeps its own DB | Compensation logic must be designed for every step |
| Scales and tolerates partial failures | Harder to debug and test |
| Works with messaging | Weak isolation (dirty reads of in-progress state) |

## Interview quick answers
- **What is a saga?** A sequence of local transactions with compensating transactions for failures.
- **Choreography vs orchestration?** Events with no coordinator vs a central coordinator sending commands.
- **Why not 2PC?** Blocking, slow, tight coupling, poor support in brokers/NoSQL, coordinator is a single point of failure.
- **How to make it reliable?** Outbox pattern + idempotent consumers + retries.
