# URL Shortener Microservices

A production-grade, backend-only URL shortener built with **Java 21**, **Spring Boot 3.5**, **Spring Cloud Gateway**, **PostgreSQL** (database per service), **Redis**, **Apache Kafka (KRaft)**, **Resilience4j**, **ShedLock**, **Prometheus**, **Grafana**, and **Caddy**.

## Architecture

```mermaid
flowchart LR
    Client["Client / Browser / k6"] -->|"HTTPS (Prod)"| Caddy["Caddy Reverse Proxy (:80/:443)"]
    Caddy --> GW["api-gateway (:8080)<br/>JWT, Rate Limit, Swagger UI"]
    Client -->|"HTTP (Local)"| GW

    GW -->|"Rate Limit"| Redis["Redis 7"]
    GW -->|"/api/v1/auth/**"| Auth["auth-service (:8081)"]
    GW -->|"/api/v1/urls/** & /{code}"| Url["url-service (:8082)"]
    GW -->|"/api/v1/urls/{code}/stats"| Analytics["analytics-service (:8083)"]

    Auth --> AuthDB[("Postgres: auth_db")]
    Url --> UrlDB[("Postgres: url_db")]
    Url <-->|"Cache-Aside + CB"| Redis
    Url -.->|"Async click-events"| Kafka["Kafka (KRaft)"]
    Kafka -->|"Idempotent Consumer"| Analytics
    Kafka -.->|"Poison messages"| DLT["click-events.DLT"]
    Analytics --> AnalyticsDB[("Postgres: analytics_db")]
    Analytics -->|"Internal owner check"| Url

    Prom["Prometheus"] -->|"Scrape /actuator/prometheus"| GW
    Prom --> Auth
    Prom --> Url
    Prom --> Analytics
    Grafana["Grafana"] --> Prom
```

### Services

| Service | Port | Responsibility |
|---|---|---|
| `api-gateway` | `8080` (mgmt `8089` internal) | Single public entry point, JWT validation (`X-User-Id`), Redis per-IP rate limiting, correlation IDs (`X-Request-Id`), aggregated Swagger UI |
| `auth-service` | `8081` | User registration, BCrypt login, JWT access tokens (15m) & refresh tokens (7d) |
| `url-service` | `8082` | Range-allocated + Feistel-scrambled Base62 short codes, SSRF-safe URL validation, Redis cache-aside + negative caching + circuit breaker, async Kafka click publisher, ShedLock expiry cleanup |
| `analytics-service` | `8083` | Idempotent Kafka consumer (`event_id` dedupe), DLT handling (`click-events.DLT`), daily upserts, owner-only stats API |

---

## Quickstart

```bash
cp .env.example .env
# Edit .env with strong random values for production (defaults work out of the box for local dev)
docker compose up --build
```

- **Base URL:** `http://localhost:8080`
- **Aggregated Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **OpenAPI export:** [docs/openapi.json](docs/openapi.json)
- **Architecture decisions:** [docs/DECISIONS.md](docs/DECISIONS.md)
- **Grafana (local dev override):** `http://localhost:3000` (credentials from `.env`)
- **Prometheus (local dev override):** `http://localhost:9090`

> Note: `docker-compose.yml` only exposes `api-gateway:8080`. Local development automatically merges `docker-compose.override.yml`, which binds Postgres (`5432`), Redis (`6379`), Kafka (`9092`), Prometheus (`9090`), and Grafana (`3000`) to `127.0.0.1`. Run `docker compose -f docker-compose.yml up --build` for strict single-port exposure.

### Seeded Demo User (`demo` profile, enabled by default in Compose)

- **Email:** `demo@urlshortener.local`
- **Password:** `DemoPass123!`
- **Seeded short links:** `/spring`, `/boot-docs`, `/java-docs`

---

## Sample `curl` Commands (End-to-End)

### 1. Register

```bash
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"dev@example.com","password":"StrongPassword1!"}'
```

### 2. Login and capture JWT access token

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"dev@example.com","password":"StrongPassword1!"}' \
  | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')
echo "$TOKEN"
```

### 3. Refresh token (optional)

```bash
curl -s -X POST http://localhost:8080/api/v1/auth/refresh \
  -H "Content-Type: application/json" \
  -d '{"refreshToken":"<YOUR_REFRESH_TOKEN>"}'
```

### 4. Create a short URL (authenticated)

```bash
CODE=$(curl -s -X POST http://localhost:8080/api/v1/urls \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"longUrl":"https://spring.io/projects/spring-boot"}' \
  | sed -n 's/.*"shortCode":"\([^"]*\)".*/\1/p')
echo "Created shortCode=$CODE"
```

Anonymous creation is also supported (with stricter rate limits):

```bash
curl -s -X POST http://localhost:8080/api/v1/urls \
  -H "Content-Type: application/json" \
  -d '{"longUrl":"https://example.com","customAlias":"my-link"}'
```

### 5. Follow the redirect (`302 Found`)

```bash
curl -i "http://localhost:8080/$CODE"
```

### 6. List your short URLs (paginated, owner only)

```bash
curl -s "http://localhost:8080/api/v1/urls?page=0&size=20" \
  -H "Authorization: Bearer $TOKEN"
```

### 7. View click analytics (owner only)

Wait ~1–2 seconds after clicking for Kafka ingestion, then:

```bash
curl -s "http://localhost:8080/api/v1/urls/$CODE/stats" \
  -H "Authorization: Bearer $TOKEN"
```

### 8. Soft delete a short URL (owner only)

```bash
curl -i -X DELETE "http://localhost:8080/api/v1/urls/$CODE" \
  -H "Authorization: Bearer $TOKEN"
```

Subsequent requests to `GET /$CODE` immediately return `410 Gone`.

---

## Running Tests

### Unit tests

```bash
mvn test
```

### Unit + Testcontainers integration tests (requires running Docker daemon)

```bash
mvn verify -Pit
```

The Testcontainers suite verifies:
- Create → redirect cache miss → Redis cache hit
- Unknown code negative caching (`404`) and expired/deleted (`410`)
- Duplicate custom alias conflict (`409`)
- Soft delete invalidates Redis cache
- Concurrent ID range allocation across two `RangeBase62Generator` instances produces zero duplicates
- Kafka click event ingestion, idempotent deduplication on `event_id`, poison message routing to `click-events.DLT`, and stats API aggregation
- Gateway JWT enforcement (`401`) and Redis-backed rate limiting (`429`)

---

## Load Testing with k6

1. Raise redirect rate limits in `.env` so the benchmark measures service latency rather than the per-IP limiter:
   ```dotenv
   RL_REDIRECT_REPLENISH=5000
   RL_REDIRECT_BURST=10000
   ```
   Restart `api-gateway`: `docker compose up -d api-gateway`.
2. Run k6:
   ```bash
   k6 run load-tests/redirect.js
   ```
3. **Reading results:**
   - `http_req_duration` / `redirect_latency_ms` must satisfy `p(95)<50` ms at 500 virtual users.
   - `redirect_failures` / `http_req_failed` must remain `< 0.01` (1%).
   - Watch the Grafana dashboard (`URL Shortener - Overview`) during the run to verify Redis cache hit ratio (>99%), steady Kafka consumer lag, and zero 5xx responses.

---

## Deployment Guide (Single VM + Compose + Caddy)

1. Provision a Linux VM (e.g., 2–4 vCPU, 8 GB RAM) with Docker & Docker Compose v2 and point your domain's DNS `A` record to the VM's public IP.
2. Open only ports `80/tcp`, `443/tcp`, `443/udp`, and SSH (`22/tcp`).
3. Clone the repository to `/opt/url-shortener` and configure `.env`:
   ```bash
   cp .env.example .env
   # Set DOMAIN=sho.rt, SHORT_BASE_URL=https://sho.rt, strong random secrets (openssl rand -base64 32)
   ```
4. Launch the production stack (adds Caddy with automatic Let's Encrypt HTTPS, removes direct port `8080` exposure, enables `prod` profile and JSON structured logs, and blocks `/actuator/*` and `/internal/*`):
   ```bash
   docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build
   ```
5. Enable the optional SSH deploy job in GitHub Actions by setting repository variable `DEPLOY_ENABLED=true` and secrets `DEPLOY_HOST`, `DEPLOY_USER`, and `DEPLOY_SSH_KEY`.

---

## Capacity Estimates (5-Year Horizon)

### Assumptions
- **Write rate:** `40 writes/s` sustained (~`3.46M` new URLs/day)
- **Read-to-write ratio:** `100:1` → **`4,000 reads/s`** sustained (~`346M` redirects/day)
- **Peak multiplier:** `3x` → `120 writes/s`, `12,000 reads/s`
- **Average `urls` row size (incl. indexes):** ~`500 bytes` (short code, long URL, timestamps, UUID, B-tree indexes)
- **Average `click_events` row size (incl. indexes):** ~`450 bytes` (UUID `event_id`, code, timestamp, 64-byte SHA-256 IP hash, UA, referrer)
- **5 years:** `5 * 365 * 86,400 = 157,680,000 seconds`

### Storage Breakdown
| Dataset | Calculation | 5-Year Estimate |
|---|---|---|
| Total new URLs | `40/s × 157.68M s` | **~6.31 billion URLs** |
| `urls` table + indexes | `6.31B × 500 B` | **~3.15 TB** |
| Keyspace headroom (`2^36` Feistel) | `68.7B / 6.31B` | **~10.9x** (6–7 char Base62 codes) |
| Daily click events (if retained) | `4,000/s × 86,400 s × 450 B` | **~155 GB/day** (partition by month & archive raw events >30–90d to object storage) |
| `daily_stats` (hot aggregates) | Tiny fraction of raw clicks | **~50–150 GB** over 5 years |

### Cache Sizing (80/20 Rule)
- Assuming 20% of daily active URLs drive 80% of traffic (`~3.46M × 0.2 ≈ 700k` hot keys/day):
- `700k × ~250 B` (key + URL + Redis overhead) ≈ **~175 MB**; a `1–2 GB` Redis instance easily holds the active working set with comfortable headroom for rate-limit buckets and negative cache entries.
