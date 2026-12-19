# 6. CQRS: Command Query Responsibility Segregation

> **One line:** Use **separate models** (and often separate databases) for **writing** data (commands) and **reading** data (queries), so each side can be designed and scaled for its own job.

---

## The problem

One model serving both reads and writes:

```mermaid
flowchart LR
    UI[UI] -->|create/update order| S[Order Service<br/>one model]
    UI -->|search orders, dashboards,<br/>order history with product names| S
    S --> DB[(Normalized SQL DB)]
```

Issues:
- **Writes** want a normalized model with strict rules and validation.
- **Reads** want denormalized, pre-joined, search-friendly data ("orders with customer name, product titles, total, status, filter by date").
- Reads usually outnumber writes **10:1 to 1000:1**, but you can't scale them separately.
- Complex read queries with many joins slow down the write database (locks).
- In microservices, a read screen may need data owned by **several services** (orders + customers + products) and you can't join across their databases.

---

## The solution

```mermaid
flowchart LR
    UI[Client]
    subgraph Command side
        CH[Command Handlers<br/>validation, business rules]
        WDB[(Write DB<br/>normalized, e.g. PostgreSQL)]
    end
    subgraph Query side
        QH[Query Handlers<br/>no business logic]
        RDB[(Read DB<br/>denormalized, e.g. Elasticsearch,<br/>MongoDB, Redis, read replica)]
    end
    UI -->|Commands: PlaceOrder, CancelOrder| CH
    CH --> WDB
    WDB -->|events / CDC| P[Projector<br/>updates read model]
    P --> RDB
    UI -->|Queries: GetOrderHistory, SearchOrders| QH
    QH --> RDB
```

| | Command side (write) | Query side (read) |
|---|---|---|
| Purpose | Change state | Return data |
| Returns | Nothing / just an id or ack | DTOs shaped for the screen |
| Model | Rich domain model, invariants | Flat, denormalized views |
| Storage | Normalized, transactional | Whatever fits the query: search index, document DB, cache |
| Scaling | Scale for consistency | Scale out with many replicas |

### Commands vs Queries (CQS principle)
- **Command**: `placeOrder(...)` changes state, returns nothing (or an id).
- **Query**: `getOrder(id)` returns data, **never changes state**.

---

## Levels of CQRS

CQRS doesn't always mean two databases.

```
Level 1: Same DB, separate code models
   Commands → OrderAggregate (JPA)   ┐
   Queries  → OrderView (SQL/DTO)    ┘──▶ same DB

Level 2: Write DB + read replica
   Commands → primary ──replication──▶ replica ◀── Queries

Level 3: Separate stores, synced by events
   Commands → PostgreSQL ──events──▶ projector ──▶ Elasticsearch ◀── Queries

Level 4: + Event Sourcing
   Commands → Event Store (append-only) ──▶ projections ──▶ read DBs ◀── Queries
```

Start at the lowest level that solves your problem.

---

## How the read model stays in sync

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant CMD as Command Handler
    participant W as Write DB
    participant K as Kafka
    participant PR as Projector
    participant R as Read DB (Elasticsearch)
    participant Q as Query Handler

    C->>CMD: PlaceOrder
    CMD->>CMD: validate rules
    CMD->>W: INSERT order (+ outbox event)
    CMD-->>C: 202 Accepted {orderId}
    W->>K: OrderPlaced (via outbox / CDC)
    K->>PR: OrderPlaced
    PR->>R: upsert order_view {id, customerName, items, total, status}
    Note over R: a few ms – seconds later
    C->>Q: GET /orders?customer=anil
    Q->>R: search
    R-->>C: fast, pre-joined result
```

### Building a view from several services

```mermaid
flowchart LR
    OS[order-service] -->|OrderPlaced| K[(Kafka)]
    CS[customer-service] -->|CustomerUpdated| K
    PS[product-service] -->|ProductRenamed| K
    K --> PR[Order-History Projector]
    PR --> V[(order_history_view<br/>orderId, customerName,<br/>productTitles, total, status)]
    UI[My Orders page] --> V
```

This solves "I can't join across microservice databases".

---

## Java sketch

```java
// ---------- COMMAND SIDE ----------
public record PlaceOrder(String customerId, List<Item> items) {}

@Service
@RequiredArgsConstructor
public class OrderCommandHandler {
    private final OrderRepository orders;          // JPA, write DB
    private final OutboxRepository outbox;

    @Transactional
    public UUID handle(PlaceOrder cmd) {
        Order order = Order.create(cmd.customerId(), cmd.items()); // business rules inside
        orders.save(order);
        outbox.save(OutboxEvent.of("OrderPlaced", order));
        return order.getId();
    }
}

// ---------- PROJECTOR ----------
@Component
@RequiredArgsConstructor
public class OrderViewProjector {
    private final OrderViewRepository views;        // Mongo / Elasticsearch

    @KafkaListener(topics = "orders", groupId = "order-view-projector")
    public void on(OrderPlaced e) {
        views.save(new OrderView(e.orderId(), e.customerName(), e.items(), e.total(), "PLACED"));
    }

    @KafkaListener(topics = "payments", groupId = "order-view-projector")
    public void on(PaymentCompleted e) {
        views.findById(e.orderId()).ifPresent(v -> views.save(v.withStatus("PAID")));
    }
}

// ---------- QUERY SIDE ----------
@RestController
@RequiredArgsConstructor
public class OrderQueryController {
    private final OrderViewRepository views;

    @GetMapping("/orders")
    public List<OrderView> byCustomer(@RequestParam String customerId) {
        return views.findByCustomerIdOrderByCreatedAtDesc(customerId);
    }
}
```

---

## Dealing with eventual consistency

The read model lags slightly behind. Common tricks:
- Return the **new id/state from the command** and let the UI show it right away (optimistic UI).
- **Read-your-own-writes**: for a few seconds after a write, read that user's data from the write side.
- Send a **version number** with the command result; the query waits/polls until the view reaches that version.
- Show "Processing…" status.

---

## CQRS + Event Sourcing

```mermaid
flowchart LR
    CMD[Command] --> AGG[Aggregate]
    AGG -->|append| ES[(Event Store<br/>OrderPlaced<br/>ItemAdded<br/>OrderPaid)]
    ES --> P1[Projection: order list] --> R1[(SQL view)]
    ES --> P2[Projection: search] --> R2[(Elasticsearch)]
    ES --> P3[Projection: analytics] --> R3[(Data warehouse)]
```

- Write side stores **events**, not current state.
- Read models are built (and can be **rebuilt any time**) by replaying events.
- Tools: Axon Framework, EventStoreDB, Kafka + custom code.

CQRS **does not require** event sourcing, but they fit together well.

---

## Pros and cons

| ✅ Pros | ❌ Cons |
|---|---|
| Reads and writes scale independently | More moving parts (two models, sync pipeline) |
| Read models optimized per screen; fast queries | **Eventual consistency** on reads |
| Simpler, focused write model | Duplicate data; projections to maintain |
| Solves cross-service queries | Overkill for simple CRUD |
| Can rebuild / add new views from events | Harder to debug when a view is out of date |

## When to use
- ✅ Read-heavy systems, complex search/reporting, dashboards combining data from many services, collaborative domains, event-sourced systems.
- ❌ Simple CRUD apps; small teams; when strong read-after-write consistency is required everywhere.

## Interview quick answers
- **What is CQRS?** Separate models for commands (writes) and queries (reads).
- **Is CQRS the same as event sourcing?** No. They're often combined, but either can be used without the other.
- **How do you sync read and write models?** Domain events via a broker (with outbox/CDC) consumed by projectors.
- **Biggest drawback?** Eventual consistency and added complexity.
