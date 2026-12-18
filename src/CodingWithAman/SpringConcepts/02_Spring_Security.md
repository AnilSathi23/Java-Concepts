# Spring Security

## What it is

Spring Security is the framework that handles **authentication** (*who are you?*) and **authorization** (*what are you allowed to do?*) in Spring applications. It also protects against common attacks: CSRF, session fixation, clickjacking, and adds secure headers.

| Term | Question it answers | Example |
|---|---|---|
| **Authentication** | Who are you? | Username/password, JWT, OAuth2 login |
| **Authorization** | Can you do this? | Only `ADMIN` can call `DELETE /users/{id}` |
| **Principal** | The logged-in identity | `anil@example.com` |
| **GrantedAuthority** | A permission or role | `ROLE_ADMIN`, `SCOPE_orders.read` |

Add one dependency and **everything is secured by default** (a generated password is printed at startup):

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-security</artifactId>
</dependency>
```

---

## Big picture: it's all Servlet filters

Spring Security sits **in front of your controllers** as a chain of servlet filters.

```mermaid
flowchart LR
    C[HTTP Request] --> T[Tomcat Filter Chain]
    T --> D[DelegatingFilterProxy]
    D --> FCP[FilterChainProxy<br/>springSecurityFilterChain]
    FCP --> SFC1{{SecurityFilterChain #1<br/>/api/**}}
    FCP --> SFC2{{SecurityFilterChain #2<br/>everything else}}
    SFC1 --> DS[DispatcherServlet] --> CTRL[Your @RestController]
```

- **DelegatingFilterProxy** – a standard servlet filter that hands off to a Spring bean.
- **FilterChainProxy** – picks the first `SecurityFilterChain` whose matcher fits the request.
- **SecurityFilterChain** – an ordered list of security filters you configure.

### Important filters (in order)

```
Request
  │
  ▼
┌─────────────────────────────────────────────┐
│ SecurityContextHolderFilter  (load context) │
│ HeaderWriterFilter           (secure hdrs)  │
│ CorsFilter                                   │
│ CsrfFilter                                   │
│ LogoutFilter                                 │
│ UsernamePasswordAuthenticationFilter (form)  │
│ BearerTokenAuthenticationFilter      (JWT)   │
│ BasicAuthenticationFilter                    │
│ ExceptionTranslationFilter  (401 / 403)      │
│ AuthorizationFilter         (access rules)   │
└─────────────────────────────────────────────┘
  │
  ▼
Controller
```

---

## Authentication architecture

```mermaid
flowchart TD
    F[Auth Filter<br/>e.g. UsernamePasswordAuthenticationFilter] -->|unauthenticated Authentication| AM[AuthenticationManager<br/>ProviderManager]
    AM --> P1[DaoAuthenticationProvider]
    AM --> P2[JwtAuthenticationProvider]
    AM --> P3[Custom Provider]
    P1 --> UDS[UserDetailsService<br/>loadUserByUsername]
    UDS --> DB[(Users DB)]
    P1 --> PE[PasswordEncoder<br/>BCrypt]
    P1 -->|authenticated Authentication| AM
    AM -->|success| SCH[SecurityContextHolder<br/>stores Authentication]
    AM -->|failure| EX[AuthenticationException → 401]
```

### Step by step (form / basic login)

```mermaid
sequenceDiagram
    autonumber
    participant U as User
    participant F as Auth Filter
    participant AM as AuthenticationManager
    participant DAP as DaoAuthenticationProvider
    participant UDS as UserDetailsService
    participant PE as PasswordEncoder
    participant SC as SecurityContextHolder

    U->>F: POST /login (user, pass)
    F->>AM: authenticate(UsernamePasswordAuthenticationToken)
    AM->>DAP: authenticate(token)
    DAP->>UDS: loadUserByUsername("anil")
    UDS-->>DAP: UserDetails (hashed password, roles)
    DAP->>PE: matches(raw, hashed)?
    PE-->>DAP: true
    DAP-->>AM: Authenticated token (with authorities)
    AM-->>F: Authentication
    F->>SC: setAuthentication(auth)
    F-->>U: 200 / redirect / session cookie
```

Key interfaces:

| Interface | Role |
|---|---|
| `Authentication` | Holds principal, credentials, authorities, `isAuthenticated()` |
| `AuthenticationManager` | Entry point: `authenticate(Authentication)` |
| `AuthenticationProvider` | One strategy (DB, LDAP, JWT…) |
| `UserDetailsService` | Loads a user by username |
| `PasswordEncoder` | Hashes and verifies passwords (use **BCrypt** / Argon2) |
| `SecurityContextHolder` | Thread-local holder of the current `Authentication` |

---

## Modern configuration (Spring Security 6/7)

`WebSecurityConfigurerAdapter` is **removed**. You declare a `SecurityFilterChain` bean using the lambda DSL.

```java
@Configuration
@EnableWebSecurity
@EnableMethodSecurity            // enables @PreAuthorize etc.
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())                  // OK for stateless REST APIs
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/auth/**", "/actuator/health").permitAll()
                .requestMatchers(HttpMethod.GET, "/products/**").hasAnyRole("USER", "ADMIN")
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .anyRequest().authenticated())
            .httpBasic(Customizer.withDefaults());
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder(); // {bcrypt}...
    }
}
```

### Loading users from the database

```java
@Service
@RequiredArgsConstructor
public class DbUserDetailsService implements UserDetailsService {

    private final UserRepository repo;

    @Override
    public UserDetails loadUserByUsername(String username) {
        AppUser u = repo.findByEmail(username)
            .orElseThrow(() -> new UsernameNotFoundException(username));
        return User.withUsername(u.getEmail())
            .password(u.getPasswordHash())
            .roles(u.getRoles().toArray(String[]::new))   // adds ROLE_ prefix
            .build();
    }
}
```

---

## Authorization

### URL-based (in the filter chain)
Shown above with `authorizeHttpRequests`. Rules are checked **top to bottom; first match wins**, so put specific rules first and `anyRequest()` last.

### Method-based

```java
@Service
public class OrderService {

    @PreAuthorize("hasRole('ADMIN')")
    public void deleteOrder(Long id) { ... }

    @PreAuthorize("#userId == authentication.name or hasRole('ADMIN')")
    public List<Order> ordersOf(String userId) { ... }

    @PostAuthorize("returnObject.owner == authentication.name")
    public Order get(Long id) { ... }
}
```

### Role vs Authority
- `hasRole("ADMIN")` checks for authority `ROLE_ADMIN`.
- `hasAuthority("orders:write")` checks the exact string.
- JWT scopes become `SCOPE_xxx` authorities by default.

---

## 401 vs 403

```mermaid
flowchart TD
    R[Request] --> A{Authenticated?}
    A -- No --> E401[AuthenticationEntryPoint<br/>401 Unauthorized]
    A -- Yes --> B{Has permission?}
    B -- No --> E403[AccessDeniedHandler<br/>403 Forbidden]
    B -- Yes --> OK[Controller runs]
```

`ExceptionTranslationFilter` turns `AuthenticationException` into **401** and `AccessDeniedException` into **403**.

---

## Session-based vs Token-based (JWT)

| | Session (stateful) | JWT (stateless) |
|---|---|---|
| Where state lives | Server (HttpSession, Redis) | In the token itself |
| Client sends | `JSESSIONID` cookie | `Authorization: Bearer <jwt>` |
| Scaling | Needs sticky sessions or shared store | Any instance can verify |
| Logout / revoke | Easy (invalidate session) | Hard (short expiry + refresh tokens / denylist) |
| CSRF needed? | Yes (cookies auto-sent) | No (if not stored in cookies) |
| Best for | Server-rendered web apps | REST APIs, microservices, mobile |

### JWT flow with an OAuth2 Resource Server (recommended)

Don't hand-roll JWT parsing filters. Let an Identity Provider (Keycloak, Okta, Auth0, Spring Authorization Server) issue tokens and make your service a **Resource Server**.

```mermaid
sequenceDiagram
    autonumber
    participant C as Client (SPA / Mobile)
    participant AS as Authorization Server
    participant RS as Your API (Resource Server)

    C->>AS: Login (Authorization Code + PKCE)
    AS-->>C: access_token (JWT) + refresh_token
    C->>RS: GET /orders  Authorization: Bearer eyJ...
    RS->>AS: (once, cached) GET /.well-known/jwks.json
    RS->>RS: Verify signature, exp, iss, aud → authorities
    RS-->>C: 200 OK
    Note over C,AS: When token expires → use refresh_token to get a new one
```

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-oauth2-resource-server</artifactId>
</dependency>
```

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: https://auth.myshop.com/realms/shop
```

```java
http
  .authorizeHttpRequests(a -> a
      .requestMatchers("/orders/**").hasAuthority("SCOPE_orders.read")
      .anyRequest().authenticated())
  .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()));
```

### JWT structure

```
eyJhbGciOiJSUzI1NiJ9 . eyJzdWIiOiJhbmlsIiwicm9sZXMiOlsiVVNFUiJdLCJleHAiOjE3...} . SflKxwRJSMeKKF2QT4fwpM...
└────── Header ─────┘   └──────────────────── Payload (claims) ─────────────────┘   └──── Signature ────┘
   alg, kid                  sub, iss, aud, exp, iat, scope/roles                 sign(header.payload, key)
```

Payload is **Base64, not encrypted** – never put secrets in it.

---

## CSRF in one picture

```mermaid
sequenceDiagram
    participant V as Victim's Browser (logged in to bank.com)
    participant E as evil.com
    participant B as bank.com

    V->>E: Visits evil page
    E-->>V: Hidden form POST bank.com/transfer
    V->>B: POST /transfer (browser auto-sends session cookie!)
    Note over B: Without CSRF token → transfer happens ❌<br/>With CSRF token → 403 ✅
```

Keep CSRF **enabled** for cookie/session apps; disable it only for pure stateless token APIs.

---

## CORS

```java
http.cors(Customizer.withDefaults());

@Bean
CorsConfigurationSource corsConfigurationSource() {
    var cfg = new CorsConfiguration();
    cfg.setAllowedOrigins(List.of("https://app.myshop.com"));
    cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
    cfg.setAllowedHeaders(List.of("Authorization", "Content-Type"));
    var src = new UrlBasedCorsConfigurationSource();
    src.registerCorsConfiguration("/**", cfg);
    return src;
}
```

---

## Getting the current user

```java
@GetMapping("/me")
public String me(@AuthenticationPrincipal Jwt jwt) {      // or UserDetails
    return jwt.getSubject();
}

// anywhere
Authentication auth = SecurityContextHolder.getContext().getAuthentication();
```

`SecurityContextHolder` is thread-local – with `@Async` or custom executors, wrap with `DelegatingSecurityContextExecutor`.

---

## Multiple filter chains

```java
@Bean @Order(1)
SecurityFilterChain api(HttpSecurity http) throws Exception {
    return http.securityMatcher("/api/**")
        .authorizeHttpRequests(a -> a.anyRequest().authenticated())
        .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()))
        .build();
}

@Bean @Order(2)
SecurityFilterChain web(HttpSecurity http) throws Exception {
    return http
        .authorizeHttpRequests(a -> a.anyRequest().authenticated())
        .formLogin(Customizer.withDefaults())
        .build();
}
```

---

## Best practices & pitfalls

- Hash passwords with **BCrypt/Argon2**, never MD5/SHA-1/plain text.
- Prefer **OAuth2 Resource Server** over custom JWT filters.
- Keep access tokens **short-lived** (5–15 min); use refresh tokens.
- Order matters in `authorizeHttpRequests` – `anyRequest()` must be last.
- Don't disable CSRF for session-based apps "because it's annoying".
- Return generic login errors ("invalid credentials") – don't reveal whether the user exists.
- Use HTTPS everywhere; set `Secure`, `HttpOnly`, `SameSite` on cookies.

## Interview quick answers

- **How does Spring Security work internally?** Servlet filter chain → `FilterChainProxy` → `SecurityFilterChain` → auth filters call `AuthenticationManager` → providers → `SecurityContextHolder`; `AuthorizationFilter` checks access.
- **Where is the logged-in user stored?** `SecurityContextHolder` (thread-local), persisted between requests by `SecurityContextRepository` (session) or rebuilt from the token each request (stateless).
- **What replaced `WebSecurityConfigurerAdapter`?** A `SecurityFilterChain` `@Bean`.
