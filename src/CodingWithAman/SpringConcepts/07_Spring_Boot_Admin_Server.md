# Spring Boot Admin Server

## What it is

**Spring Boot Admin** (by codecentric, community project) is a **web UI dashboard** for managing and monitoring Spring Boot applications. It reads each app's **Actuator endpoints** and shows them in a friendly UI.

Think of it as *"a GUI on top of `/actuator`"* for all your services at once.

What you can see / do:
- Up/down status and health details of every instance
- JVM metrics: heap, threads, GC, CPU
- HTTP request metrics, Tomcat/datasource pools
- Environment & configuration properties
- **Change log levels at runtime** (no restart!)
- Thread dump, heap dump, HTTP traces
- Scheduled tasks, caches, Flyway/Liquibase migrations, beans, mappings
- Notifications on status change (Slack, Teams, email, PagerDuty…)

---

## Architecture

```mermaid
flowchart LR
    subgraph Admin["Spring Boot Admin Server :9090"]
        UI[Web UI]
        REG[Instance Registry]
        POLL[Status poller]
        NOTI[Notifiers]
    end
    O[order-service<br/>/actuator] -- register (client) --> REG
    P[payment-service<br/>/actuator] -- register (client) --> REG
    E[(Eureka / K8s<br/>Discovery)] -. or discover .-> REG
    POLL -- GET /actuator/health, /metrics ... --> O
    POLL --> P
    NOTI --> SL[Slack / Email / Teams]
    DEV[Developer / Ops] --> UI
```

There are **two ways** apps get registered:

| Approach | How |
|---|---|
| **Admin Client** | Each app adds `spring-boot-admin-starter-client` and POSTs itself to the Admin Server |
| **Discovery** | Admin Server reads Eureka/Consul/Kubernetes and finds apps automatically (no client lib needed) |

### Registration sequence (client mode)

```mermaid
sequenceDiagram
    participant A as order-service (SBA client)
    participant S as Admin Server
    participant U as Ops user

    A->>S: POST /instances {name, managementUrl, healthUrl, serviceUrl}
    S-->>A: 201 {id}
    loop every 10s (status-interval)
        S->>A: GET /actuator/health
        A-->>S: {status: UP}
    end
    U->>S: Open UI → order-service
    S->>A: proxy GET /actuator/metrics/jvm.memory.used
    A-->>S: metrics
    S-->>U: charts
    U->>S: set logger com.myshop = DEBUG
    S->>A: POST /actuator/loggers/com.myshop {configuredLevel: DEBUG}
```

---

## Set up the Admin Server

```xml
<dependency>
    <groupId>de.codecentric</groupId>
    <artifactId>spring-boot-admin-starter-server</artifactId>
    <version>${spring-boot-admin.version}</version>   <!-- match your Spring Boot major/minor -->
</dependency>
```

```java
@SpringBootApplication
@EnableAdminServer
public class AdminServerApplication {
    public static void main(String[] args) {
        SpringApplication.run(AdminServerApplication.class, args);
    }
}
```

```yaml
server:
  port: 9090
spring:
  application:
    name: admin-server
```

Open `http://localhost:9090`.

---

## Register an application (client)

```xml
<dependency>
    <groupId>de.codecentric</groupId>
    <artifactId>spring-boot-admin-starter-client</artifactId>
    <version>${spring-boot-admin.version}</version>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
```

```yaml
spring:
  application:
    name: order-service
  boot:
    admin:
      client:
        url: http://localhost:9090
        instance:
          prefer-ip: true          # useful in Docker/K8s

management:
  endpoints:
    web:
      exposure:
        include: "*"             # in prod, expose only what you need
  endpoint:
    health:
      show-details: always
  info:
    env.enabled: true
    git.mode: full               # with git-commit-id plugin → shows commit in UI

logging:
  file:
    name: logs/order-service.log # enables "Logfile" tab
```

### Or: discovery mode (no client in apps)

```xml
<!-- in admin-server only -->
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-netflix-eureka-client</artifactId>
</dependency>
```

The Admin Server will list every app registered in Eureka. On Kubernetes, use Spring Cloud Kubernetes discovery in the admin server.

---

## What the UI maps to

```
┌──────────────── Spring Boot Admin UI ────────────────┐
│ Applications                                          │
│  ● order-service   (3 instances)   UP                 │
│  ● payment-service (2 instances)   UP                 │
│  ● email-service   (1 instance)    DOWN ⚠             │
├───────────────────────────────────────────────────────┤
│ Instance view tab        → Actuator endpoint          │
│  Details / Health        → /actuator/health, /info    │
│  Metrics                 → /actuator/metrics          │
│  Environment             → /actuator/env              │
│  Loggers (change level)  → /actuator/loggers          │
│  Threads / Thread dump   → /actuator/threaddump       │
│  Heap dump               → /actuator/heapdump         │
│  Mappings                → /actuator/mappings         │
│  Caches                  → /actuator/caches           │
│  Logfile                 → /actuator/logfile          │
└───────────────────────────────────────────────────────┘
```

---

## Notifications

```yaml
spring:
  boot:
    admin:
      notify:
        slack:
          webhook-url: https://hooks.slack.com/services/XXX
          channel: prod-alerts
        mail:
          to: oncall@myshop.com
```

```mermaid
flowchart LR
    S[Status poller] -->|UP → DOWN| N[Notifier]
    N --> SL[Slack]
    N --> M[Email]
    N --> T[MS Teams]
```

Custom notifier: extend `AbstractEventNotifier` and override `doNotify(event, instance)`.

---

## Securing it (important!)

Actuator + Admin exposes heap dumps, env variables, and the ability to change log levels. **Secure both sides.**

```mermaid
flowchart LR
    U[Ops user] -- login --> S[Admin Server<br/>Spring Security form login]
    S -- basic auth creds from metadata --> A[App /actuator<br/>secured, ACTUATOR role]
    A -- registers with admin creds --> S
```

**Admin Server**
```java
@Configuration
public class AdminSecurity {
    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, AdminServerProperties admin) throws Exception {
        String ctx = admin.getContextPath();
        var success = new SavedRequestAwareAuthenticationSuccessHandler();
        success.setDefaultTargetUrl(ctx + "/");

        return http
            .authorizeHttpRequests(a -> a
                .requestMatchers(ctx + "/assets/**", ctx + "/login").permitAll()
                .anyRequest().authenticated())
            .formLogin(f -> f.loginPage(ctx + "/login").successHandler(success))
            .logout(l -> l.logoutUrl(ctx + "/logout"))
            .httpBasic(Customizer.withDefaults())            // for client registration
            .csrf(c -> c.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .ignoringRequestMatchers(ctx + "/instances", ctx + "/instances/*", ctx + "/actuator/**"))
            .build();
    }
}
```

**Client app**
```yaml
spring:
  boot:
    admin:
      client:
        url: http://admin-server:9090
        username: admin-user            # to register with Admin Server
        password: ${ADMIN_PASSWORD}
        instance:
          metadata:
            user.name: actuator-user    # Admin uses these to call this app's /actuator
            user.password: ${ACTUATOR_PASSWORD}
```

---

## Spring Boot Admin vs Prometheus + Grafana

| | Spring Boot Admin | Prometheus + Grafana |
|---|---|---|
| Focus | Operating Spring apps (actions + live view) | Long-term metrics, alerting, dashboards |
| History | Mostly current state | Stores time series |
| Actions | Change log level, dumps, refresh | None (read-only) |
| Non-Spring apps | No | Yes |
| Setup | Minutes | More work |

They complement each other: SBA for **ops actions & quick look**, Prometheus/Grafana for **monitoring & alerting**.

---

## Best practices & pitfalls

- Never expose `*` actuator endpoints publicly – put the management port behind the internal network (`management.server.port: 8081`).
- Use **discovery mode** in Kubernetes/Eureka setups to avoid adding the client everywhere.
- Keep Spring Boot Admin version aligned with your Spring Boot version.
- Set `prefer-ip: true` (or `service-base-url`) in containers, otherwise the admin may try to reach an unresolvable hostname.

## Interview quick answers

- **What does Spring Boot Admin use under the hood?** Spring Boot Actuator endpoints of each app.
- **Can it change log levels without restart?** Yes, via `/actuator/loggers`.
