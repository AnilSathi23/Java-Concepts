# 9. Distributed Tracing

> **One line:** Give every request a **trace ID** that travels across all services it touches, and record timed **spans** at each step, so you can see the full path of a request, where time went, and where it failed.

---

## The problem

A user says *"Checkout took 8 seconds and then failed."* The request went through:

```
Gateway → order-service → inventory-service
                        → payment-service → bank-api
                        → Kafka → notification-service
```

Each service has its own logs, on different pods, in different formats. Questions you can't answer easily:
- Which service was slow?
- Where exactly did it fail?
- Which log lines across 6 services belong to **this** request?

Logs and metrics alone show *that* something is wrong. Tracing shows *where* and *why*.

---

## The solution

```mermaid
flowchart LR
    U[User] --> GW[Gateway<br/>creates traceId=abc123]
    GW -->|traceparent: abc123| O[order-service]
    O -->|traceparent: abc123| I[inventory-service]
    O -->|traceparent: abc123| P[payment-service]
    P -->|traceparent: abc123| B[bank-api]
    O -->|Kafka header: abc123| N[notification-service]
    GW & O & I & P & B & N -. spans .-> C[Collector<br/>OpenTelemetry]
    C --> UI[Tracing backend<br/>Jaeger / Zipkin / Tempo]
```

1. The first service (usually the gateway) creates a **trace ID**.
2. Every outgoing call (HTTP, gRPC, Kafka message) **propagates** the trace context in headers.
3. Each service records **spans** (named, timed operations) with that trace ID.
4. Spans are exported to a backend that stitches them into one **trace**.

---

## Core concepts

| Term | Meaning |
|---|---|
| **Trace** | The whole journey of one request: a tree of spans with the same trace ID |
| **Span** | One unit of work: name, start time, duration, status, attributes |
| **Trace ID** | Unique ID shared by all spans in a trace |
| **Span ID** | Unique ID of one span |
| **Parent span ID** | Links a span to the span that caused it (builds the tree) |
| **Context propagation** | Passing trace ID + span ID to the next service (headers) |
| **Attributes / tags** | Key-values: `http.method=POST`, `order.id=42`, `db.system=postgresql` |
| **Events / logs** | Timestamped notes inside a span ("retrying", exception stack trace) |
| **Sampling** | Recording only some traces to control cost |

### Span tree

```
Trace abc123
└── [Gateway] POST /checkout                      ────────────────────── 8.2s
    └── [order-service] placeOrder                 ─────────────────────  8.1s
        ├── [order-service] INSERT orders           ─                     0.02s
        ├── [inventory] reserveStock                 ──                   0.15s
        ├── [payment] charge                           ────────────────── 7.8s  ⚠️
        │   └── [payment] POST bank-api/charge          ───────────────── 7.7s  ❌ timeout
        └── [kafka] publish OrderFailed                                 ─ 0.01s
```

The **waterfall view** immediately shows: payment → bank-api is the culprit.

---

## Context propagation: W3C Trace Context

The standard header (used by OpenTelemetry, Micrometer Tracing, most vendors):

```
traceparent: 00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01
             │  │                                │                │
           version        trace-id (16 bytes)      parent span-id   flags (01 = sampled)
```

Older systems use B3 headers (`X-B3-TraceId`, `X-B3-SpanId`) from Zipkin.

```mermaid
sequenceDiagram
    participant A as order-service
    participant B as payment-service
    Note over A: span S1 (trace T)
    A->>B: POST /charge<br/>traceparent: 00-T-S1-01
    Note over B: extract T, S1<br/>start span S2 (trace T, parent S1)
    B-->>A: 200
    Note over A,B: Both spans export to the collector → joined by trace T
```

For **async messaging**, the context goes into **message headers** (Kafka headers), so the consumer's span joins the same trace.

---

## Tracing + logs + metrics = observability

```mermaid
flowchart LR
    M[Metrics<br/>error rate jumped to 5%] --> T[Traces<br/>payment → bank-api timing out]
    T --> L[Logs<br/>SocketTimeoutException at BankClient:42<br/>filtered by traceId=abc123]
```

**Put the trace ID in every log line**, so you can jump from a trace to its logs:

```
2026-12-19 10:15:02 ERROR [order-service,4bf92f3577b34da6,00f067aa0ba902b7] Payment failed for order 42
                                        └── traceId ──────┘ └── spanId ──────┘
```

---

## OpenTelemetry: the standard

**OpenTelemetry (OTel)** is the vendor-neutral standard (CNCF) for traces, metrics and logs: APIs, SDKs, auto-instrumentation agents, and the **OTLP** protocol.

```mermaid
flowchart LR
    subgraph Services
        S1[Java app<br/>OTel agent / Micrometer]
        S2[Node app<br/>OTel SDK]
        S3[Go app<br/>OTel SDK]
    end
    S1 & S2 & S3 -->|OTLP| COL[OTel Collector<br/>batch · sample · enrich]
    COL --> J[Jaeger]
    COL --> TP[Grafana Tempo]
    COL --> V[Datadog / New Relic / Honeycomb]
```

Instrument once, send to any backend.

---

## Spring Boot setup (Micrometer Tracing + OpenTelemetry)

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
<dependency>
    <groupId>io.micrometer</groupId>
    <artifactId>micrometer-tracing-bridge-otel</artifactId>
</dependency>
<dependency>
    <groupId>io.opentelemetry</groupId>
    <artifactId>opentelemetry-exporter-otlp</artifactId>
</dependency>
```

(Newer Spring Boot versions also offer a single `spring-boot-starter-opentelemetry`.)

```yaml
spring.application.name: order-service
management:
  tracing:
    sampling:
      probability: 1.0          # 100% in dev; lower in prod (e.g. 0.1)
  otlp:
    tracing:
      endpoint: http://otel-collector:4318/v1/traces
logging:
  pattern:
    correlation: "[${spring.application.name:},%X{traceId:-},%X{spanId:-}] "
```

What you get automatically:
- Incoming HTTP requests → spans
- Outgoing `RestClient` / `WebClient` / `RestTemplate` (built from Spring's builders) → spans + `traceparent` header
- JDBC, Kafka, `@Scheduled` and more with the right instrumentation
- `traceId` / `spanId` in the logging MDC

### Custom spans

```java
@Service
public class PricingService {

    @Observed(name = "pricing.calculate", contextualName = "calculate-price")
    public Money calculate(Order order) { ... }
}

// or manually
@Service
@RequiredArgsConstructor
public class FraudCheck {
    private final Tracer tracer;

    public boolean check(Order o) {
        Span span = tracer.nextSpan().name("fraud-check").tag("order.id", o.id()).start();
        try (Tracer.SpanInScope ws = tracer.withSpan(span)) {
            return rulesEngine.evaluate(o);
        } catch (Exception e) {
            span.error(e);
            throw e;
        } finally {
            span.end();
        }
    }
}
```

Alternative with zero code changes: run with the **OpenTelemetry Java agent** (`-javaagent:opentelemetry-javaagent.jar`).

---

## Sampling

Tracing every request in a high-traffic system is expensive.

| Strategy | How | Trade-off |
|---|---|---|
| **Head-based** | Decide at the start (e.g. keep 10%) and propagate the decision in the `sampled` flag | Cheap; may miss the rare failing request |
| **Tail-based** | Collector buffers whole traces, then keeps errors, slow ones, and a % of the rest | Keeps interesting traces; collector needs memory |
| **Rate-limited** | Max N traces/second | Predictable cost |

Common setup: head-sample ~10% in apps + **tail sampling in the OTel Collector** to always keep errors and slow traces.

---

## Tools

| Tool | Notes |
|---|---|
| **OpenTelemetry** | Standard for instrumentation and transport |
| **Jaeger** | Open-source tracing backend (CNCF) |
| **Zipkin** | Classic, simple; B3 headers |
| **Grafana Tempo** | Cheap object-storage traces, integrates with Loki/Prometheus |
| **AWS X-Ray, Google Cloud Trace, Azure Monitor** | Cloud-managed |
| **Datadog, New Relic, Dynatrace, Honeycomb** | Commercial APM |

---

## Pros and cons

| ✅ Pros | ❌ Cons |
|---|---|
| See the full path of a request across services | Instrumentation effort (less with agents) |
| Find bottlenecks and failing hops fast | Storage cost; needs sampling |
| Connects logs, metrics and traces | Broken propagation (one uninstrumented hop) breaks the trace |
| Shows real service dependency maps | Small runtime overhead |

## Best practices
- Use **OpenTelemetry** and **W3C `traceparent`** everywhere.
- Start the trace at the **edge** (gateway) and propagate through **HTTP and messaging**.
- Add **trace IDs to all logs**; return the trace ID in error responses so support can find it.
- Add business attributes (`order.id`, `customer.tier`) but **no PII/secrets**.
- Use **tail-based sampling** to keep all errors and slow requests.
- Watch out for thread hops (`@Async`, custom executors, reactive): use context-propagating executors.

## Interview quick answers
- **What is distributed tracing?** Following one request across services using a shared trace ID and timed spans.
- **Trace vs span?** A trace is the whole request; a span is one operation inside it.
- **How is context passed?** Headers (`traceparent`, or B3) on HTTP/gRPC; message headers for Kafka/RabbitMQ.
- **Spring Boot 3+?** Micrometer Tracing (replaced Spring Cloud Sleuth) with an OTel or Brave bridge.
