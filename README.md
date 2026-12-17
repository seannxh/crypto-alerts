# Crypto Alerts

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
- [ ] Alert rules REST API
- [ ] Price watcher and alert checking
- [ ] Docker and CI
- [ ] Redis price cache
- [ ] Rate limiting
- [ ] Load balancing with Nginx
- [ ] Kubernetes manifests
- [ ] Live dashboard
- [ ] Plain-English alerts and news explanations (AI)

## Run it

Requires Java 25. The Gradle wrapper downloads everything else.

```
./gradlew bootRun
```

## Test it

```
./gradlew test
```
