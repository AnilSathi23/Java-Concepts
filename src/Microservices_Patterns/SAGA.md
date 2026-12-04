## What problem does Saga solve?

In a monolith, one database transaction can cover everything:

```
BEGIN
  create order
  charge payment
  reserve stock
COMMIT   -- all or nothing
```

With microservices, each service has **its own database**, so one ACID transaction across them isn't possible. Two-phase commit (2PC) exists, but it's slow, locks resources, and Kafka and most cloud databases don't support it well.

A **Saga** splits the work into a sequence of **local transactions**, one per service. Each step commits on its own. If a later step fails, the saga runs **compensating transactions** that undo the earlier steps.

> A Saga gives you **eventual consistency** instead of an all-or-nothing transaction: every step either completes, or is undone by its compensating action.

---

## Example: placing an order

| Step | Service | Action | Compensation (undo) |
|---|---|---|---|
| 1 | Order | Create order (status `PENDING`) | Mark order `CANCELLED` |
| 2 | Payment | Charge the customer $100 | Refund $100 |
| 3 | Inventory | Reserve 1 item | Release the item |
| 4 | Shipping | Schedule delivery | Cancel delivery |
| 5 | Order | Mark order `CONFIRMED` | n/a |

**Success path:** 1 → 2 → 3 → 4 → 5 ✅

**Failure path:** say step 3 fails because the item is out of stock.
```
1 Create order ✅ → 2 Charge $100 ✅ → 3 Reserve stock ❌
                    ↓ compensate in reverse
              Refund $100 → Cancel order
```
The customer gets their money back and the order shows as cancelled. Nothing is left half-done.

Compensation is **not a rollback**. The charge really happened; you issue a refund. That's why compensations are business actions, such as a refund, a release or a cancellation notice.

---

## Two ways to coordinate a Saga

### 1. Choreography (event-driven, no central controller)
Each service listens for events and publishes its own, for example on Kafka:

```
Order ──OrderCreated──▶ Payment ──PaymentCompleted──▶ Inventory ──StockReserved──▶ Shipping
                                                          │
                                                     StockFailed
                                                          ▼
                         Payment (refund) ◀───────────────┘
                              │ PaymentRefunded
                              ▼
                         Order (cancel)
```

```java
// Inventory service
@KafkaListener(topics = "payment-completed")
public void onPaymentCompleted(PaymentCompleted e) {
    if (inventory.reserve(e.orderId(), e.items())) {
        kafka.send("stock-reserved", new StockReserved(e.orderId()));
    } else {
        kafka.send("stock-failed", new StockFailed(e.orderId(), e.paymentId()));
    }
}

// Payment service: compensation
@KafkaListener(topics = "stock-failed")
public void onStockFailed(StockFailed e) {
    payments.refund(e.paymentId());
    kafka.send("payment-refunded", new PaymentRefunded(e.orderId()));
}
```
- **Pros:** simple, loosely coupled, no single point of failure.
- **Cons:** the flow is spread across services, so it's hard to see the whole picture or debug once there are more than 3–4 steps.

### 2. Orchestration (a central coordinator)
One **orchestrator** tells each service what to do and decides when to compensate:

```java
public class OrderSagaOrchestrator {
    public void run(Order order) {
        String paymentId = null;
        boolean reserved = false;
        try {
            paymentId = paymentClient.charge(order);      // step 2
            inventoryClient.reserve(order);               // step 3
            reserved = true;
            shippingClient.schedule(order);               // step 4
            orderRepo.markConfirmed(order.id());          // step 5
        } catch (Exception ex) {
            // compensate completed steps in reverse order
            if (reserved)          inventoryClient.release(order);
            if (paymentId != null) paymentClient.refund(paymentId);
            orderRepo.markCancelled(order.id(), ex.getMessage());
        }
    }
}
```
In production, the orchestrator **persists its state** after every step, so it can resume after a crash. It's usually a workflow engine such as **Camunda, Temporal, AWS Step Functions or IBM BAW**, rather than plain code like the sketch above.

- **Pros:** the whole flow is in one place, and it's easy to monitor, retry and change.
- **Cons:** you have an extra component to run, and the orchestrator can turn into a "god service".

**Rule of thumb:** use choreography for short, simple flows and orchestration for long or complex business processes.

---

## Things you must get right

1. **Idempotency.** Kafka delivers messages at least once, so "charge $100" may arrive twice. Store a processed-message ID or use an idempotency key, so a repeat doesn't charge twice.
2. **Compensations must not fail permanently.** Retry them until they succeed, and send them to a dead-letter queue plus an alert if they don't.
3. **The outbox pattern.** Saving to the database and publishing to Kafka are two separate operations. Write the event to an `outbox` table in the **same** local transaction, and let a relay (for example Debezium) publish it. Otherwise a crash between the two leaves the system inconsistent.
4. **Intermediate states are visible.** Between steps, other users can see an order that's `PENDING` or a payment that's charged but not yet confirmed. Design for that with clear status fields and UIs that show "processing".
5. **Timeouts.** If a service never answers, the saga needs a deadline that triggers compensation.

---

## A financial-services example (like dispute work)

A **chargeback saga**:
1. Dispute service: open the case.
2. Ledger: issue **provisional credit** to the customer. *Compensation: reverse the provisional credit.*
3. Network: file the chargeback with Visa/Mastercard. *Compensation: withdraw the filing.*
4. Merchant: wait for the response. If the merchant **wins representment**, compensate step 2 by reversing the credit and notifying the customer.
5. Otherwise, make the credit final and close the case.

This is a long-running saga lasting days or weeks with human steps, which is a classic fit for **orchestration with a workflow engine** like IBM BAW, plus Kafka events between the services.

**In one line:** a Saga is a series of local transactions, each with an undo, coordinated either by events (choreography) or by a central orchestrator, to keep data consistent across microservices without a distributed transaction.
