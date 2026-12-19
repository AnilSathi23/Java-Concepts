# 2. Service Discovery Pattern

> **One line:** Services find each other by **name** through a registry, instead of hard-coding IP addresses that keep changing.

---

## The problem

In the cloud, service instances come and go all the time:

```
09:00  payment-service → 10.0.0.5, 10.0.0.6
09:05  autoscaling     → 10.0.0.5, 10.0.0.6, 10.0.0.9   (new instance)
09:10  10.0.0.6 crashes, replaced by 10.0.0.14
09:20  new deploy      → 10.0.1.2, 10.0.1.3, 10.0.1.4   (all IPs changed)
```

If `order-service` has `payment.url=http://10.0.0.5:8080` in its config, it breaks at 09:20. We need a **phone book that updates itself**.

---

## The solution: a Service Registry

```mermaid
flowchart TB
    subgraph Registry["Service Registry (Eureka / Consul / K8s)"]
        T["payment-service → 10.0.0.5:8080, 10.0.0.9:8080<br/>order-service → 10.0.0.7:8080<br/>user-service → 10.0.0.8:8080"]
    end
    P1[payment #1] -- 1. register + heartbeat --> Registry
    P2[payment #2] -- 1. register + heartbeat --> Registry
    O[order-service] -- 2. where is payment-service? --> Registry
    Registry -- 3. list of instances --> O
    O -- 4. call --> P2
```

Three parts:
1. **Service registry**: a database of live instances (name → addresses + health + metadata).
2. **Registration**: each instance adds itself when it starts and removes itself when it stops.
3. **Discovery**: a caller asks the registry for instances of a service name.

---

## Registration: two styles

### Self-registration
The service registers itself and sends **heartbeats** ("I'm alive") every few seconds. If heartbeats stop, the registry removes it.

```mermaid
sequenceDiagram
    participant P as payment-service
    participant R as Registry (Eureka)
    P->>R: REGISTER payment-service 10.0.0.5:8080
    loop every 30s
        P->>R: heartbeat
    end
    Note over P: crashes 💥
    R->>R: no heartbeat for 90s → evict instance
```

Example: Netflix Eureka with Spring Cloud.

### Third-party registration
A separate component (the **registrar**) watches the platform and registers instances for you. The service has no discovery code.

Example: **Kubernetes**: when a pod becomes ready, Kubernetes adds its IP to the Service's endpoints automatically. Also Consul with Registrator.

---

## Discovery: two styles

### Client-side discovery

The **caller** asks the registry and picks an instance itself (client-side load balancing).

```mermaid
flowchart LR
    O[order-service<br/>+ discovery client<br/>+ load balancer] -->|1. lookup| R[(Registry)]
    R -->|2. instances| O
    O -->|3. call chosen instance| P1[payment #1]
    O -.-> P2[payment #2]
```

- ✅ No extra hop, caller can use smart rules (zone, retry next instance).
- ❌ Every service needs a client library for its language.
- Examples: **Eureka + Spring Cloud LoadBalancer**, Consul client.

### Server-side discovery

The caller calls a **load balancer / router** by a stable name; the router asks the registry and forwards.

```mermaid
flowchart LR
    O[order-service] -->|http://payment-service| LB[Router / LB<br/>K8s Service, AWS ALB]
    LB -->|lookup| R[(Registry)]
    LB --> P1[payment #1]
    LB --> P2[payment #2]
```

- ✅ Callers stay simple, works for any language.
- ❌ Extra hop; the router must be highly available.
- Examples: **Kubernetes Service + DNS** (`payment-service.shop.svc.cluster.local`), AWS ALB, Nginx + Consul.

| | Client-side | Server-side |
|---|---|---|
| Who picks the instance | Caller | Router / LB |
| Extra network hop | No | Yes |
| Language dependency | Needs a library | None |
| Typical | Eureka, Consul | Kubernetes, AWS ELB |

---

## Health checks keep the registry honest

```
Registry view of payment-service:
  10.0.0.5  ✅ UP       (heartbeat ok, /health = UP)
  10.0.0.9  ⚠️ DOWN     (DB connection failing) → removed from results
  10.0.0.14 ⏳ STARTING (not ready yet)       → not returned
```

- **Heartbeat / TTL**: the instance must check in regularly.
- **Active checks**: the registry calls `/actuator/health`.
- **Readiness**: don't send traffic until the instance is ready (Kubernetes readiness probe).

---

## Spring Boot + Eureka example

**Eureka server**
```java
@SpringBootApplication
@EnableEurekaServer
public class DiscoveryServer { public static void main(String[] a) { SpringApplication.run(DiscoveryServer.class, a); } }
```
```yaml
server.port: 8761
eureka.client:
  register-with-eureka: false
  fetch-registry: false
```

**Any service (client)**
```yaml
spring.application.name: payment-service      # the name others will use
eureka.client.service-url.defaultZone: http://localhost:8761/eureka
```

**Caller**
```java
@Bean @LoadBalanced
RestClient.Builder restClientBuilder() { return RestClient.builder(); }

restClientBuilder.build().get().uri("http://payment-service/pay/42").retrieve().body(String.class);
// "payment-service" is resolved through Eureka, no IP anywhere
```

On Kubernetes you usually skip Eureka; see [../SpringConcepts/05_Spring_Cloud_Kubernetes.md](../SpringConcepts/05_Spring_Cloud_Kubernetes.md) and [../SpringConcepts/03_Spring_Cloud_LoadBalancer.md](../SpringConcepts/03_Spring_Cloud_LoadBalancer.md).

---

## Popular tools

| Tool | Type | Notes |
|---|---|---|
| **Netflix Eureka** | Registry (AP, availability first) | Classic in Spring Cloud |
| **HashiCorp Consul** | Registry + KV + health checks | Multi-datacenter, DNS interface |
| **Kubernetes** | Built-in (Services, DNS, Endpoints) | Default choice on K8s |
| **Apache Zookeeper / etcd** | Strongly consistent stores | Building blocks |
| **AWS Cloud Map** | Managed | AWS-native |

---

## Pros and cons

| ✅ Pros | ❌ Cons |
|---|---|
| No hard-coded IPs; works with autoscaling | Registry is critical infrastructure, needs HA |
| Unhealthy instances removed automatically | Stale entries for a few seconds after a crash |
| Enables client-side load balancing | Another component (unless the platform gives it, like K8s) |

## Best practices
- Run the registry as a **cluster** (3 Eureka/Consul nodes).
- Use **readiness** checks so instances get traffic only when ready.
- Cache the registry locally in clients so a brief registry outage doesn't stop calls.
- Combine with **retries on another instance** to cover stale entries.
- On Kubernetes, prefer built-in DNS discovery unless you need client-side features.

## Interview quick answers
- **Why service discovery?** Instances are dynamic; callers need an up-to-date way to find them by name.
- **Client-side vs server-side?** Client queries registry and picks an instance itself; server-side goes through a router that does the lookup.
- **How does Eureka detect dead instances?** Missing heartbeats → eviction after the lease expires.
