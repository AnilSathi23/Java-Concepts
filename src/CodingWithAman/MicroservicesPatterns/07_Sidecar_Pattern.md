# 7. Sidecar Pattern

> **One line:** Run a helper process **next to** your service, in the same pod or host and sharing its lifecycle, to handle cross-cutting tasks like networking, security, logging and config, so the service code stays focused on business logic.

---

## The name

Like a motorcycle **sidecar**: attached to the bike, goes wherever the bike goes, but is a separate unit.

```
   ┌─────────────┐┌─────────┐
   │  Motorbike  ││ Sidecar │
   │ (your app)  ││ (helper)│
   └─────────────┘└─────────┘
       travel together, separate parts
```

---

## The problem

Every service needs the same plumbing:
- mTLS / encryption between services
- retries, timeouts, circuit breaking
- metrics, tracing, log shipping
- config/secret reloading
- service discovery

Option A: put a **library** in every service (Resilience4j, Micrometer, Spring Cloud…).
- ❌ Only works for one language. Your Python and Go services need different libraries.
- ❌ Upgrading means rebuilding and redeploying **every** service.
- ❌ Business code and plumbing are mixed together.

Option B: the **sidecar**: move the plumbing into a separate container that runs beside each service.

---

## The solution

```mermaid
flowchart LR
    subgraph Pod["Kubernetes Pod (shared network + volumes)"]
        APP[order-service<br/>business logic only<br/>localhost:8080]
        SC[Sidecar<br/>e.g. Envoy proxy<br/>mTLS · retries · metrics]
        APP <-->|localhost| SC
    end
    IN[Incoming traffic] --> SC
    SC -->|encrypted mTLS| OUT[Other services]
    SC -.metrics/traces.-> MON[Prometheus / Jaeger]
```

Key properties:
- **Same lifecycle**: starts, scales and dies with the app.
- **Same host/pod**: talks over `localhost` (fast, no network hop).
- **Shares resources**: network namespace, volumes.
- **Language-agnostic**: works for Java, Python, Go, Node alike.
- **Independently updatable**: upgrade the sidecar image without touching app code.

---

## Common sidecar use cases

| Use case | What the sidecar does | Example tools |
|---|---|---|
| **Service mesh proxy** | Intercepts all in/out traffic: mTLS, retries, timeouts, load balancing, traffic splitting | **Envoy** (Istio), Linkerd proxy |
| **Log shipping** | Reads log files from a shared volume and ships them | Fluent Bit, Filebeat |
| **Metrics / tracing agent** | Collects and exports telemetry | OpenTelemetry Collector |
| **Secrets / config** | Fetches secrets and writes them to a shared volume, refreshes them | Vault Agent |
| **Auth proxy** | Handles OAuth login before traffic reaches the app | oauth2-proxy |
| **Protocol adapter** | Exposes a legacy app's metrics in Prometheus format | Exporters |
| **Distributed app runtime** | Pub/sub, state, bindings via HTTP/gRPC on localhost | **Dapr** |

---

## Example 1: Service mesh (the most common sidecar)

```mermaid
flowchart LR
    subgraph PodA["Pod: order-service"]
        A[order app] --> EA[Envoy]
    end
    subgraph PodB["Pod: payment-service"]
        EB[Envoy] --> B[payment app]
    end
    EA -->|mTLS, retries, timeout,<br/>circuit breaking| EB
    CP[Control plane<br/>Istiod] -. config & certificates .-> EA
    CP -.-> EB
```

The app calls `http://payment-service` in plain HTTP. **Envoy** intercepts it, encrypts it with mTLS, applies retry/timeout rules, records metrics and traces, and hands it to the Envoy in the payment pod. **The app code doesn't change at all.**

---

## Example 2: Log-shipping sidecar (Kubernetes YAML)

```mermaid
flowchart LR
    subgraph Pod
        APP[app container] -->|writes /var/log/app.log| VOL[(shared emptyDir volume)]
        VOL -->|reads| FB[fluent-bit sidecar]
    end
    FB --> ES[(Elasticsearch / Loki)]
```

```yaml
apiVersion: v1
kind: Pod
metadata:
  name: order-service
spec:
  volumes:
    - name: logs
      emptyDir: {}
  containers:
    - name: app                              # main container
      image: myshop/order-service:1.4
      volumeMounts:
        - { name: logs, mountPath: /var/log }
    - name: log-shipper                      # sidecar
      image: fluent/fluent-bit:3.0
      volumeMounts:
        - { name: logs, mountPath: /var/log, readOnly: true }
```

> Kubernetes now has **native sidecar containers** (an `initContainer` with `restartPolicy: Always`). They start **before** and stop **after** the main container, which fixes old startup/shutdown ordering problems.

```yaml
spec:
  initContainers:
    - name: log-shipper
      image: fluent/fluent-bit:3.0
      restartPolicy: Always        # ← makes it a native sidecar
```

---

## Related patterns

| Pattern | Idea |
|---|---|
| **Sidecar** | Helper beside the app that adds capabilities |
| **Ambassador** | A sidecar that **proxies outgoing** calls to the outside world (adds retries, auth, routing) |
| **Adapter** | A sidecar that **translates the app's output** into a standard format (e.g. metrics → Prometheus) |
| **Service mesh** | A sidecar on every service + a central control plane |
| **Ambient / sidecar-less mesh** | Newer approach (Istio ambient, Cilium): node-level proxies instead of one per pod to save resources |

---

## Library vs Sidecar

| | Library (e.g. Resilience4j in code) | Sidecar (e.g. Envoy) |
|---|---|---|
| Languages | One | Any |
| Upgrade | Redeploy every service | Swap sidecar image / mesh rollout |
| Latency | None (in-process) | Small extra local hop |
| Resources | Lower | Extra CPU/memory per pod |
| App awareness | Can use business context (custom fallbacks) | Network level only |
| Ops complexity | Low | Higher (mesh, control plane) |

Many teams use **both**: the mesh for mTLS, traffic and telemetry, and libraries for business-aware fallbacks.

---

## Pros and cons

| ✅ Pros | ❌ Cons |
|---|---|
| Separates business logic from plumbing | Extra container per instance: CPU/memory cost |
| Language-agnostic, consistent behaviour | Small added latency |
| Update plumbing without changing apps | More complex deployments and debugging |
| Reusable across all services | Startup/shutdown ordering issues (fixed by native sidecars) |

## When to use
- ✅ Polyglot services, platform teams providing shared capabilities, service mesh, log/metrics agents.
- ❌ Few services in one language where a library is simpler; very resource-constrained environments.

## Interview quick answers
- **What is a sidecar?** A helper container deployed alongside the main service, sharing its lifecycle and network, that adds cross-cutting features.
- **Example?** Envoy proxy in Istio, Fluent Bit log shipper, Vault agent, Dapr.
- **Sidecar vs library?** Sidecar is language-agnostic and independently upgradable, but costs resources and latency.
