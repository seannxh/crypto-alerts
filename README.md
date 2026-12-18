# Crypto Alerts

[![CI](https://github.com/seannxh/crypto-alerts/actions/workflows/ci.yml/badge.svg)](https://github.com/seannxh/crypto-alerts/actions/workflows/ci.yml)

A small service that watches cryptocurrency prices and tells you when a coin
crosses a price you picked, for example "Bitcoin above $100,000".

Built with Kotlin and Spring Boot. It is developed in small pull requests, and
each one adds one idea.

## How it works

1. **Alert rules.** You save a rule: a coin, a direction (above or below) and a
   target price.
2. **Price watcher.** On a schedule, it fetches current prices for the coins
   that have active rules.
3. **Checker.** It compares each new price with the rules. When a rule matches,
   it marks the rule as triggered once and sends a notification.

## Roadmap

- [x] Project skeleton
- [x] Alert rules REST API
- [x] Price watcher and alert checking
- [x] Docker and CI
- [x] Redis price cache
- [x] Idempotency keys, so a retried request can't create a duplicate alert
- [x] Login with Redis sessions and cookies, and per-user alerts

**Next up**

- [ ] Rate limiting with a token bucket in Redis, including login and register
- [ ] PostgreSQL storage, so several copies of the app share the same alerts and accounts. It also closes the small idempotency gap.
- [ ] Alert history: what fired, when, and at what price
- [ ] Real notifications to phones through Telegram, email or push. Alerts only reach the log today.

**Product**

- [ ] Meme coin mode: a `market` field on each alert (major or meme), prices from a DEX data source such as DexScreener, and safety warnings for low liquidity or a few wallets holding most of the supply
- [ ] Sign in with X for the meme coin mode
- [ ] Keyword and account alerts from X. The X API is paid, so check the pricing before building on it.
- [ ] Plain-English alerts and news explanations (AI)
- [ ] Web app in its own repository (`crypto-alerts-web`, React), with a live dashboard

**Production readiness**

- [ ] Load balancing with Nginx
- [ ] Kubernetes manifests
- [x] Monitoring with metrics (Prometheus), so a broken price fetch gets noticed. Grafana dashboards are still to do.
- [ ] Secrets handling: keys for X and AI services stay out of the repository and are loaded from the environment or a secrets manager
- [ ] A "not financial advice" disclaimer before this is ever offered to real users

## Run it

Requires Java 25. The Gradle wrapper downloads everything else.

```
./gradlew bootRun
```

## Run it in Docker

```
docker build -t crypto-alerts .
docker run -p 8080:8080 crypto-alerts
```

The image is built in two stages: a full JDK builds the jar, then only the jar and a
small JRE are copied into the final image, which runs as a non-root user.

## Run it with Redis

```
docker compose up --build
```

This starts the app and Redis together. Prices are cached in Redis for 30 seconds
(`alerts.price-cache.ttl-seconds`). The first copy of the app to need a price fetches
it from CoinGecko and saves it, and any other copy reads it from Redis until it expires.

Redis is only an optimisation for prices. If it is down, the app logs a warning and asks CoinGecko
directly. Login sessions and idempotency keys do need it, see below.

## Login and accounts

Login uses a server-side session, not a token. The server keeps the session in Redis, and the
browser holds only a random id in a cookie.

| Endpoint | What it does |
| --- | --- |
| `GET /api/auth/csrf` | Call this first. It sets the `XSRF-TOKEN` cookie (see below). |
| `POST /api/auth/register` | Creates an account from an email and a password (8 to 64 characters). |
| `POST /api/auth/login` | Checks the password and starts a session. The answer sets the `SESSION` cookie. |
| `GET /api/auth/me` | Says who is logged in. A web app calls this on load. |
| `POST /api/auth/logout` | Deletes the session, so the cookie stops working at once. |
| everything under `/api/alerts` and `/api/prices` | Needs a logged-in session. |

How it works:

- **The cookie.** `SESSION` is `HttpOnly` (page scripts can't read it, so an injected script
  can't steal it), `SameSite=Lax` (other websites can't send it along with their own requests)
  and `Secure` (only sent over HTTPS). For plain http on your own machine, set
  `SESSION_COOKIE_SECURE=false`.
- **CSRF protection.** Browsers send cookies by themselves, so another website could make a
  logged-in user's browser send a request. Every request that changes something must also carry
  the `X-XSRF-TOKEN` header, copied from the `XSRF-TOKEN` cookie. Only our own pages can do that.
  A request without it gets `403`.
- **Instant logout.** Logging out deletes the session from Redis, so a stolen cookie is useless
  from that moment. This is the main benefit over signed tokens, which can't be taken back
  before they expire.
- **Session fixation.** Login always starts a brand new session id, so an id planted in the
  browser beforehand opens nothing.
- **Passwords** are stored only as BCrypt hashes. A wrong password and an unknown email get the
  same `401` answer, and the same amount of work, so neither the message nor the timing says
  which emails have accounts.
- **Ownership.** Every alert belongs to the user who made it. Another user's alert looks exactly
  like one that doesn't exist, so asking for it gets a `404`. Each user can have at most 25
  active alerts, because every one adds a coin to the price request.

The cost of sessions: every request looks the session up in Redis, and **while Redis is down
nobody can log in and logged-in requests fail.** The price cache is the opposite: it only
speeds things up, so the app carries on without it. The health check still reports `UP` when
Redis is down, so Kubernetes doesn't restart healthy copies of the app.

Known limits, planned for later PRs: no rate limiting on login yet, no email verification,
accounts live in memory until the PostgreSQL PR, and registering reveals whether an email is
already taken. A web app on a different site would also need CORS settings, which come with
the web app.
## Safe retries with Idempotency-Key

A phone on a bad connection sends "create alert", never hears back, and sends it again.
Without protection that makes two alerts. Checkout APIs solve this with an idempotency
key, and `POST /api/alerts` works the same way:

```
curl -X POST localhost:8080/api/alerts \
  -H "Content-Type: application/json" -H "X-XSRF-TOKEN: $XSRF" -b jar.txt \
  -H "Idempotency-Key: 7c9e-new-alert-1" \
  -d '{"coin":"bitcoin","direction":"ABOVE","targetPrice":100000}'
```

Keys belong to one user, so two users can pick the same key without affecting each other.

| Request | Result |
| --- | --- |
| First time with a key | The alert is created and the answer is saved for 24 hours. |
| Same key, same request | The saved answer is returned, with an `Idempotent-Replayed: true` header. No second alert. |
| Same key, different request | `422`, because that is almost certainly a bug in the client. |
| Same key while the first request is still running | `409`. Try again in a moment. |
| No key | Works as before. |
| Key sent but Redis is down | `503`. The client asked for "once", and we can't promise that without Redis. |

The keys live in Redis, so every copy of the app sees them. Creating the alert and saving
the key are two separate steps, so a crash between them can still allow one duplicate. A
database transaction in the PostgreSQL PR will close that gap.

## Monitoring

The app exposes metrics for Prometheus at `GET /actuator/prometheus`. Unlike `/actuator/health`,
this page is **not public**: it shows how the app is used. It needs HTTP Basic credentials, and
the app refuses everybody until you set them.

```
export METRICS_USER=prometheus
export METRICS_PASSWORD="$(openssl rand -hex 24)"   # keep it out of git
./gradlew bootRun
curl -u "$METRICS_USER:$METRICS_PASSWORD" localhost:8080/actuator/prometheus
```

- **No default.** The properties are `metrics.user` and `metrics.password`. If either is empty
  the endpoint answers `401` to everyone, even to a request with guessed credentials.
- **Its own security chain.** Prometheus cannot log in with a session cookie, so
  `MetricsSecurityConfig` guards this one path with Basic auth. It is stateless (no session, no
  cookie), and the password is kept only as a BCrypt hash and compared by Spring Security.
  Everything else in the app is unchanged.
- **Use HTTPS in production.** Basic auth sends the password with every scrape. Put the app
  behind TLS, or scrape it over a private network. Keep the password under 72 bytes (BCrypt's limit).
- **Docker Compose.** `compose.yaml` passes `METRICS_USER` and `METRICS_PASSWORD` from your shell
  (or a `.env` file next to it) into the app. Without them the endpoint stays closed.

Example `prometheus.yml`:

```yaml
scrape_configs:
  - job_name: crypto-alerts
    metrics_path: /actuator/prometheus
    basic_auth:
      username: prometheus
      password_file: /etc/prometheus/crypto-alerts-password   # a file holding METRICS_PASSWORD
    static_configs:
      - targets: ["app:8080"]
```

**Metrics.** Besides the usual JVM and HTTP metrics:

| Metric | What it tells you |
| --- | --- |
| `alerts_added_total{direction}` | Alerts created. (Not `created`: Prometheus reserves that ending.) |
| `alerts_fired_total{direction}` | Alerts that crossed their price and were marked fired. |
| `alerts_active` | Gauge: alerts still waiting for their price. |
| `price_fetch_seconds_count`, `_sum`, `_max` | How many price fetches ran and how long they took. A fetch served only from the Redis cache is fast. |
| `price_fetch_failures_total` | Price fetches that threw, for example CoinGecko down or rate limited. |
| `price_cache_hits_total` | Coins found in the price cache. |
| `price_cache_misses_total` | Coins that had to be fetched from CoinGecko. |
| `logins_total{result}` | Login attempts, with `result` set to `success` or `failure`. |

**Cardinality rule.** A tag may only have a small, fixed set of values, such as `ABOVE` or `BELOW`,
`success` or `failure`. Never tag with a user id, an email or a coin id: a caller can make those
up, and every new value creates a new time series that Prometheus keeps in memory. That is why
nothing here is tagged per coin or per user.

Example alert rules:

```yaml
groups:
  - name: crypto-alerts
    rules:
      - alert: PriceFetchFailing
        expr: rate(price_fetch_failures_total[5m]) > 0
        for: 5m
        annotations:
          summary: Price fetches have been failing for 5 minutes, so alerts cannot fire.
      - alert: NoPriceFetchAtAll
        # The watcher only fetches while at least one alert is active, hence the first condition.
        expr: alerts_active > 0 and increase(price_fetch_seconds_count[10m]) == 0
        for: 10m
        annotations:
          summary: Alerts are waiting but the price watcher has not fetched anything for 10 minutes.
      - alert: LoginFailuresSpiking
        expr: sum(rate(logins_total{result="failure"}[5m])) > 1
        for: 5m
        annotations:
          summary: More than one failed login per second for 5 minutes. Someone may be guessing passwords.
```
## Continuous integration

Every pull request and every push to `main` runs the GitHub Actions workflow in
`.github/workflows/ci.yml`:

1. **Build and test.** Runs `./gradlew build`, which compiles and runs every test.
2. **Docker image.** Builds the image, starts a container and waits for
   `/actuator/health` to report `UP`.

## Try it

With the app running (use `SESSION_COOKIE_SECURE=false` for plain http), register, log in, and
create an alert that fires as soon as bitcoin is above $1. The cookie jar keeps the session, and
every request that changes something sends back the CSRF token:

```
curl -s -c jar.txt localhost:8080/api/auth/csrf
XSRF=$(awk '/XSRF-TOKEN/ {print $7}' jar.txt)

curl -s -b jar.txt -c jar.txt -H "X-XSRF-TOKEN: $XSRF" -H "Content-Type: application/json" \
  -d '{"email":"you@example.com","password":"correct-horse-battery"}' localhost:8080/api/auth/register

curl -s -b jar.txt -c jar.txt -H "X-XSRF-TOKEN: $XSRF" -H "Content-Type: application/json" \
  -d '{"email":"you@example.com","password":"correct-horse-battery"}' localhost:8080/api/auth/login

curl -s -b jar.txt -H "X-XSRF-TOKEN: $XSRF" -H "Content-Type: application/json" \
  -d '{"coin":"bitcoin","direction":"ABOVE","targetPrice":1}' localhost:8080/api/alerts
```

Within a minute the app logs `ALERT bitcoin is above 1 ...`. You can also look at (with the
same cookie jar, `-b jar.txt`):

- `GET /api/alerts` for your alerts and their status
- `GET /api/prices` for the latest prices the watcher saw

Prices come from CoinGecko's free API, checked every 60 seconds. Change this with
`alerts.polling.interval-ms`.
## Test it

```
./gradlew test
```
