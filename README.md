# StayScale

**StayScale** is a full-stack hotel discovery, dynamic pricing, high-concurrency reservation, event-driven fulfillment, and hybrid AI natural-language search platform built with **Spring Boot 4**, **PostgreSQL 16**, **Redis 7**, **Apache Kafka (KRaft)**, **Spring AI**, **Resilience4j**, and **Next.js 16**.

---

## System Architecture

```mermaid
flowchart TB
    Browser["Next.js 16 + React 19 UI (:3000)<br/>SearchDock · Filters · Map · Checkout · System Lab"]

    subgraph Core["Core Booking & Search API (:8080 · Spring Boot 4.0.10)"]
        Controller["REST Controllers & JWT Filter<br/>Auth · Search · Natural AI · Holds · Bookings · Lab"]
        RateLimit["TokenBucketRateLimiter<br/>(Atomic Redis Lua)"]
        SearchCache["SearchCacheService<br/>(Cache-Aside · 45-60s Jitter)"]
        Experiment["ExperimentService<br/>(Murmur3 50/50 A/B Ranking)"]
        Pricing["DynamicPricingEngine<br/>(Occupancy · Weekend · Early Bird)"]
        HoldEngine["RedisHoldService & BookingService<br/>(Ordered Locks + FOR UPDATE + Idempotency)"]
        Outbox["Transactional Outbox<br/>& Relay Scheduler (500ms)"]
        subgraph AI["Hybrid AI Search Pipeline"]
            IntentCache["AiIntentCacheService<br/>(Redis Date-Scoped Intent Cache)"]
            SpringAI["SpringAiChatClientParser<br/>(@Tool applyHotelSearchFilters + Resilience4j)"]
            Fallback["DeterministicFallbackParser<br/>(Regex / Date / Keyword Engine)"]
            Sanitizer["SearchFilterSanitizer<br/>(Bounds & Catalog Clamping)"]
        end
    end

    subgraph Infra["Infrastructure & External Models"]
        PG[("PostgreSQL 16 (:5433)<br/>Catalog · Daily Inventory · Bookings · Outbox")]
        Redis[("Redis 7 (:6379)<br/>Search Cache · Intent Cache · Locks · ZSET Holds · Lua Quotas")]
        Kafka[("Apache Kafka 3.9.2 KRaft (:9092)<br/>stayscale.booking.events & .dlt")]
        Ollama["Local Ollama GPU (:11434 · qwen2.5:3b)<br/>or Google Gemini Flash API"]
    end

    subgraph Worker["Async Worker Service (:8081 · Spring Boot 4.0.10)"]
        ReceiptGroup["stayscale-receipt-group<br/>Durable Receipts + 3x Backoff -> DLT"]
        CacheEvictGroup["stayscale-cache-evict-group<br/>City & Global Search Cache Eviction"]
        AnalyticsGroup["stayscale-analytics-group<br/>Real-Time Funnel & Conversion Metrics"]
    end

    Browser -->|HTTP / Bearer JWT| Controller
    Controller --> RateLimit
    Controller --> SearchCache
    Controller --> Experiment
    Controller --> Pricing
    Controller --> HoldEngine
    Controller --> AI

    IntentCache --> Sanitizer
    SpringAI -->|CB / 4s TimeLimiter| Ollama
    SpringAI -->|Timeout or Offline| Fallback
    Fallback --> Sanitizer
    Sanitizer -->|Validated Filter DTO| PG

    RateLimit --> Redis
    SearchCache --> Redis
    IntentCache --> Redis
    HoldEngine --> Redis
    HoldEngine --> PG
    HoldEngine -->|Same ACID Tx| Outbox

    Outbox -->|FOR UPDATE SKIP LOCKED| Kafka
    Kafka --> ReceiptGroup
    Kafka --> CacheEvictGroup
    Kafka --> AnalyticsGroup
    ReceiptGroup --> PG
    CacheEvictGroup --> Redis
    AnalyticsGroup --> Redis
```

---

## Key Engineering Highlights

### 1. Multi-Night Date-Partitioned Search & Inventory
- Daily room counts live in `room_inventory_by_date` (`CHECK (available_rooms >= 0 AND available_rooms <= total_rooms)`).
- [HotelSearchRepository](backend/core-service/src/main/java/com/stayscale/core/repository/HotelSearchRepository.java) queries available hotels using PostgreSQL covering indexes `(stay_date, available_rooms, room_type_id)` across all stayed nights (`HAVING COUNT(*) = total_nights`), partial city/score indexes, and `GIN`-indexed `JSONB` containment (`@>`) for property facilities.
- Sold-out room categories remain visible with explicit `Sold out` indicators on hotel detail pages without corrupting minimum bookable pricing on search cards.

### 2. Three-Layer Concurrency & Oversell Prevention
1. **Distributed Redis Locking & Hold Index ([RedisHoldService](backend/core-service/src/main/java/com/stayscale/core/service/RedisHoldService.java)):** Acquires per-`(roomTypeId, stayDate)` `SET NX PX 5000` locks in sorted date order (deadlock-safe), prunes abandoned expired holds atomically via Redis Sorted Sets (`ZREMRANGEBYSCORE`), issues 10-minute checkout hold tokens, and unlocks via atomic Lua compare-and-delete.
2. **Row-Level Pessimistic DB Locking ([BookingRepository](backend/core-service/src/main/java/com/stayscale/core/repository/BookingRepository.java)):** Confirms and cancels reservations inside ACID transactions locking `room_inventory_by_date` rows with `SELECT ... FOR UPDATE` in ascending `stay_date` order.
3. **Strict Request Idempotency ([IdempotencyService](backend/core-service/src/main/java/com/stayscale/core/service/IdempotencyService.java)):** Requires `Idempotency-Key` headers backed by SHA-256 request hashes — safely replaying responses (`X-Idempotency-Replayed: true`) on retries while returning RFC 7807 `422 Unprocessable Content` on mismatched payloads.

### 3. Composable Dynamic Pricing Strategy
[DynamicPricingEngine](backend/core-service/src/main/java/com/stayscale/core/pricing/DynamicPricingEngine.java) evaluates ordered `PricingRule` beans night-by-night across base rates (stored in integer paise minor units):
- `OccupancySurgeRule`: `+15%` above 75% occupancy, `+30%` above 90%
- `WeekendDemandRule`: `+12%` on Friday and Saturday nights
- `EarlyBirdDiscountRule`: `-10%` when booking more than 30 days ahead

### 4. Caching, Rate Limiting, A/B Ranking & Auth
- **Redis Search Cache-Aside ([SearchCacheService](backend/core-service/src/main/java/com/stayscale/core/cache/SearchCacheService.java)):** Randomized `45–60s` TTL jitter prevents thundering-herd expiration and degrades smoothly (`BYPASS`) if Redis is unreachable.
- **Token Bucket Rate Limiter ([TokenBucketRateLimiter](backend/core-service/src/main/java/com/stayscale/core/ratelimit/TokenBucketRateLimiter.java)):** Single-roundtrip atomic Redis Lua token buckets emitting `X-RateLimit-*` headers and `HTTP 429` + `Retry-After`.
- **Deterministic A/B Experiments ([ExperimentService](backend/core-service/src/main/java/com/stayscale/core/experiment/ExperimentService.java)):** Consistent 32-bit Murmur3 hashing (`CONTROL` price-first vs. `TREATMENT` composite deal score).
- **Stateless JWT Security ([SecurityConfig](backend/core-service/src/main/java/com/stayscale/core/security/SecurityConfig.java)):** Public browsing/search with strict Bearer JWT & ownership checks on holds, checkout, and booking history.

### 5. Transactional Outbox & Multi-Group Kafka Worker
- Bookings persist domain events (`BOOKING_CONFIRMED`, `BOOKING_CANCELLED`) inside `outbox_events` in the same DB transaction as inventory mutation ([OutboxRelayScheduler](backend/core-service/src/main/java/com/stayscale/core/outbox/OutboxRelayScheduler.java) relays using `FOR UPDATE SKIP LOCKED` keyed by `hotel_id`).
- Separate Spring Boot [worker-service](backend/worker-service) (`:8081`) processes `stayscale.booking.events` across three independent consumer groups guarded by `(event_id, consumer_group)` idempotency:
  1. `stayscale-receipt-group`: writes `booking_receipts` with exponential retry backoff (`1s -> 4s -> 16s`) into `.dlt` (`dlt_events`).
  2. `stayscale-cache-evict-group`: invalidates affected city and global search cache keys in Redis on mutations.
  3. `stayscale-analytics-group`: aggregates live funnel metrics in Redis.

### 6. Hybrid Natural-Language AI Search
`POST /api/v1/hotels/search/natural` converts everyday travel queries into safe, typed [ParsedSearchFilters](backend/core-service/src/main/java/com/stayscale/core/dto/ai/ParsedSearchFilters.java) (LLMs never generate SQL):
1. **Tier 1 — Redis Intent Cache ([AiIntentCacheService](backend/core-service/src/main/java/com/stayscale/core/ai/AiIntentCacheService.java)):** Caches validated LLM filter parses under date-scoped keys (`stayscale:ai:intent:{yyyy-MM-dd}:{sha256}`).
2. **Tier 2 — Spring AI `@Tool` Execution ([SpringAiChatClientParser](backend/core-service/src/main/java/com/stayscale/core/ai/SpringAiChatClientParser.java) & [StayScaleSearchTools](backend/core-service/src/main/java/com/stayscale/core/ai/StayScaleSearchTools.java)):** Invokes `@Tool(name = "applyHotelSearchFilters", returnDirect = true)` via **Ollama (`qwen2.5:3b`)** locally or **Google Gemini (`gemini-2.5-flash`)**, guarded by Resilience4j `TimeLimiter` (`4s`) and `CircuitBreaker`.
3. **Tier 3 — Deterministic Fallback ([DeterministicFallbackParser](backend/core-service/src/main/java/com/stayscale/core/ai/DeterministicFallbackParser.java)):** Regex/keyword/date parser activated seamlessly whenever the LLM is offline, slow, or tripped (`degradedMode: true`), validated through [SearchFilterSanitizer](backend/core-service/src/main/java/com/stayscale/core/ai/SearchFilterSanitizer.java).

---

## Tech Stack

| Layer | Technology |
| --- | --- |
| **Frontend** | Next.js `16.4.6` (App Router, Turbopack), React `19.3.0`, TypeScript, Tailwind CSS `4.3.3` |
| **Core Backend & Worker** | Java `21`, Spring Boot `4.0.10`, Spring Security, NamedParameterJdbcTemplate, Flyway |
| **AI & Resilience** | Spring AI `2.0.3` (Ollama + Google GenAI), Resilience4j `2.3.0` (`CircuitBreaker`, `TimeLimiter`) |
| **Data & Messaging** | PostgreSQL `16`, Redis `7`, Apache Kafka `3.9.2` (KRaft mode) |

---

## Repository Structure

```text
StayScale/
├── docker-compose.yml              # Postgres 16 (:5433), Redis 7 (:6379), Kafka KRaft (:9092)
├── .env.example                    # Environment variable template
├── backend/
│   ├── core-service/               # Main REST API (:8080) & Flyway migrations (V1–V4)
│   └── worker-service/             # Kafka consumer groups & DLT handler (:8081)
└── frontend/                       # Minimalist Next.js web app & System Lab Drawer (:3000)
```

---

## Key API Endpoints

| Area | Endpoint | Purpose |
| --- | --- | --- |
| **Auth** | `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `GET /api/v1/auth/me`, `/demo-accounts` | Traveler registration, JWT login, & demo A/B accounts |
| **Catalog & Search** | `GET /api/v1/hotels/cities`, `/search`, `/{id}` | Destination summaries, filtered search, & room-level quotes |
| **Hybrid AI Search** | `POST /api/v1/hotels/search/natural` | 3-tier NL query extraction + live indexed hotel search |
| **Holds & Bookings** | `POST /api/v1/holds`, `GET /api/v1/holds/{holdId}`, `POST /api/v1/bookings/confirm`, `/{id}/cancel`, `GET /api/v1/bookings` | 10-min checkout holds, atomic confirm/cancel, & history |
| **Telemetry & Worker** | `GET /api/v1/lab/overview`, `/events`, `POST /api/v1/lab/cache/flush`, `/ai/cache/flush`, `/outbox/poison`, `GET /api/v1/worker/status` | Live cache, rate limiter, A/B funnel, Kafka/DLT & AI diagnostics |

---

## Running Locally (Windows PowerShell)

### 1. Start Infrastructure (`PostgreSQL`, `Redis`, `Kafka`)
```powershell
docker compose up -d
docker ps --format "table {{.Names}}\t{{.Status}}\t{{.Ports}}"
```

### 2. Enable AI Inference (Choose Local Ollama or Cloud Gemini)
```powershell
# Option A — Local GPU inference with Ollama (default AI_PROVIDER=ollama)
ollama pull qwen2.5:3b
ollama run qwen2.5:3b "Reply OK"

# Option B — Cloud Google Gemini Flash API
$env:AI_PROVIDER="gemini"
$env:SPRING_AI_CHAT_MODEL="google-genai"
$env:GEMINI_API_KEY="your-api-key"
```
*(If neither is active, StayScale automatically falls back to deterministic natural-language parsing without crashing.)*

### 3. Start Backend Services & Frontend
```powershell
# Terminal 1 — Core API (:8080)
cd backend\core-service
.\mvnw.cmd spring-boot:run

# Terminal 2 — Async Worker (:8081)
cd backend\worker-service
.\mvnw.cmd spring-boot:run

# Terminal 3 — Next.js Frontend (:3000)
cd frontend
npm run dev
```

Open **http://localhost:3000** in your browser. Demo accounts (password `stayscale123`) are pre-seeded on startup:
- `ayush@stayscale.dev` (`CONTROL` cohort)
- `priya@stayscale.dev` (`TREATMENT` cohort)

---

## Verification Commands

```powershell
# Core API test suite (requires Postgres/Redis/Kafka running)
cd backend\core-service
.\mvnw.cmd -B test

# Async worker tests
cd ..\worker-service
.\mvnw.cmd -B test

# Frontend lint & production build
cd ..\..\frontend
npm run lint
npm run build
```
