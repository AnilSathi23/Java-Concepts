# Spring Cloud LoadBalancer

## What it is

When a service runs as **many instances**, a caller must pick **one** for each request. **Spring Cloud LoadBalancer** is a **client-side** load balancer: the *calling* service gets the list of instances (from Eureka, Consul, Kubernetes, or a static list) and chooses one itself.

It replaced **Netflix Ribbon**, which is in maintenance mode.

---

## Server-side vs Client-side load balancing

```mermaid
flowchart LR
    subgraph SS["Server-side (Nginx, AWS ALB)"]
        C1[order-service] --> LB[Load Balancer box]
        LB --> P1[payment #1]
        LB --> P2[payment #2]
        LB --> P3[payment #3]
    end
```

```mermaid
flowchart LR
    subgraph CS["Client-side (Spring Cloud LoadBalancer)"]
        C2[order-service<br/>+ LoadBalancer library] -->|1. get instances| R[(Service Registry<br/>Eureka / K8s)]
        C2 -->|2. pick one & call directly| Q1[payment #1]
        C2 -.-> Q2[payment #2]
        C2 -.-> Q3[payment #3]
    end
```

| | Server-side | Client-side |
|---|---|---|
| Extra network hop | Yes | No |
| Single point of failure | The LB box (needs HA) | No central box |
| Who chooses the instance | LB appliance | The calling service |
| Smart per-caller rules (zone, hints, retry) | Limited | Easy |
| Polyglot | Any client | Each client needs the library |

---

## How it works

```mermaid
sequenceDiagram
    autonumber
    participant App as order-service code
    participant WC as @LoadBalanced WebClient / RestClient
    participant LB as ReactorLoadBalancer (RoundRobin)
    participant SL as ServiceInstanceListSupplier
    participant DC as DiscoveryClient (Eureka/K8s)
    participant P as payment-service instance

    App->>WC: GET http://payment-service/pay
    WC->>LB: choose("payment-service")
    LB->>SL: get instances
    SL->>DC: getInstances("payment-service") (cached)
    DC-->>SL: [10.0.0.5:8080, 10.0.0.6:8080, 10.0.0.7:8080]
    SL-->>LB: filtered list (healthy / same zone)
    LB-->>WC: 10.0.0.6:8080
    WC->>P: GET http://10.0.0.6:8080/pay
    P-->>App: 200 OK
```

Main pieces:

| Component | Job |
|---|---|
| `@LoadBalanced` | Marks a `RestTemplate`, `RestClient.Builder` or `WebClient.Builder` so the host name is treated as a **service id** |
| `ServiceInstanceListSupplier` | Supplies the list of instances (discovery + optional filters: caching, health check, zone, hints) |
| `ReactorServiceInstanceLoadBalancer` | Algorithm that picks one: `RoundRobinLoadBalancer` (default), `RandomLoadBalancer`, or custom |
| `LoadBalancerClientFactory` | Creates a separate child context per service id (so each service can have its own config) |

---

## Setup

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-loadbalancer</artifactId>
</dependency>
<!-- plus a discovery client, e.g. Eureka (already pulls in loadbalancer) -->
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-netflix-eureka-client</artifactId>
</dependency>
```

### With RestClient (Spring Boot 3.2+)

```java
@Configuration
public class HttpConfig {
    @Bean
    @LoadBalanced
    RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }
}

@Service
public class PaymentClient {
    private final RestClient client;

    PaymentClient(RestClient.Builder builder) {
        this.client = builder.baseUrl("http://payment-service").build(); // service id, not host!
    }

    public PaymentResponse pay(PaymentRequest req) {
        return client.post().uri("/pay").body(req).retrieve().body(PaymentResponse.class);
    }
}
```

### With WebClient (reactive)

```java
@Bean
@LoadBalanced
WebClient.Builder webClientBuilder() { return WebClient.builder(); }

webClientBuilder.build().get().uri("http://inventory-service/stock/{id}", id)
    .retrieve().bodyToMono(Stock.class);
```

### With OpenFeign

Feign uses Spring Cloud LoadBalancer automatically:

```java
@FeignClient(name = "payment-service")
public interface PaymentFeignClient {
    @PostMapping("/pay")
    PaymentResponse pay(@RequestBody PaymentRequest req);
}
```

### With Gateway

`uri: lb://payment-service` → the gateway uses the same load balancer.

### Without a registry (static list, good for local dev/tests)

```yaml
spring:
  cloud:
    discovery:
      client:
        simple:
          instances:
            payment-service:
              - uri: http://localhost:8081
              - uri: http://localhost:8082
```

---

## Algorithms

```
Round Robin (default)          Random                     Weighted / Custom
req1 → #1                      req1 → #3                  #1 (weight 3) ███
req2 → #2                      req2 → #1                  #2 (weight 1) █
req3 → #3                      req3 → #3                  → #1 gets ~75% of traffic
req4 → #1                      req4 → #2
```

### Switch to Random for one service

```java
public class RandomLbConfig {          // NOT annotated with @Configuration (keeps it per-client)
    @Bean
    ReactorLoadBalancer<ServiceInstance> randomLoadBalancer(Environment env,
            LoadBalancerClientFactory factory) {
        String name = env.getProperty(LoadBalancerClientFactory.PROPERTY_NAME);
        return new RandomLoadBalancer(
            factory.getLazyProvider(name, ServiceInstanceListSupplier.class), name);
    }
}

@Configuration
@LoadBalancerClient(name = "payment-service", configuration = RandomLbConfig.class)
public class LbClientsConfig { }
```

Use `@LoadBalancerClients(defaultConfiguration = ...)` to change it for all services.

---

## Instance list filters (supplier chain)

You can stack behaviours on top of discovery:

```mermaid
flowchart LR
    D[DiscoveryClient] --> Z[Zone preference] --> H[Health check] --> C[Caching] --> LB[RoundRobin]
```

```java
@Bean
ServiceInstanceListSupplier supplier(ConfigurableApplicationContext ctx) {
    return ServiceInstanceListSupplier.builder()
        .withDiscoveryClient()
        .withZonePreference()      // prefer instances in my zone
        .withHealthChecks()        // ping /actuator/health, drop unhealthy
        .withCaching()
        .build(ctx);
}
```

Or by property:

```yaml
spring:
  cloud:
    loadbalancer:
      configurations: zone-preference   # or health-check, request-based-sticky-session, hint-based
      zone: ap-south-1a
      cache:
        ttl: 35s
```

Other built-ins:
- **Hint-based** – route to instances whose metadata `hint` matches a header (e.g. canary).
- **Request-based sticky session** – keep a user on the same instance via cookie.
- **Same instance preference** – reuse the previously chosen instance if available.

---

## Retries

```yaml
spring:
  cloud:
    loadbalancer:
      retry:
        enabled: true
        max-retries-on-same-service-instance: 0
        max-retries-on-next-service-instance: 2
        retry-on-all-operations: false     # only GET by default (idempotent)
        retryable-status-codes: 502,503
```

```
call #1 → instance A → 503
retry   → instance B → 200 ✅
```

Add `spring-retry` (blocking) or reactor retry for WebClient.

---

## Best practices & pitfalls

- Inject the **`@LoadBalanced` builder**, not a plain one, or `http://payment-service` won't resolve.
- Don't put a per-client config class under `@ComponentScan` with `@Configuration`, or it becomes global.
- Keep the **cache TTL** close to registry refresh time, or you'll call dead instances after scale-down.
- Combine with **Circuit Breaker** and **timeouts**; load balancing alone doesn't stop cascading failures.
- On **Kubernetes** you can either use K8s Services (server-side via kube-proxy) or Spring Cloud Kubernetes discovery (client-side, pod IPs).

## Interview quick answers

- **Ribbon vs Spring Cloud LoadBalancer?** Ribbon is Netflix, blocking, maintenance-only. Spring Cloud LoadBalancer is Spring's reactive-friendly replacement.
- **Default algorithm?** Round robin.
- **What does `@LoadBalanced` do?** Adds an interceptor/filter that replaces the service id in the URL with a real `host:port` chosen by the load balancer.
