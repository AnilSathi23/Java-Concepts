# Spring Cloud Kubernetes

## What it is

**Spring Cloud Kubernetes** lets Spring Boot apps use **Kubernetes-native features** through the familiar Spring Cloud interfaces:

| Spring Cloud concept | Without Kubernetes | With Spring Cloud Kubernetes |
|---|---|---|
| Service discovery | Eureka server | Kubernetes **Services / Endpoints** API |
| Externalized config | Config Server (Git) | Kubernetes **ConfigMaps** |
| Secrets | Vault / Config Server | Kubernetes **Secrets** |
| Config refresh | Spring Cloud Bus | Watch ConfigMap changes (Configuration Watcher) |
| Load balancing | LoadBalancer + Eureka | LoadBalancer + K8s endpoints (pod IPs) or K8s Service |

So you **don't need to run Eureka or Config Server** on Kubernetes – the cluster already provides them.

```mermaid
flowchart LR
    subgraph Before["Classic Spring Cloud"]
        A1[App] --> E[Eureka Server]
        A1 --> CS[Config Server] --> G[(Git)]
    end
    subgraph After["On Kubernetes"]
        A2[App + Spring Cloud Kubernetes] --> API[Kubernetes API Server]
        API --> SVC[Services/Endpoints]
        API --> CM[ConfigMaps]
        API --> SEC[Secrets]
    end
```

---

## Kubernetes basics you need

```
┌───────────────────────── Kubernetes Cluster ─────────────────────────┐
│  Namespace: shop                                                     │
│                                                                      │
│  Deployment: order-service (replicas: 3)                             │
│     ├─ Pod order-7f9-a  10.1.0.11                                    │
│     ├─ Pod order-7f9-b  10.1.0.12                                    │
│     └─ Pod order-7f9-c  10.1.0.13                                    │
│                                                                      │
│  Service: order-service  (ClusterIP 10.96.0.20 → selects pods above) │
│  ConfigMap: order-service   (application.yaml)                       │
│  Secret:    order-db-secret (username/password)                      │
└──────────────────────────────────────────────────────────────────────┘
```

- **Pod** – running container(s).
- **Deployment** – keeps N pods running, does rolling updates.
- **Service** – stable DNS name + virtual IP in front of pods.
- **ConfigMap / Secret** – configuration / sensitive configuration.

---

## Two client flavours

| Starter | Notes |
|---|---|
| `spring-cloud-starter-kubernetes-client-all` | Uses the official Kubernetes Java client |
| `spring-cloud-starter-kubernetes-fabric8-all` | Uses the Fabric8 client |

`-all` = discovery + config + loadbalancer. You can also pick `-config` or individual pieces.

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-kubernetes-client-all</artifactId>
</dependency>
```

Spring Boot also auto-detects Kubernetes (`spring.main.cloud-platform=kubernetes`) and enables liveness/readiness probes.

---

## 1. Service discovery

```mermaid
sequenceDiagram
    participant O as order-service pod
    participant DC as KubernetesDiscoveryClient
    participant K as Kubernetes API Server
    participant P as payment-service pod

    O->>DC: getInstances("payment-service")
    DC->>K: GET /api/v1/namespaces/shop/endpoints/payment-service
    K-->>DC: [10.1.0.21:8080, 10.1.0.22:8080]
    DC-->>O: ServiceInstances
    O->>P: http://10.1.0.22:8080/pay  (via @LoadBalanced client)
```

```java
@Bean @LoadBalanced
RestClient.Builder restClientBuilder() { return RestClient.builder(); }

// http://payment-service is resolved from Kubernetes
restClientBuilder.build().get().uri("http://payment-service/pay").retrieve()...
```

```yaml
spring:
  cloud:
    kubernetes:
      discovery:
        all-namespaces: false
        namespaces: [shop]
      loadbalancer:
        mode: POD        # POD = pick pod IP (client-side LB); SERVICE = use the K8s Service DNS name
```

> **Do you even need it?** For plain calls, `http://payment-service.shop.svc.cluster.local` via K8s DNS + kube-proxy already load-balances. Use Spring Cloud Kubernetes discovery when you want client-side features (zone preference, retries on next instance, metadata/hints, `DiscoveryClient` in Gateway).

---

## 2. Configuration from ConfigMaps

**ConfigMap**
```yaml
apiVersion: v1
kind: ConfigMap
metadata:
  name: order-service          # matches spring.application.name by default
  namespace: shop
data:
  application.yaml: |
    order:
      max-items: 50
      discount-enabled: true
  application-prod.yaml: |
    order:
      max-items: 100
```

**application.yaml in the app**
```yaml
spring:
  application:
    name: order-service
  config:
    import: "kubernetes:"           # load ConfigMaps/Secrets as property sources
  cloud:
    kubernetes:
      config:
        sources:
          - name: order-service
          - name: shared-config     # extra shared ConfigMap
      secrets:
        enabled: true
        sources:
          - name: order-db-secret
```

**Use it like any property**
```java
@ConfigurationProperties(prefix = "order")
public record OrderProps(int maxItems, boolean discountEnabled) {}
```

```mermaid
flowchart LR
    CM[ConfigMap order-service] --> PS[Kubernetes PropertySource]
    SEC[Secret order-db-secret] --> PS
    PS --> ENV[Spring Environment]
    ENV --> BEAN["@ConfigurationProperties / @Value"]
```

### Secrets – the simpler, safer way
Mounting secrets as **files or env vars** (no API access needed) is often preferred:

```yaml
# Deployment
env:
  - name: SPRING_DATASOURCE_PASSWORD
    valueFrom:
      secretKeyRef: { name: order-db-secret, key: password }
```

---

## 3. Reloading config when a ConfigMap changes

```mermaid
flowchart LR
    Dev[kubectl apply ConfigMap] --> K[K8s API]
    K -- watch event --> CW[Spring Cloud Kubernetes<br/>Configuration Watcher pod]
    CW -- POST /actuator/refresh<br/>or Spring Cloud Bus --> A1[order pod 1]
    CW --> A2[order pod 2]
    A1 --> R["@RefreshScope beans rebuilt"]
```

Options:
1. **Configuration Watcher** (recommended) – a separate deployment that watches ConfigMaps labelled `spring.cloud.kubernetes.config: "true"` and calls refresh on the apps.
2. **In-app reload** – `spring.cloud.kubernetes.reload.enabled=true` (strategies: `refresh`, `restart_context`, `shutdown`). Simpler, but each pod watches the API.
3. **Just roll the pods** – change ConfigMap → `kubectl rollout restart`. Most predictable.

---

## 4. RBAC – the app needs permission

Discovery and config read the Kubernetes API, so the pod's ServiceAccount needs read rights:

```yaml
apiVersion: rbac.authorization.k8s.io/v1
kind: Role
metadata: { name: spring-cloud-k8s-reader, namespace: shop }
rules:
  - apiGroups: [""]
    resources: [services, endpoints, pods, configmaps, secrets]
    verbs: [get, list, watch]
  - apiGroups: ["discovery.k8s.io"]
    resources: [endpointslices]
    verbs: [get, list, watch]
---
apiVersion: rbac.authorization.k8s.io/v1
kind: RoleBinding
metadata: { name: order-service-reader, namespace: shop }
subjects: [{ kind: ServiceAccount, name: order-service, namespace: shop }]
roleRef: { kind: Role, name: spring-cloud-k8s-reader, apiGroup: rbac.authorization.k8s.io }
```

Missing RBAC → errors like `403 Forbidden: User "system:serviceaccount:shop:default" cannot list endpoints`.

---

## 5. Health probes (Spring Boot + Kubernetes)

```yaml
management:
  endpoint.health.probes.enabled: true    # auto-on in K8s
```

```yaml
# Deployment
livenessProbe:
  httpGet: { path: /actuator/health/liveness, port: 8080 }
readinessProbe:
  httpGet: { path: /actuator/health/readiness, port: 8080 }
```

| Probe | Failing means | K8s action |
|---|---|---|
| Liveness | App is broken/deadlocked | Restart the container |
| Readiness | Not ready to serve (starting, warming cache) | Remove pod from Service endpoints |

---

## End-to-end picture

```mermaid
flowchart TB
    U[Users] --> ING[Ingress]
    ING --> GW[api-gateway pods<br/>Spring Cloud Gateway + K8s discovery]
    GW -->|lb://order-service| O1[order pod]
    GW --> O2[order pod]
    O1 -->|lb://payment-service| P1[payment pod]
    subgraph K8s Control Plane
        API[API Server]
    end
    GW -. discover .-> API
    O1 -. ConfigMaps/Secrets .-> API
    CW[Config Watcher] -. watch .-> API
    CW -. refresh .-> O1 & O2
```

---

## Best practices & pitfalls

- Prefer **K8s-native** mechanisms where they're enough (DNS for discovery, mounted Secrets, rolling restarts for config).
- Grant **least-privilege RBAC**, namespace-scoped.
- Don't keep Eureka **and** K8s discovery running in parallel – pick one.
- Use **readiness probes** + graceful shutdown (`server.shutdown=graceful`) for zero-downtime deploys.
- Store real secrets in an external manager (Vault, AWS Secrets Manager) and sync into K8s Secrets.

## Interview quick answers

- **Why use Spring Cloud Kubernetes?** To reuse Spring Cloud APIs (DiscoveryClient, PropertySource, LoadBalancer) on top of Kubernetes primitives instead of running Eureka/Config Server.
- **ConfigMap vs Config Server?** ConfigMap lives in the cluster, no extra server; Config Server gives Git history, encryption, and works outside K8s.
