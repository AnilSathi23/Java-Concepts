# 3. Circuit Breaker Pattern

> **One line:** When a dependency keeps failing, **stop calling it for a while** and fail fast with a fallback, instead of letting failures spread through the whole system.

---

## The problem: cascading failure

```mermaid
flowchart LR
    U[Users] --> A[order-service]
    A --> B[payment-service]
    B --> C[bank-api 🐌]
    style C fill:#f99
```

`bank-api` becomes slow (30s per call). What happens:

```
t=0s   bank-api slow
t=5s   payment-service: all 200 threads waiting on bank-api
t=10s  order-service: all threads waiting on payment-service
t=15s  users: every page times out, even pages that don't need payments 💥
```

One slow service took down everything. Retrying makes it worse: more traffic hits a service that's already struggling.

---

## The idea: like an electrical circuit breaker

When too much current flows, the breaker **trips** and cuts the circuit to protect the house. Later you **reset** it.

A software circuit breaker wraps calls to a dependency and watches the results:

```mermaid
flowchart LR
    C[Caller] --> CB{Circuit Breaker}
    CB -->|CLOSED: let call through| S[Remote service]
    CB -->|OPEN: block call| F[Fallback response]
```

---

## The three states

```mermaid
stateDiagram-v2
    [*] --> CLOSED
    CLOSED --> OPEN : failures exceed threshold
    OPEN --> HALF_OPEN : after wait time
    HALF_OPEN --> CLOSED : test calls succeed
    HALF_OPEN --> OPEN : test call fails
```

| State | Behaviour | Analogy |
|---|---|---|
| **CLOSED** | All calls pass. Failures are counted. | Power on |
| **OPEN** | Calls are rejected **immediately**, fallback returned. No load on the failing service. | Breaker tripped |
| **HALF-OPEN** | A few test calls are allowed to see if the service recovered. | Carefully trying the switch again |

### Timeline

```
calls:   ✓ ✓ ✗ ✓ ✗ ✗ ✗ ✗ │ ⛔ ⛔ ⛔ ⛔ ⛔ ⛔ │ ? ? ? │ ✓ ✓ ✓ ✓
state:   ──── CLOSED ─────│──── OPEN (10s) ──│ HALF │── CLOSED ──
                     50% failed → trip      wait   3 tests ok → reset
```

---

## What counts as a failure?

- Exceptions: connection refused, timeouts, HTTP 5xx.
- **Slow calls**: e.g. any call slower than 2s counts as bad, even if it succeeds.
- **Not** business errors: 400 Bad Request or "insufficient balance" should **not** trip the breaker.

Failures are measured over a **sliding window**:
- **Count-based**: last N calls (e.g. last 10).
- **Time-based**: calls in the last N seconds.
- A **minimum number of calls** is required before deciding (don't trip on 1 failure out of 1).

---

## Fallback strategies

| Strategy | Example |
|---|---|
| **Default value** | Recommendations down → show "Top sellers" list |
| **Cached data** | Price service down → last known price |
| **Degraded feature** | Hide the "reviews" section |
| **Queue for later** | Payment provider down → order `PAYMENT_PENDING`, retry from a queue |
| **Friendly error** | "Payments are busy, please try again in a minute" |

---

## Full flow

```mermaid
sequenceDiagram
    participant O as order-service
    participant CB as Circuit Breaker
    participant P as payment-service
    participant FB as Fallback

    Note over CB: CLOSED
    O->>CB: charge()
    CB->>P: call
    P--xCB: timeout
    CB->>CB: failure rate 60% → OPEN
    CB->>FB: fallback
    FB-->>O: PAYMENT_PENDING

    Note over CB: OPEN (no calls to payment-service)
    O->>CB: charge()
    CB->>FB: fail fast in ~1ms
    FB-->>O: PAYMENT_PENDING

    Note over CB: wait 10s → HALF_OPEN
    O->>CB: charge()
    CB->>P: test call
    P-->>CB: 200 OK
    CB->>CB: → CLOSED
    CB-->>O: SUCCESS
```

---

## Circuit breaker works best with friends

```
Retry ─▶ CircuitBreaker ─▶ TimeLimiter ─▶ Bulkhead ─▶ remote call
```

| Pattern | Handles |
|---|---|
| **Timeout** | Don't wait forever; a breaker can't help a call that hangs |
| **Retry** (with backoff) | Short, temporary glitches |
| **Circuit breaker** | Longer outages; stops hammering a dead service |
| **Bulkhead** | Limits how many threads one dependency can use (see [08_Bulkhead_Pattern.md](08_Bulkhead_Pattern.md)) |
| **Fallback** | What to return instead |

---

## Java example (Resilience4j with Spring Boot)

```java
@Service
public class PaymentClient {

    @CircuitBreaker(name = "payment", fallbackMethod = "fallback")
    public PaymentResult charge(Order order) {
        return restClient.post().uri("http://payment-service/charge")
                .body(order).retrieve().body(PaymentResult.class);
    }

    private PaymentResult fallback(Order order, Throwable ex) {
        return PaymentResult.pending(order.id());
    }
}
```

```yaml
resilience4j.circuitbreaker.instances.payment:
  sliding-window-size: 10
  minimum-number-of-calls: 5
  failure-rate-threshold: 50
  slow-call-duration-threshold: 2s
  wait-duration-in-open-state: 10s
  permitted-number-of-calls-in-half-open-state: 3
```

Full Spring details: [../SpringConcepts/04_Spring_Cloud_Circuit_Breaker.md](../SpringConcepts/04_Spring_Cloud_Circuit_Breaker.md)

---

## Pros and cons

| ✅ Pros | ❌ Cons |
|---|---|
| Stops cascading failures | Thresholds need tuning per dependency |
| Fails fast; frees threads | Fallbacks must be designed per use case |
| Gives the failing service time to recover | Can hide problems if nobody monitors breaker state |
| Better user experience (degraded, not broken) | Extra library / config |

## Best practices
- One breaker **per dependency** (not one global breaker).
- Always pair with **timeouts**.
- Ignore business exceptions; record only technical failures.
- **Alert** when a breaker opens; expose state in metrics/dashboards.
- Make fallbacks cheap and safe; don't call another fragile service from a fallback.

## Interview quick answers
- **States?** Closed, Open, Half-open.
- **Retry vs circuit breaker?** Retry is for short glitches; a breaker stops calls during real outages. Used together, the breaker should be outside the retry, so it counts every attempt and stops retries once open.
- **Libraries?** Resilience4j (Java), Polly (.NET); service meshes like Istio also do outlier detection.
