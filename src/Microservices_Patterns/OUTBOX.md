## The problem: saving and publishing aren't atomic

A service often needs to do two things:
1. **Save** data to its database, for example create an order.
2. **Publish** an event to Kafka, for example `OrderCreated`, so other services can react.

```java
@Transactional
public void placeOrder(Order order) {
    orderRepo.save(order);                              // 1. DB
    kafka.send("order-created", new OrderCreated(order)); // 2. Kafka
}
```

These are **two different systems**, so one transaction can't cover both. Things go wrong in two ways:

| What happens | Result |
|---|---|
| The DB saves, then the app crashes before the Kafka send | Order exists, but **no event** is sent. Payment never charges and the order is stuck. |
| The Kafka send succeeds, then the DB commit fails | An event for an order that **doesn't exist**. Payment charges for nothing. |

This is called the **dual-write problem**.

---

## The fix: write the event to the database too

Instead of sending to Kafka directly, write the event into an **`outbox` table in the same database, in the same transaction** as the order. A separate process later reads the outbox table and publishes to Kafka.

```
┌──────────── one DB transaction ────────────┐
│  INSERT INTO orders  (...)                 │
│  INSERT INTO outbox  (event OrderCreated)  │
└────────────────────────────────────────────┘
                 │  (later, separately)
                 ▼
       Relay reads outbox ──▶ Kafka "order-created" ──▶ Payment, Email, ...
```

Now the order and its event **commit together or not at all**. If the app crashes, the event is still sitting safely in the table and gets published later.

---

## Simple example (Spring Boot + Kafka)

**1. The outbox table**
```sql
CREATE TABLE outbox (
  id           UUID PRIMARY KEY,
  aggregate_id VARCHAR(50),     -- e.g. order id
  event_type   VARCHAR(100),    -- e.g. OrderCreated
  payload      TEXT,            -- JSON
  created_at   TIMESTAMP,
  published    BOOLEAN DEFAULT FALSE
);
```

**2. Save the order and the event in one transaction**
```java
@Service
public class OrderService {

    @Transactional   // both inserts commit together
    public void placeOrder(Order order) {
        orderRepo.save(order);

        outboxRepo.save(new OutboxEvent(
            UUID.randomUUID(),
            order.getId(),
            "OrderCreated",
            toJson(order)));
        // no Kafka call here
    }
}
```

**3. The relay: publish unsent events (simple polling version)**
```java
@Component
public class OutboxRelay {

    @Scheduled(fixedDelay = 1000)   // every second
    @Transactional
    public void publish() {
        for (OutboxEvent e : outboxRepo.findTop100ByPublishedFalseOrderByCreatedAt()) {
            kafka.send("order-created", e.getAggregateId(), e.getPayload()).join(); // wait for ack
            e.setPublished(true);
        }
    }
}
```

**4. The consumer, for example in the payment service**
```java
@KafkaListener(topics = "order-created")
public void onOrderCreated(String orderJson) {
    // charge the customer...
}
```

---

## Walk through a crash

1. A customer places order #42. The `orders` row and the `outbox` row (`published = false`) commit together.
2. **The app crashes.**
3. The app restarts. The relay finds the outbox row still marked `published = false`, sends it to Kafka, and marks it published.
4. The payment service gets `OrderCreated #42`. ✅ Nothing is lost.

---

## Two things to know

**1. Events can be sent more than once.** The relay might publish to Kafka and then crash before setting `published = true`. On restart it sends the event **again**. That's *at-least-once delivery*, so consumers must be **idempotent**:
```java
if (processedRepo.existsById(eventId)) return;   // already handled, skip
chargeCustomer(...);
processedRepo.save(new Processed(eventId));
```

**2. There are two ways to run the relay:**

| Approach | How | When to use |
|---|---|---|
| **Polling** (shown above) | A scheduled job queries `published = false` | Simple, fine for moderate volume |
| **Change Data Capture (CDC)** | **Debezium** reads the database's transaction log and streams new outbox rows to Kafka | High volume, low latency, no polling load on the DB |

Also clean up old published rows, for example delete those older than 7 days, so the table doesn't grow forever.

---

## How it fits with Saga

In a **Saga**, every step is "update my DB, then publish an event so the next step runs". The outbox pattern makes each of those steps reliable. Without it, one lost event could leave a saga stuck halfway, for example payment charged but stock never reserved.

**In one line:** the outbox pattern saves the event in the same database transaction as the business data, then a separate relay publishes it, so you never get data without an event or an event without data.