# Spring Cloud Config Server

## What it is

**Spring Cloud Config Server** is a central place to store **externalized configuration** for all your microservices and all environments (dev, qa, prod). Services fetch their config from it at startup (and can refresh at runtime).

Config is usually stored in a **Git repository**, so you get versioning, history, review and rollback for free.

---

## The problem it solves

```
Without Config Server
┌───────────────┐  ┌───────────────┐  ┌───────────────┐
│ order-service │  │ payment-svc   │  │ user-service  │
│ application-  │  │ application-  │  │ application-  │
│  dev.yml      │  │  dev.yml      │  │  dev.yml      │
│  prod.yml     │  │  prod.yml     │  │  prod.yml     │
└───────────────┘  └───────────────┘  └───────────────┘
 → change DB URL = rebuild + redeploy every service
 → secrets scattered in jars
 → no audit trail of who changed what
```

With Config Server:

```mermaid
flowchart LR
    GIT[(Git repo<br/>config-repo)] --> CS[Config Server :8888]
    VAULT[(Vault<br/>secrets)] -.-> CS
    CS -->|order-service / prod| O[order-service]
    CS -->|payment-service / prod| P[payment-service]
    CS -->|user-service / dev| U[user-service]
```

---

## How it works

```mermaid
sequenceDiagram
    autonumber
    participant App as order-service (Config Client)
    participant CS as Config Server
    participant G as Git repo

    App->>App: Start, read spring.application.name=order-service,<br/>profile=prod
    App->>CS: GET /order-service/prod/main
    CS->>G: git clone / pull (cached locally)
    G-->>CS: application.yml, application-prod.yml,<br/>order-service.yml, order-service-prod.yml
    CS-->>App: JSON property sources (ordered by priority)
    App->>App: Add to Environment → create beans
```

### URL format

```
/{application}/{profile}[/{label}]
/{application}-{profile}.yml
/{label}/{application}-{profile}.properties

application = spring.application.name   (order-service)
profile     = spring.profiles.active     (dev, prod)
label       = git branch / tag / commit  (main, v1.2)
```

### Which files are picked (priority high → low)

```
config-repo/
├── application.yml                 ← shared by ALL services (lowest)
├── application-prod.yml            ← shared, prod only
├── order-service.yml               ← order-service, all profiles
└── order-service-prod.yml          ← order-service, prod (HIGHEST)
```

More specific wins: `order-service-prod.yml` > `order-service.yml` > `application-prod.yml` > `application.yml`.

---

## Set up the Config Server

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-config-server</artifactId>
</dependency>
```

```java
@SpringBootApplication
@EnableConfigServer
public class ConfigServerApplication {
    public static void main(String[] args) {
        SpringApplication.run(ConfigServerApplication.class, args);
    }
}
```

```yaml
server:
  port: 8888

spring:
  application:
    name: config-server
  cloud:
    config:
      server:
        git:
          uri: https://github.com/myshop/config-repo
          default-label: main
          search-paths: '{application}'     # optional: one folder per service
          clone-on-start: true
          username: ${GIT_USER}
          password: ${GIT_TOKEN}
```

Test it: `curl http://localhost:8888/order-service/prod`

Other backends: `native` (local filesystem/classpath, good for dev), **Vault**, JDBC, Redis, AWS S3, AWS Secrets Manager / Parameter Store. Several can be combined with `composite`.

---

## Set up a client

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-config</artifactId>
</dependency>
```

```yaml
spring:
  application:
    name: order-service
  profiles:
    active: prod
  config:
    import: "optional:configserver:http://localhost:8888"
  cloud:
    config:
      fail-fast: true          # don't start if config server is down (remove 'optional:')
      retry:
        max-attempts: 6
```

> `bootstrap.yml` is the old way (Spring Cloud 2020 and earlier). Modern apps use `spring.config.import`.

**config-repo/order-service-prod.yml**
```yaml
order:
  max-items: 100
  discount-enabled: true
spring:
  datasource:
    url: jdbc:postgresql://prod-db:5432/orders
```

---

## Refreshing config at runtime

### Single instance: `/actuator/refresh`

```java
@RestController
@RefreshScope                    // bean is re-created on refresh
public class DiscountController {
    @Value("${order.discount-enabled}")
    private boolean discountEnabled;

    @GetMapping("/discount")
    public boolean discount() { return discountEnabled; }
}
```

`@ConfigurationProperties` beans are rebound automatically on refresh (no `@RefreshScope` needed).

```yaml
management.endpoints.web.exposure.include: refresh,health
```

```
1. git commit: discount-enabled: false
2. POST http://order-service:8080/actuator/refresh
3. Response: ["order.discount-enabled"]   → new value live, no restart
```

### Many instances: Spring Cloud Bus

Calling `/refresh` on 20 pods by hand doesn't scale. **Spring Cloud Bus** broadcasts the refresh through Kafka/RabbitMQ.

```mermaid
sequenceDiagram
    participant Dev as Developer
    participant G as Git (GitHub)
    participant CS as Config Server (+monitor)
    participant MQ as Kafka / RabbitMQ (Bus)
    participant A1 as order pod 1
    participant A2 as order pod 2
    participant A3 as payment pod

    Dev->>G: push config change
    G->>CS: webhook POST /monitor
    CS->>MQ: RefreshRemoteApplicationEvent
    MQ-->>A1: event
    MQ-->>A2: event
    MQ-->>A3: event
    A1->>CS: re-fetch config
    A2->>CS: re-fetch config
    A3->>CS: re-fetch config
    Note over A1,A3: @RefreshScope beans rebuilt
```

```xml
<!-- in clients and config server -->
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-bus-kafka</artifactId>   <!-- or -bus-amqp -->
</dependency>
<!-- in config server, for Git webhooks -->
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-config-monitor</artifactId>
</dependency>
```

Manual trigger: `POST /actuator/busrefresh` on any one instance.

---

## Encrypting secrets

Don't store plain passwords in Git.

```yaml
# config server
encrypt:
  key: ${ENCRYPT_KEY}        # symmetric; or use a keystore for RSA
```

```bash
curl http://localhost:8888/encrypt -d 'S3cr3tP@ss'
# → 682bc583f4641835fa2db009355293665d2647dade3375c0ee201de2a49f7bda
```

```yaml
# config-repo/order-service-prod.yml
spring:
  datasource:
    password: '{cipher}682bc583f4641835fa2db009355293665d2647dade3375c0ee201de2a49f7bda'
```

The server decrypts before sending to clients (or set `spring.cloud.config.server.encrypt.enabled=false` to let clients decrypt). For serious setups, use the **Vault backend**.

---

## High availability

```mermaid
flowchart LR
    A[Apps] --> LB[Load balancer / K8s Service<br/>or Eureka discovery]
    LB --> CS1[Config Server #1]
    LB --> CS2[Config Server #2]
    CS1 --> G[(Git)]
    CS2 --> G
```

- Run ≥ 2 instances; they're stateless (Git is the source of truth, local clone is a cache).
- Clients can find it via discovery: `spring.cloud.config.discovery.enabled=true` + `service-id: config-server`.
- `fail-fast` + `retry` on clients handle a brief outage at startup. Already-running apps keep their config if the server goes down.
- Secure the server with Spring Security (basic auth / OAuth2) – it serves secrets.

---

## Config Server vs alternatives

| Option | When to choose |
|---|---|
| **Spring Cloud Config Server** | Git-backed, works anywhere (VMs, Docker, K8s), audit trail, multi-env |
| **Kubernetes ConfigMaps** (Spring Cloud Kubernetes) | Already on K8s, want fewer moving parts |
| **Consul KV / Vault** | Already using HashiCorp stack, need dynamic secrets |
| **AWS Parameter Store / AppConfig** | AWS-native shops |

---

## Best practices & pitfalls

- Use **one repo**, folders per service, branches or labels per release.
- Keep **secrets out of plain Git** (`{cipher}` or Vault).
- Not everything can be refreshed: things like `server.port` or datasource pools created at startup need a restart.
- `@RefreshScope` creates a proxy – avoid putting it on beans that hold heavy state.
- Use `optional:configserver:` only if the app can truly run with local defaults.
- Protect `/actuator/refresh` and `/busrefresh` – they change running behaviour.

## Interview quick answers

- **How does a client know which config to fetch?** From `spring.application.name`, active profiles, and label → `/{app}/{profile}/{label}`.
- **How do you refresh without restart?** `@RefreshScope` + `/actuator/refresh`; for many instances, Spring Cloud Bus + `/busrefresh` or Git webhook to `/monitor`.
- **What happens if Config Server is down?** With `fail-fast`, the app won't start (after retries); running apps keep the config they already loaded.
