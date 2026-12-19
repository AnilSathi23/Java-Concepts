# 1. API Gateway Pattern

> **One line:** Put a single entry point in front of all your services, so clients talk to one address and common concerns are handled in one place.

---

## The problem

A shop app has `user`, `product`, `order`, `payment` and `review` services. Without a gateway, the mobile app must:

```
            ┌──────────▶ user-service     :8081
            ├──────────▶ product-service  :8082
Mobile App ─┼──────────▶ order-service    :8083
            ├──────────▶ payment-service  :8084
            └──────────▶ review-service   :8085
```

Problems:
1. **Client knows internal addresses.** Split or rename a service and every app release breaks.
2. **Too many round trips.** A product page may need 4 calls over a slow mobile network.
3. **Repeated cross-cutting code.** Each service re-implements auth, rate limiting, CORS, logging.
4. **Security surface.** Every service is exposed to the internet.
5. **Protocol mismatch.** Internal services may use gRPC or messaging; browsers want HTTP/JSON.

---

## The solution

```mermaid
flowchart LR
    W[Web] --> GW
    M[Mobile] --> GW
    P[Partner] --> GW
    subgraph Edge
        GW[API Gateway<br/>• routing<br/>• auth / JWT check<br/>• rate limiting<br/>• SSL termination<br/>• logging, tracing<br/>• aggregation]
    end
    subgraph Internal network
        GW --> U[user-service]
        GW --> PR[product-service]
        GW --> O[order-service]
        GW --> PA[payment-service]
    end
```

The gateway is a **reverse proxy with brains**. Clients only know `api.myshop.com`.

---

## What a gateway does

| Responsibility | Example |
|---|---|
| **Routing** | `/api/orders/**` → order-service |
| **Authentication** | Validate the JWT once at the edge |
| **Rate limiting / throttling** | 100 requests/min per user, 429 after that |
| **SSL/TLS termination** | HTTPS outside, plain or mTLS inside |
| **Request aggregation** | One `/product-page/42` call → product + reviews + stock |
| **Protocol translation** | REST outside → gRPC inside |
| **Caching** | Cache `GET /products` for 60s |
| **Observability** | Add a correlation/trace ID, log every request |
| **Resilience** | Timeouts, retries, circuit breakers, fallbacks |
| **Canary / A-B routing** | 10% of traffic to v2 |

### Request aggregation (API composition)

```mermaid
sequenceDiagram
    participant App as Mobile App
    participant GW as Gateway
    participant P as product-service
    participant R as review-service
    participant S as stock-service

    App->>GW: GET /product-page/42
    par in parallel
        GW->>P: GET /products/42
        GW->>R: GET /reviews?product=42
        GW->>S: GET /stock/42
    end
    P-->>GW: product
    R-->>GW: reviews
    S-->>GW: stock
    GW-->>App: one combined JSON
```

One round trip from the phone instead of three.

---

## Backend for Frontend (BFF): a variation

Different clients need different data. A phone needs a small payload; a web dashboard needs more. Instead of one big gateway full of `if (mobile)` checks, build **one gateway per client type**.

```mermaid
flowchart LR
    M[Mobile App] --> BM[Mobile BFF]
    W[Web App] --> BW[Web BFF]
    PA[Partners] --> BP[Public API Gateway]
    BM --> S1[user]
    BM --> S2[order]
    BW --> S1
    BW --> S2
    BW --> S3[analytics]
    BP --> S2
```

Each BFF is owned by the team building that frontend.

---

## Gateway vs Load Balancer vs Service Mesh

| | Load balancer | API Gateway | Service mesh |
|---|---|---|---|
| Traffic | Spreads load across copies of **one** service | Routes **external** traffic to **many** services | **Service-to-service** (east-west) traffic |
| Smarts | Health checks, algorithms | Auth, rate limit, aggregation, transforms | mTLS, retries, traffic splitting, telemetry |
| Example | AWS ALB, Nginx | Spring Cloud Gateway, Kong, AWS API Gateway, Apigee | Istio, Linkerd |

```
Internet ──▶ Cloud LB ──▶ API Gateway (north-south) ──▶ services ◀──▶ services (east-west, mesh)
```

---

## Implementation options

- **Spring Cloud Gateway** (Java), see [../SpringConcepts/01_Spring_Cloud_API_Gateway.md](../SpringConcepts/01_Spring_Cloud_API_Gateway.md)
- **Kong**, **Nginx**, **Envoy**, **Traefik** (open source)
- **AWS API Gateway**, **Azure API Management**, **Google Apigee** (managed)

Tiny Spring Cloud Gateway example:
```yaml
spring.cloud.gateway.server.webflux.routes:
  - id: orders
    uri: lb://order-service
    predicates: [ Path=/api/orders/** ]
    filters: [ StripPrefix=1 ]
```

---

## Pros and cons

| ✅ Pros | ❌ Cons |
|---|---|
| Clients are decoupled from internal structure | One more thing to run, scale and monitor |
| Cross-cutting concerns in one place | **Single point of failure** if not highly available |
| Fewer round trips (aggregation) | Extra network hop (a little latency) |
| Smaller attack surface | Can turn into a "god service" if business logic creeps in |
| Easy versioning and canary releases | Can become a team bottleneck if one team owns all routes |

## Best practices
- Keep it **thin**: routing and cross-cutting concerns only, no business rules.
- Run **2+ instances** behind a load balancer.
- Always set **timeouts** and **circuit breakers** for downstream calls.
- Prefer **BFFs** when client needs differ a lot.
- Services should still verify identity themselves (zero trust), and not blindly trust the gateway.

## Interview quick answers
- **Why an API gateway?** Single entry point, hides internal services, centralises auth/rate limiting/logging, reduces client round trips.
- **Disadvantage?** Possible single point of failure and bottleneck; mitigate with HA and keeping it thin.
- **What is BFF?** A separate gateway per client type (mobile, web) shaped to that client's needs.
