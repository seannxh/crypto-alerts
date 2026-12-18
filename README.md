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
- [ ] Rate limiting
- [ ] PostgreSQL storage, so several copies of the app share the same alerts
- [ ] Load balancing with Nginx
- [ ] Kubernetes manifests
- [ ] Live dashboard
- [ ] Plain-English alerts and news explanations (AI)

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

## Safe retries with Idempotency-Key

A phone on a bad connection sends "create alert", never hears back, and sends it again.
Without protection that makes two alerts. Checkout APIs solve this with an idempotency
key, and `POST /api/alerts` works the same way:

```
curl -X POST localhost:8080/api/alerts \
  -H "Content-Type: application/json" -H "Idempotency-Key: 7c9e-new-alert-1" \
  -d '{"coin":"bitcoin","direction":"ABOVE","targetPrice":100000}'
```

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

With the app running, create an alert that fires as soon as bitcoin is above $1:

```
curl -X POST localhost:8080/api/alerts -H "Content-Type: application/json" \
  -d '{"coin":"bitcoin","direction":"ABOVE","targetPrice":1}'
```

Within a minute the app logs `ALERT bitcoin is above 1 ...`. You can also look at:

- `GET /api/alerts` for every alert and its status
- `GET /api/prices` for the latest prices the watcher saw

Prices come from CoinGecko's free API, checked every 60 seconds. Change this with
`alerts.polling.interval-ms`.

## Test it

```
./gradlew test
```
