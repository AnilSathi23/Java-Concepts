# Spring Cloud API Gateway

## What it is

An **API Gateway** is the single front door for all your microservices. Clients (web, mobile, partners) talk only to the gateway. The gateway decides **which service** should handle each request and applies **common concerns** (auth, rate limiting, logging, retries, CORS) in one place.

**Spring Cloud Gateway** is Spring's gateway. It comes in two flavours:

| Flavour | Starter (Spring Cloud 2025.x+) | Runs on |
|---|---|---|
| Reactive (original, most common) | `spring-cloud-starter-gateway-server-webflux` | Spring WebFlux + Netty (non-blocking) |
| Servlet | `spring-cloud-starter-gateway-server-webmvc` | Spring MVC + Tomcat (works well with virtual threads) |

> Older versions used `spring-cloud-starter-gateway` and the property prefix `spring.cloud.gateway.routes`. Newer versions use `spring.cloud.gateway.server.webflux.routes` (old prefix still works but is deprecated).

---

## Why you need it

Without a gateway:

```
 Mobile App ──▶ order-service:8081
            ──▶ payment-service:8082
            ──▶ user-service:8083        ← client knows every host/port,
 Web App   ──▶ order-service:8081           every service repeats auth, CORS, logging
            ──▶ ...
```

With a gateway:

```mermaid
flowchart LR
    M[Mobile App] --> G
    W[Web App] --> G
    P[Partner API] --> G
    subgraph Gateway["Spring Cloud Gateway :8080"]
        G[Routing + Filters<br/>Auth · Rate limit · Logging · Retry]
    end
    G -->|/orders/**| O[order-service]
    G -->|/payments/**| PS[payment-service]
    G -->|/users/**| U[user-service]
    G -. lookup .-> D[(Service Discovery<br/>Eureka / Kubernetes)]
```

Benefits:
- **One entry point** – clients only know `api.myshop.com`.
- **Cross-cutting concerns in one place** – JWT validation, rate limiting, CORS, request IDs.
- **Hides internal topology** – services can be split, renamed or moved freely.
- **Protocol / payload shaping** – rewrite paths, add headers, aggregate responses.

---

## Core building blocks

There are only three ideas to learn: **Route**, **Predicate**, **Filter**.

| Concept | Meaning | Example |
|---|---|---|
| **Route** | An ID + a destination URI + predicates + filters | `orders` → `lb://order-service` |
| **Predicate** | A condition that must match for the route to be chosen | `Path=/orders/**`, `Method=GET`, `Header=X-Version, v2` |
| **Filter** | Modifies the request before forwarding or the response after | `StripPrefix=1`, `AddRequestHeader`, `CircuitBreaker`, `RequestRateLimiter` |

### How a request flows

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant H as Gateway Handler Mapping
    participant F as Filter Chain (pre)
    participant S as Downstream Service
    participant F2 as Filter Chain (post)

    C->>H: GET /orders/42
    H->>H: Evaluate predicates of each route
    H->>F: Route "orders" matched
    F->>F: Global filters (auth, logging)<br/>Route filters (StripPrefix, AddHeader)
    F->>S: GET http://order-service/42
    S-->>F2: 200 OK {order}
    F2->>F2: Post filters (add response headers, metrics)
    F2-->>C: 200 OK {order}
```

```
           ┌──────────────────── Spring Cloud Gateway ─────────────────────┐
Request ──▶│ Handler Mapping ──▶ [Pre filters] ──▶ Proxy ──▶ Service       │
           │   (predicates)                                     │          │
Response ◀─│              [Post filters] ◀──────────────────────┘          │
           └────────────────────────────────────────────────────────────────┘
```

---

## Setup

**pom.xml**
```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-gateway-server-webflux</artifactId>
</dependency>
<!-- Optional: resolve lb://service-name via Eureka -->
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-netflix-eureka-client</artifactId>
</dependency>
```

### Option 1 – Routes in YAML

```yaml
server:
  port: 8080

spring:
  application:
    name: api-gateway
  cloud:
    gateway:
      server:
        webflux:
          routes:
            - id: orders
              uri: lb://order-service          # lb:// = use Spring Cloud LoadBalancer
              predicates:
                - Path=/api/orders/**
                - Method=GET,POST
              filters:
                - StripPrefix=1                 # /api/orders/42 -> /orders/42
                - AddRequestHeader=X-Source, gateway

            - id: payments
              uri: lb://payment-service
              predicates:
                - Path=/api/payments/**
              filters:
                - StripPrefix=1
                - name: CircuitBreaker
                  args:
                    name: paymentsCB
                    fallbackUri: forward:/fallback/payments
                - name: Retry
                  args:
                    retries: 3
                    statuses: BAD_GATEWAY,SERVICE_UNAVAILABLE

            - id: users-v2
              uri: lb://user-service-v2
              predicates:
                - Path=/api/users/**
                - Header=X-Api-Version, 2       # canary / versioned routing
```

### Option 2 – Routes in Java

```java
@Configuration
public class GatewayRoutes {

    @Bean
    public RouteLocator routes(RouteLocatorBuilder builder) {
        return builder.routes()
            .route("orders", r -> r
                .path("/api/orders/**")
                .filters(f -> f
                    .stripPrefix(1)
                    .addRequestHeader("X-Source", "gateway"))
                .uri("lb://order-service"))
            .route("payments", r -> r
                .path("/api/payments/**")
                .filters(f -> f
                    .stripPrefix(1)
                    .circuitBreaker(c -> c
                        .setName("paymentsCB")
                        .setFallbackUri("forward:/fallback/payments")))
                .uri("lb://payment-service"))
            .build();
    }
}
```

---

## Common predicates

| Predicate | Example | Matches when |
|---|---|---|
| `Path` | `Path=/api/orders/**` | URL path matches |
| `Method` | `Method=GET,POST` | HTTP method matches |
| `Header` | `Header=X-Api-Version, 2` | header exists and matches regex |
| `Query` | `Query=debug, true` | query param matches |
| `Host` | `Host=**.myshop.com` | Host header matches |
| `After` / `Before` / `Between` | `After=2026-12-25T00:00:00Z` | time-based (launch a feature at a time) |
| `Weight` | `Weight=group1, 90` | weighted (canary 90/10) |
| `RemoteAddr` | `RemoteAddr=10.0.0.0/8` | caller IP in range |

### Canary release with `Weight`

```mermaid
flowchart LR
    C[Clients] --> G[Gateway]
    G -->|90%| V1[product-service v1]
    G -->|10%| V2[product-service v2]
```

```yaml
- id: product-v1
  uri: lb://product-service-v1
  predicates: [ Path=/api/products/**, "Weight=products, 90" ]
- id: product-v2
  uri: lb://product-service-v2
  predicates: [ Path=/api/products/**, "Weight=products, 10" ]
```

---

## Common filters

| Filter | What it does |
|---|---|
| `StripPrefix=1` | Removes the first path segment |
| `RewritePath=/api/(?<seg>.*), /${seg}` | Regex path rewrite |
| `AddRequestHeader` / `AddResponseHeader` | Add headers |
| `RemoveRequestHeader=Cookie` | Strip sensitive headers |
| `RequestRateLimiter` | Rate limiting (Redis token bucket) |
| `CircuitBreaker` | Wrap the call in a Resilience4j circuit breaker with fallback |
| `Retry` | Retry on given statuses/exceptions |
| `TokenRelay` | Forward the user's OAuth2 access token downstream |
| `RequestSize` | Reject large bodies |
| `SetStatus`, `RedirectTo` | Change status / redirect |

---

## Global filters (apply to every route)

Use a `GlobalFilter` for things like correlation IDs or logging.

```java
@Component
public class CorrelationIdFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String id = Optional.ofNullable(
                exchange.getRequest().getHeaders().getFirst("X-Correlation-Id"))
            .orElse(UUID.randomUUID().toString());

        ServerHttpRequest req = exchange.getRequest().mutate()
            .header("X-Correlation-Id", id)
            .build();

        return chain.filter(exchange.mutate().request(req).build())     // PRE
            .then(Mono.fromRunnable(() ->                                // POST
                exchange.getResponse().getHeaders().add("X-Correlation-Id", id)));
    }

    @Override
    public int getOrder() { return -1; }   // lower = runs earlier
}
```

---

## Rate limiting with Redis

```mermaid
flowchart LR
    C[Client] --> G[Gateway<br/>RequestRateLimiter]
    G <-->|token bucket per key| R[(Redis)]
    G -->|allowed| S[Service]
    G -.->|429 Too Many Requests| C
```

```yaml
filters:
  - name: RequestRateLimiter
    args:
      redis-rate-limiter.replenishRate: 10    # tokens added per second
      redis-rate-limiter.burstCapacity: 20    # max bucket size
      redis-rate-limiter.requestedTokens: 1
      key-resolver: "#{@userKeyResolver}"
```

```java
@Bean
KeyResolver userKeyResolver() {
    // limit per user; fall back to IP
    return exchange -> Mono.justOrEmpty(
            exchange.getRequest().getHeaders().getFirst("X-User-Id"))
        .defaultIfEmpty(exchange.getRequest().getRemoteAddress().getAddress().getHostAddress());
}
```

---

## Security at the gateway (JWT)

The common pattern: **gateway validates the token, services trust the gateway** (and ideally validate again, zero-trust).

```mermaid
sequenceDiagram
    participant C as Client
    participant IdP as Auth Server (Keycloak / Okta)
    participant G as Gateway (Resource Server)
    participant S as order-service

    C->>IdP: Login
    IdP-->>C: JWT access token
    C->>G: GET /api/orders  (Authorization: Bearer JWT)
    G->>G: Verify signature (JWKS), expiry, scopes
    alt valid
        G->>S: Forward request + token (TokenRelay)
        S-->>G: 200
        G-->>C: 200
    else invalid
        G-->>C: 401 Unauthorized
    end
```

```java
@Configuration
@EnableWebFluxSecurity
public class GatewaySecurity {
    @Bean
    SecurityWebFilterChain chain(ServerHttpSecurity http) {
        return http
            .csrf(ServerHttpSecurity.CsrfSpec::disable)
            .authorizeExchange(ex -> ex
                .pathMatchers("/actuator/health", "/public/**").permitAll()
                .anyExchange().authenticated())
            .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()))
            .build();
    }
}
```

```yaml
spring.security.oauth2.resourceserver.jwt.issuer-uri: https://auth.myshop.com/realms/shop
```

---

## Fallback controller

```java
@RestController
public class FallbackController {
    @GetMapping("/fallback/payments")
    public ResponseEntity<Map<String, String>> paymentsDown() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of("message", "Payments are temporarily unavailable. Please retry."));
    }
}
```

---

## Useful actuator endpoints

```yaml
management.endpoints.web.exposure.include: gateway,health
```

- `GET /actuator/gateway/routes` – list all routes
- `POST /actuator/gateway/refresh` – reload routes
- `GET /actuator/gateway/globalfilters` – see global filters and order

---

## Best practices & pitfalls

- **Never block** in the reactive gateway (no JDBC, no `Thread.sleep`, no `.block()`). Use the WebMVC flavour if you must block.
- Keep the gateway **thin** – routing and cross-cutting concerns only, no business logic.
- Run **at least 2 instances** behind a cloud load balancer; the gateway must not be a single point of failure.
- Set **timeouts** (`httpclient.connect-timeout`, `response-timeout`) – otherwise a slow service ties up the gateway.
- Combine with **Circuit Breaker** + **Retry** carefully (only retry idempotent calls like GET).
- Strip internal headers from client requests (`RemoveRequestHeader`) so clients can't spoof `X-User-Id`.

## Interview quick answers

- **Gateway vs Load balancer?** LB spreads traffic across instances of *one* service (L4/L7). Gateway routes to *many* services and adds API concerns (auth, rate limit, transform). Gateway usually *uses* a load balancer (`lb://`).
- **Gateway vs Zuul?** Zuul 1 was blocking and is in maintenance; Spring Cloud Gateway is its replacement.
- **What does `lb://` mean?** Resolve the service name via the discovery client and choose an instance through Spring Cloud LoadBalancer.
