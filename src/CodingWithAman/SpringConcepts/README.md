# Spring Concepts

Detailed notes with diagrams (Mermaid + ASCII). Mermaid renders on GitHub and in IntelliJ's Markdown preview.

| # | Topic | Covers |
|---|---|---|
| 1 | [Spring Cloud API Gateway](01_Spring_Cloud_API_Gateway.md) | Routes, predicates, filters, rate limiting, JWT at the edge, canary |
| 2 | [Spring Security](02_Spring_Security.md) | Filter chain, authentication flow, authorization, JWT / OAuth2 resource server, CSRF, CORS |
| 3 | [Spring Cloud LoadBalancer](03_Spring_Cloud_LoadBalancer.md) | Client vs server-side LB, `@LoadBalanced`, algorithms, zone/health filters, retries |
| 4 | [Spring Cloud Circuit Breaker](04_Spring_Cloud_Circuit_Breaker.md) | States, Resilience4j, retry/time limiter/bulkhead, fallbacks |
| 5 | [Spring Cloud Kubernetes](05_Spring_Cloud_Kubernetes.md) | Discovery, ConfigMaps/Secrets, config reload, RBAC, probes |
| 6 | [Spring Cloud Stream](06_Spring_Cloud_Stream.md) | Binders, functional model, consumer groups, partitions, DLQ |
| 7 | [Spring Boot Admin Server](07_Spring_Boot_Admin_Server.md) | Architecture, client vs discovery registration, notifications, security |
| 8 | [Spring Cloud Config Server](08_Spring_Cloud_Config_Server.md) | Git backend, file priority, refresh, Spring Cloud Bus, encryption, HA |

## How they fit together

```mermaid
flowchart TB
    U[Clients] --> GW[API Gateway<br/>+ Spring Security]
    GW -->|lb:// LoadBalancer| O[order-service]
    O -->|Circuit Breaker + LoadBalancer| P[payment-service]
    O -->|Spring Cloud Stream| MQ[(Kafka)]
    MQ --> N[notification-service]
    CS[Config Server] -. config .-> GW & O & P & N
    ADM[Spring Boot Admin] -. monitors actuator .-> GW & O & P & N
    K8S[Spring Cloud Kubernetes<br/>discovery + ConfigMaps] -. on K8s replaces Eureka / Config Server .-> O
```
