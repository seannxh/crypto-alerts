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
- [x] Login and per-user alerts, using signed tokens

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
- [ ] Monitoring with metrics and dashboards (Prometheus and Grafana), so a broken price fetch gets noticed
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

Redis is only an optimisation. If it is down, the app logs a warning and asks CoinGecko
directly, and the health check stays `UP`.

## Login and accounts

| Endpoint | What it does |
| --- | --- |
| `POST /api/auth/register` | Creates an account from an email and a password (8 to 64 characters). |
| `POST /api/auth/login` | Checks the password and returns a signed token, valid for 60 minutes. |
| everything under `/api/alerts` and `/api/prices` | Needs the header `Authorization: Bearer <token>`. |

How it works:

- Passwords are stored only as BCrypt hashes. A wrong password and an unknown email get the
  same `401` answer, and the same amount of work, so neither the message nor the timing says
  which emails have accounts.
- The token is a JWT signed with `JWT_SECRET` (HS256). The app checks its signature, expiry
  and issuer on every request without looking anything up, so there are no sessions to store.
  The cost is that a token can't be taken back before it expires.
- Every alert belongs to the user who made it. Another user's alert looks exactly like one that
  doesn't exist, so asking for it gets a `404`.
- Each user can have at most 25 active alerts, because every one adds a coin to the price request.

Set `JWT_SECRET` to at least 32 characters for anything beyond local use:

```
JWT_SECRET=$(openssl rand -hex 32) docker compose up --build
```

If it is missing, the app makes a random secret for that run. Everyone is then logged out
when it restarts, and a second copy of the app would reject the first copy's tokens.

Known limits, planned for later PRs: no rate limiting on login yet, no refresh tokens or
logout, no email verification, accounts live in memory until the PostgreSQL PR, and
registering reveals whether an email is already taken.

## Safe retries with Idempotency-Key

A phone on a bad connection sends "create alert", never hears back, and sends it again.
Without protection that makes two alerts. Checkout APIs solve this with an idempotency
key, and `POST /api/alerts` works the same way:

```
curl -X POST localhost:8080/api/alerts \
  -H "Content-Type: application/json" -H "Authorization: Bearer <accessToken>" \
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

## Continuous integration

Every pull request and every push to `main` runs the GitHub Actions workflow in
`.github/workflows/ci.yml`:

1. **Build and test.** Runs `./gradlew build`, which compiles and runs every test.
2. **Docker image.** Builds the image, starts a container and waits for
   `/actuator/health` to report `UP`.

## Try it

With the app running, register, log in, and create an alert that fires as soon as
bitcoin is above $1:

```
curl -X POST localhost:8080/api/auth/register -H "Content-Type: application/json" \
  -d '{"email":"you@example.com","password":"correct-horse-battery"}'

curl -X POST localhost:8080/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"you@example.com","password":"correct-horse-battery"}'
# copy the accessToken from the answer, then:

curl -X POST localhost:8080/api/alerts -H "Content-Type: application/json" \
  -H "Authorization: Bearer <accessToken>" \
  -d '{"coin":"bitcoin","direction":"ABOVE","targetPrice":1}'
```

Within a minute the app logs `ALERT bitcoin is above 1 ...`. You can also look at
(each needs the same `Authorization` header):

- `GET /api/alerts` for your alerts and their status
- `GET /api/prices` for the latest prices the watcher saw

Prices come from CoinGecko's free API, checked every 60 seconds. Change this with
`alerts.polling.interval-ms`.

## Test it

```
./gradlew test
```
