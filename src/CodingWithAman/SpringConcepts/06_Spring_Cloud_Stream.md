# Spring Cloud Stream

## What it is

**Spring Cloud Stream** is a framework for building **event-driven microservices** that talk through a message broker (Kafka, RabbitMQ, Pulsar, Solace, AWS Kinesis…) **without writing broker-specific code**.

You write plain Java functions (`Supplier`, `Function`, `Consumer`). Spring Cloud Stream connects them to topics/queues through a **binder**.

```mermaid
flowchart LR
    subgraph App["Your Spring Boot App"]
        F["Function#lt;Order, Payment#gt;<br/>business logic only"]
    end
    IN[(orders topic)] -->|input binding| B1[Binder<br/>Kafka / Rabbit] --> F
    F --> B2[Binder] -->|output binding| OUT[(payments topic)]
```

Switch from RabbitMQ to Kafka by **changing the dependency and config**, not the code.

---

## Core concepts

| Concept | Meaning |
|---|---|
| **Binder** | Plugin that knows how to talk to a specific broker (`spring-cloud-stream-binder-kafka`, `-rabbit`) |
| **Binding** | Bridge between your function's input/output and a broker destination |
| **Destination** | Topic (Kafka) / exchange (RabbitMQ) |
| **Consumer group** | Instances sharing a group split the messages (each message processed once per group) |
| **Partitioning** | Same key always goes to the same partition/instance (ordering) |
| **Message** | Payload + headers (`Message<T>`) |

### Binding naming convention

```
<functionName>-in-<index>     e.g. processOrder-in-0
<functionName>-out-<index>    e.g. processOrder-out-0
```

---

## The functional model

```mermaid
flowchart LR
    S["Supplier#lt;T#gt;<br/>(producer, polled every 1s)"] -->|-out-0| T1[(topic)]
    T2[(topic)] -->|-in-0| FN["Function#lt;I,O#gt;<br/>(processor)"] -->|-out-0| T3[(topic)]
    T4[(topic)] -->|-in-0| C["Consumer#lt;T#gt;<br/>(sink)"]
```

### Example: order → payment → notification

```mermaid
flowchart LR
    OS[order-service<br/>StreamBridge.send] --> T1[(orders)]
    T1 --> PS[payment-service<br/>Function processOrder]
    PS --> T2[(payments)]
    T2 --> NS[notification-service<br/>Consumer notify]
```

**Dependencies**
```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-stream</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-stream-binder-kafka</artifactId>   <!-- or -binder-rabbit -->
</dependency>
```

**payment-service (processor)**
```java
@Configuration
public class PaymentFunctions {

    @Bean
    public Function<OrderPlaced, PaymentProcessed> processOrder(PaymentService service) {
        return order -> service.charge(order);     // just business logic
    }
}
```

```yaml
spring:
  cloud:
    function:
      definition: processOrder
    stream:
      bindings:
        processOrder-in-0:
          destination: orders
          group: payment-service        # consumer group (important!)
          content-type: application/json
        processOrder-out-0:
          destination: payments
      kafka:
        binder:
          brokers: localhost:9092
```

**notification-service (consumer)**
```java
@Bean
public Consumer<PaymentProcessed> notify(EmailService email) {
    return p -> email.send(p.customerEmail(), "Payment received for " + p.orderId());
}
```

**order-service (producer on demand – e.g. from a REST call)**
```java
@RestController
@RequiredArgsConstructor
public class OrderController {
    private final StreamBridge streamBridge;

    @PostMapping("/orders")
    public ResponseEntity<Void> place(@RequestBody OrderPlaced order) {
        streamBridge.send("orders", MessageBuilder.withPayload(order)
            .setHeader(KafkaHeaders.KEY, order.customerId())   // partition key
            .build());
        return ResponseEntity.accepted().build();
    }
}
```

**Periodic producer**
```java
@Bean
public Supplier<Heartbeat> heartbeat() {   // polled every second by default
    return () -> new Heartbeat(Instant.now());
}
```

---

## Consumer groups

```mermaid
flowchart LR
    T[(orders topic<br/>3 partitions)] --> G1
    T --> G2
    subgraph G1["group: payment-service"]
        P1[payment #1 ← p0]
        P2[payment #2 ← p1, p2]
    end
    subgraph G2["group: analytics-service"]
        A1[analytics #1 ← p0, p1, p2]
    end
```

- Within a group: **each message goes to one instance** (work sharing).
- Across groups: **each group gets every message** (pub/sub).
- **No group** → anonymous, non-durable subscription: every instance gets every message and messages sent while it's down are lost. Always set `group` in production.

---

## Partitioning (ordering per key)

```yaml
spring.cloud.stream.bindings.processOrder-out-0.producer:
  partition-key-expression: headers['customerId']
  partition-count: 3
```

```
customer A orders → partition 0 → always same consumer → processed in order
customer B orders → partition 2
```

---

## Error handling: retries and DLQ

```mermaid
flowchart LR
    T[(orders)] --> C[Consumer]
    C -->|success| OK[ack / commit offset]
    C -->|exception| R{retry 3x<br/>with backoff}
    R -->|still failing| DLQ[(orders.payment-service.dlq)]
    R -->|succeeds| OK
```

```yaml
spring:
  cloud:
    stream:
      bindings:
        processOrder-in-0:
          consumer:
            max-attempts: 3
            back-off-initial-interval: 1000
            back-off-multiplier: 2.0
      kafka:
        bindings:
          processOrder-in-0:
            consumer:
              enable-dlq: true
              dlq-name: orders.payment-service.dlq
```

Poison messages go to the **dead-letter queue** instead of blocking the partition. Monitor and replay them later.

---

## Composing functions

```yaml
spring.cloud.function.definition: validate|enrich|processOrder
```

`validate`, `enrich`, `processOrder` are chained into one pipeline: binding name becomes `validate|enrich|processOrder-in-0` (alias it with `spring.cloud.stream.function.bindings`).

Multiple independent functions: `definition: processOrder;notify`.

---

## Testing without a broker

```java
@SpringBootTest
@Import(TestChannelBinderConfiguration.class)
class PaymentFunctionsTest {
    @Autowired InputDestination input;
    @Autowired OutputDestination output;

    @Test
    void processesOrder() {
        input.send(MessageBuilder.withPayload(new OrderPlaced("o1", 100)).build(), "orders");
        Message<byte[]> out = output.receive(1000, "payments");
        assertThat(new String(out.getPayload())).contains("o1");
    }
}
```

(add `spring-cloud-stream-test-binder` test dependency)

---

## Spring Cloud Stream vs Spring Kafka

| | Spring Cloud Stream | Spring for Apache Kafka (`KafkaTemplate`, `@KafkaListener`) |
|---|---|---|
| Abstraction | Broker-agnostic | Kafka-specific |
| Code style | Functions + config | Annotations + templates |
| Kafka features (transactions, headers, seek) | Most via binder props | Full control |
| Best for | Portable event pipelines, many services | Deep Kafka tuning, Kafka Streams details |

---

## Best practices & pitfalls

- Always set a **consumer `group`** for durability and load sharing.
- Make consumers **idempotent** – messages can be delivered more than once (at-least-once).
- Use the **Outbox pattern** when you must save to DB *and* publish an event reliably (see `Microservices_Patterns/OUTBOX.md`).
- Configure a **DLQ**; never let one bad message block a partition forever.
- Use a **schema** (Avro/JSON Schema + registry) to evolve message formats safely.
- Don't forget `spring.cloud.function.definition` when you have more than one function bean.

## Interview quick answers

- **What is a binder?** The adapter between Spring Cloud Stream and a specific broker.
- **What replaced `@EnableBinding`/`@StreamListener`?** The functional model (`Supplier/Function/Consumer` beans) – the annotation model is removed.
- **How to send a message from a REST controller?** `StreamBridge.send(bindingOrDestination, payload)`.
