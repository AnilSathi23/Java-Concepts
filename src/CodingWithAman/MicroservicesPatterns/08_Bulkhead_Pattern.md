# 8. Bulkhead Pattern

> **One line:** Split resources (threads, connections, instances) into **isolated pools**, so a failure or overload in one part can't sink the whole system.

---

## The name

A ship's hull is divided into watertight compartments called **bulkheads**. If one compartment floods, the others stay dry and the ship keeps floating.

```
Without bulkheads                 With bulkheads
┌──────────────────────┐          ┌──────┬──────┬──────┬──────┐
│~~~~~~~~~~~~~~~~~~~~~~│          │~~~~~~│      │      │      │
│~~~~~ all flooded ~~~~│          │flood │ dry  │ dry  │ dry  │
└──────────────────────┘          └──────┴──────┴──────┴──────┘
      ship sinks 🚢💥                   ship still floats 🚢✅
```

---

## The problem: one slow dependency eats all resources

`order-service` has **one shared thread pool of 200 threads** and calls three services:

```mermaid
flowchart LR
    subgraph OS["order-service: shared pool (200 threads)"]
        T[🧵🧵🧵🧵🧵🧵🧵🧵🧵🧵<br/>all 200 stuck waiting on payment]
    end
    T -->|slow 30s 🐌| P[payment-service]
    T -.->|no threads left ✗| I[inventory-service]
    T -.->|no threads left ✗| U[user-service]
```

Payment becomes slow → every thread ends up waiting on payment → **requests that only need inventory or user also fail**. A problem in one dependency became a full outage.

---

## The solution: separate pools per dependency

```mermaid
flowchart LR
    subgraph OS["order-service"]
        BP["Payment pool<br/>max 20 🧵 (all busy)"]
        BI["Inventory pool<br/>max 30 🧵"]
        BU["User pool<br/>max 30 🧵"]
    end
    BP -->|slow 🐌| P[payment-service]
    BI -->|OK ✅| I[inventory-service]
    BU -->|OK ✅| U[user-service]
```

Payment can use **at most 20 threads**. When those are busy, extra payment calls are **rejected immediately** (fallback), while inventory and user calls keep working.

---

## Levels of bulkheads

Bulkheads can be applied at many levels:

| Level | Example |
|---|---|
| **Thread pools** | Separate executor per downstream service |
| **Semaphores** | Max N concurrent calls per dependency |
| **Connection pools** | Separate DB/HTTP connection pools for critical vs reporting queries |
| **Service instances** | Separate deployments for premium vs free customers, or for API vs batch jobs |
| **Queues / consumers** | Separate Kafka topics/consumer groups for high- and low-priority work |
| **Infrastructure** | Separate clusters, availability zones, cells (cell-based architecture) |
| **Kubernetes** | CPU/memory **limits**, ResourceQuotas per namespace |

### Instance-level bulkhead

```mermaid
flowchart LR
    GW[API Gateway] -->|premium customers| P1[order-service<br/>pool A: 6 pods]
    GW -->|free customers| P2[order-service<br/>pool B: 3 pods]
    GW -->|internal batch / reports| P3[order-service<br/>pool C: 2 pods]
```

A heavy report job can never slow down checkout for paying customers.

### Cell-based architecture (large scale)

```
            ┌──────── Router (by customerId) ────────┐
            ▼                  ▼                     ▼
       ┌─ Cell 1 ─┐       ┌─ Cell 2 ─┐          ┌─ Cell 3 ─┐
       │ all svcs │       │ all svcs │          │ all svcs │
       │ own DB   │       │ own DB   │          │ own DB   │
       └──────────┘       └──────────┘          └──────────┘
   Cell 2 fails → only customers in cell 2 are affected (blast radius ~33%)
```

---

## Two implementation types (Resilience4j)

| | **Semaphore bulkhead** | **Thread-pool bulkhead** |
|---|---|---|
| How | Limits concurrent calls on the caller's thread | Runs calls on a dedicated, bounded thread pool + queue |
| Overhead | Very low | Thread switching |
| Works with | Sync, reactive, **virtual threads** | `CompletableFuture` (async) |
| Isolation | Concurrency limit only | Full: caller thread never blocks |

```
Semaphore bulkhead (max 3):
  request 1 ──▶ ✅ permit
  request 2 ──▶ ✅ permit
  request 3 ──▶ ✅ permit
  request 4 ──▶ wait up to max-wait-duration ──▶ ❌ BulkheadFullException → fallback

Thread-pool bulkhead (core 5, max 10, queue 20):
  calls 1-10 run on pool threads, 11-30 queue, 31+ rejected
```

---

## Java example (Spring Boot + Resilience4j)

```java
@Service
public class PaymentClient {

    // Semaphore bulkhead (default type)
    @Bulkhead(name = "payment", fallbackMethod = "busy")
    @CircuitBreaker(name = "payment")
    public PaymentResult charge(Order o) {
        return rest.post().uri("http://payment-service/charge").body(o)
                   .retrieve().body(PaymentResult.class);
    }

    private PaymentResult busy(Order o, Throwable ex) {
        return PaymentResult.pending(o.id());   // queue for later
    }
}

@Service
public class ReportClient {
    // Thread-pool bulkhead → needs async return type
    @Bulkhead(name = "reports", type = Bulkhead.Type.THREADPOOL)
    public CompletableFuture<Report> generate(String id) {
        return CompletableFuture.completedFuture(slowReportCall(id));
    }
}
```

```yaml
resilience4j:
  bulkhead:
    instances:
      payment:
        max-concurrent-calls: 20
        max-wait-duration: 50ms
  thread-pool-bulkhead:
    instances:
      reports:
        core-thread-pool-size: 5
        max-thread-pool-size: 10
        queue-capacity: 20
```

### Without a library: separate executors

```java
@Configuration
public class Executors {
    @Bean ExecutorService paymentExecutor()   { return new ThreadPoolExecutor(10, 20, 60, SECONDS, new ArrayBlockingQueue<>(50), new ThreadPoolExecutor.AbortPolicy()); }
    @Bean ExecutorService inventoryExecutor() { return new ThreadPoolExecutor(10, 30, 60, SECONDS, new ArrayBlockingQueue<>(50), new ThreadPoolExecutor.AbortPolicy()); }
}
```

Bounded queue + `AbortPolicy` = reject when full instead of piling up forever.

### Separate DB connection pools

```
HikariCP "oltp"      max 30 connections ──▶ checkout, payments (critical)
HikariCP "reporting" max 5 connections  ──▶ heavy reports (can't starve checkout)
```

---

## Bulkhead + Circuit Breaker + Timeout

```mermaid
flowchart LR
    R[Request] --> B{Bulkhead<br/>permit free?}
    B -- no --> FB[Fallback: busy]
    B -- yes --> CB{Circuit<br/>closed?}
    CB -- no --> FB2[Fallback: service down]
    CB -- yes --> TO[Call with timeout]
    TO --> S[Remote service]
```

| Pattern | Protects against |
|---|---|
| **Timeout** | A single call hanging forever |
| **Bulkhead** | One dependency using **all** resources |
| **Circuit breaker** | Repeatedly calling something that is **down** |
| **Rate limiter** | Too many calls per time unit |

See also [03_Circuit_Breaker_Pattern.md](03_Circuit_Breaker_Pattern.md).

---

## Sizing the bulkhead

A rough formula (Little's Law):

```
concurrent calls needed ≈ requests per second × average latency (s)
e.g. 100 req/s × 0.2 s = 20 concurrent calls → max-concurrent-calls ≈ 20–25
```

Too small → you reject healthy traffic. Too big → no isolation. Measure and tune.

---

## Pros and cons

| ✅ Pros | ❌ Cons |
|---|---|
| Limits blast radius of failures | Resources may sit idle in one pool while another is full |
| Keeps critical features working | Needs careful sizing and tuning |
| Protects against noisy neighbours | More configuration / more deployments |
| Works well with circuit breakers | Rejected requests need good fallbacks |

## Interview quick answers
- **What is a bulkhead?** Isolating resources into pools so a failure in one doesn't exhaust resources for others.
- **Semaphore vs thread pool bulkhead?** Semaphore limits concurrency on the caller thread (cheap); thread pool runs calls on a separate bounded pool (stronger isolation, async).
- **Bulkhead vs circuit breaker?** Bulkhead limits *how much* of your resources a dependency can use; circuit breaker stops calling a dependency *at all* when it's failing.
