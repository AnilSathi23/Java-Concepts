# Spring Cloud Circuit Breaker

## The problem: cascading failure

In microservices, one slow service can take down everything upstream.

```mermaid
flowchart LR
    U[Users] --> O[order-service]
    O --> P[payment-service]
    P --> B[bank-api 🐌 slow / down]
    style B fill:#f88
```

```
bank-api slow (30s)
   → payment-service threads all waiting on bank-api
      → order-service threads all waiting on payment-service
         → users see timeouts everywhere 💥
```

Every waiting request holds a thread, a DB connection, memory. Soon **all** threads are blocked, and even healthy features fail.

---

## The fix: a circuit breaker

Like an electrical breaker: when too many calls fail, **stop calling** the broken service for a while and **fail fast** with a fallback. Periodically let a few calls through to test if it recovered.

### The three states

```mermaid
stateDiagram-v2
    [*] --> CLOSED
    CLOSED --> OPEN : failure rate ≥ threshold<br/>(e.g. 50% of last 10 calls)
    OPEN --> HALF_OPEN : wait duration elapsed<br/>(e.g. 10s)
    HALF_OPEN --> CLOSED : trial calls succeed
    HALF_OPEN --> OPEN : trial calls fail
```

| State | What happens to calls |
|---|---|
| **CLOSED** | Normal. Calls go through. Failures are counted in a sliding window. |
| **OPEN** | Calls are **not sent**. Fallback runs immediately (`CallNotPermittedException`). |
| **HALF_OPEN** | A few trial calls are allowed. Success → CLOSED, failure → OPEN again. |

```
 time ─────────────────────────────────────────────────────────────▶
 CLOSED   ✓ ✓ ✗ ✓ ✗ ✗ ✗ ✗      (failure rate 60% ≥ 50%)
 OPEN                    ⛔ ⛔ ⛔ ⛔ ⛔ fallback, fallback...  (10s)
 HALF_OPEN                                  ? ? ?  (3 trial calls)
 CLOSED                                          ✓ ✓ ✓ back to normal
```

---

## Spring Cloud Circuit Breaker = an abstraction

Spring Cloud Circuit Breaker gives a common API (`CircuitBreakerFactory`) over implementations. **Resilience4j** is the standard choice (Hystrix is dead).

```mermaid
flowchart TD
    Code[Your code] --> API[Spring Cloud CircuitBreaker API<br/>CircuitBreakerFactory / ReactiveCircuitBreakerFactory]
    API --> R4J[Resilience4j]
    API --> SR[Spring Retry]
    Code -.alternatively.-> ANN[Resilience4j annotations<br/>@CircuitBreaker @Retry @RateLimiter ...]
    ANN --> R4J
```

Resilience4j modules you'll use together:

| Module | Purpose |
|---|---|
| **CircuitBreaker** | Stop calling a failing dependency |
| **Retry** | Retry transient failures |
| **TimeLimiter** | Give up after X seconds |
| **Bulkhead** | Limit concurrent calls so one dependency can't use all threads |
| **RateLimiter** | Limit calls per time period |

---

## Setup

```xml
<!-- Spring Cloud abstraction + Resilience4j -->
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-circuitbreaker-resilience4j</artifactId>
</dependency>
<!-- for annotations (@CircuitBreaker) -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-aop</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
```

### Style 1 – Annotations (most common)

```java
@Service
@RequiredArgsConstructor
public class PaymentGateway {

    private final RestClient bankClient;

    @CircuitBreaker(name = "bank", fallbackMethod = "payFallback")
    @Retry(name = "bank")
    @TimeLimiter(name = "bank")            // needs CompletableFuture / reactive return type
    public CompletableFuture<PaymentResult> pay(PaymentRequest req) {
        return CompletableFuture.supplyAsync(() ->
            bankClient.post().uri("/charge").body(req).retrieve().body(PaymentResult.class));
    }

    // same params + Throwable at the end, same return type
    private CompletableFuture<PaymentResult> payFallback(PaymentRequest req, Throwable ex) {
        return CompletableFuture.completedFuture(PaymentResult.pending(req.orderId(),
            "Bank unavailable, payment queued"));
    }
}
```

Order of decorators (outer → inner) in Resilience4j's Spring Boot integration:

```
Retry ( CircuitBreaker ( RateLimiter ( TimeLimiter ( Bulkhead ( your call ) ) ) ) )
```

So each retry attempt is counted by the circuit breaker, and once it opens, retries stop hitting the service.

### Style 2 – Spring Cloud `CircuitBreakerFactory` (programmatic)

```java
@Service
public class InventoryClient {
    private final CircuitBreakerFactory<?, ?> cbFactory;
    private final RestClient rest;

    public Stock stock(String sku) {
        return cbFactory.create("inventory").run(
            () -> rest.get().uri("/stock/{sku}", sku).retrieve().body(Stock.class),
            ex -> Stock.unknown(sku));          // fallback
    }
}
```

Reactive version: `ReactiveCircuitBreakerFactory.create("inventory").run(mono, fallbackFn)`.

### Style 3 – In the Gateway / Feign
- Gateway: `- name: CircuitBreaker` filter with `fallbackUri` (see API Gateway notes).
- Feign: `spring.cloud.openfeign.circuitbreaker.enabled=true` + `@FeignClient(fallback = ...)`.

---

## Configuration

```yaml
resilience4j:
  circuitbreaker:
    instances:
      bank:
        sliding-window-type: COUNT_BASED        # or TIME_BASED
        sliding-window-size: 10                 # look at last 10 calls
        minimum-number-of-calls: 5              # don't judge until 5 calls
        failure-rate-threshold: 50              # % failures to OPEN
        slow-call-duration-threshold: 2s        # a call > 2s counts as "slow"
        slow-call-rate-threshold: 80            # % slow calls to OPEN
        wait-duration-in-open-state: 10s        # stay OPEN for 10s
        permitted-number-of-calls-in-half-open-state: 3
        automatic-transition-from-open-to-half-open-enabled: true
        record-exceptions:
          - java.io.IOException
          - org.springframework.web.client.HttpServerErrorException
        ignore-exceptions:
          - com.myshop.BusinessValidationException   # 4xx-type errors shouldn't open the circuit
  retry:
    instances:
      bank:
        max-attempts: 3
        wait-duration: 500ms
        enable-exponential-backoff: true
        exponential-backoff-multiplier: 2
  timelimiter:
    instances:
      bank:
        timeout-duration: 3s
  bulkhead:
    instances:
      bank:
        max-concurrent-calls: 20

management:
  endpoints.web.exposure.include: health,circuitbreakers,circuitbreakerevents
  health.circuitbreakers.enabled: true
```

### Sliding windows

```
COUNT_BASED (size 10): evaluates the last 10 calls
 [✓ ✓ ✗ ✓ ✗ ✗ ✓ ✗ ✗ ✗]  → 6/10 failed = 60% → OPEN

TIME_BASED (size 10s): evaluates calls in the last 10 seconds
 |←──────── 10s ────────→|
   ✓ ✗ ✗ ✓ ✗ ✗ ✗          → 5/7 failed = 71% → OPEN
```

---

## Full request flow

```mermaid
sequenceDiagram
    participant O as order-service
    participant CB as CircuitBreaker "bank"
    participant B as bank-api
    participant FB as Fallback

    O->>CB: pay()
    alt state CLOSED
        CB->>B: call
        B--xCB: timeout / 500
        CB->>CB: record failure (rate 60% ≥ 50%) → OPEN
        CB->>FB: run fallback
        FB-->>O: PaymentResult.pending
    else state OPEN
        CB->>FB: fail fast (no network call)
        FB-->>O: PaymentResult.pending
    else state HALF_OPEN
        CB->>B: trial call
        B-->>CB: 200 OK
        CB->>CB: success → CLOSED
        CB-->>O: PaymentResult.success
    end
```

---

## Bulkhead in a picture

```
Without bulkhead                     With bulkhead
┌──────── 200 threads ────────┐      ┌──────── 200 threads ────────┐
│ bank █████████████████████  │      │ bank  ████ (max 20)         │
│ (all stuck waiting)         │      │ stock ████                  │
│ stock ✗ no threads left     │      │ users ████  still working ✓ │
└─────────────────────────────┘      └─────────────────────────────┘
```

---

## Good fallbacks

| Situation | Fallback idea |
|---|---|
| Recommendations down | Return popular items / empty list |
| Price service down | Serve last cached price |
| Payment provider down | Mark order `PAYMENT_PENDING`, retry async via queue |
| Profile picture service down | Default avatar |

A fallback that calls *another* fragile service just moves the problem.

---

## Best practices & pitfalls

- Always set **timeouts**; a circuit breaker can't help if calls hang forever.
- **Ignore business exceptions** (validation, 404) – only infrastructure failures should open the circuit.
- Retry only **idempotent** operations, with **exponential backoff + jitter**.
- `@CircuitBreaker` works through **Spring AOP proxies** – self-invocation (calling the method from the same class) bypasses it.
- Fallback method signature must match: same args + `Throwable`, same return type.
- Monitor `/actuator/circuitbreakers` and export metrics (`resilience4j_circuitbreaker_state`) to Grafana.

## Interview quick answers

- **Circuit breaker vs retry?** Retry handles brief, transient glitches. Circuit breaker protects you when the dependency is *really* down by stopping calls entirely.
- **Why HALF_OPEN?** To probe recovery safely without flooding a service that just came back.
- **Hystrix?** Netflix Hystrix is in maintenance; use Resilience4j.
