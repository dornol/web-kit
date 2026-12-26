# Sample: shop

Orders and payments with the features of web-kit turned on together, for Spring MVC. It keeps its orders in memory. The same for WebFlux, but smaller: [`shop-webflux`](../shop-webflux).

```bash
./gradlew :samples:shop:bootRun
```

- Requests to try: [`requests.http`](requests.http), for the HTTP client of IntelliJ IDEA
- Pages for browsers: <http://localhost:8080/>. The link to a missing order shows the error page
- Swagger UI: <http://localhost:8080/swagger-ui.html>, only with the profile `local`, which `bootRun` uses by default
- Users: `kim`, `lee` and `admin`, all with the password `pw`

| Look at | For |
| --- | --- |
| `domain/` | Errors that only need `web-kit-core` |
| `web/OrderController` | `@ApiErrors`, `@Idempotent` and `@RateLimit` |
| `web/OrderPageController`, `templates/error.html` | Error pages for browsers, JSON for everyone else |
| `web/OrderExporter` | `@ConcurrencyLimit` |
| `web/SecurityConfiguration` | 401 and 403 responses |
| `web/DeliveryClient` | 502 when another server is down, logged calls, a failing `@Scheduled` method |
| `web/AlertingErrorReporter` | Alerts for 5xx and failed tasks, with repeated ones combined |
| `web/LoggingAuditWriter` | Records of `@Audited` methods |
| `ErrorCodesTest` | Finding typos in `@ApiErrors` and codes that two enums share |
| `application*.yml`, `messages*.properties` | Settings and translations |

Repeated payments are recognised, and requests for coupons counted, in memory, which only works with one server. To use Redis for both, or PostgreSQL for the payments:

```bash
docker compose -f samples/shop/compose.yaml up -d
SPRING_PROFILES_ACTIVE=local,redis ./gradlew :samples:shop:bootRun
SPRING_PROFILES_ACTIVE=local,jdbc ./gradlew :samples:shop:bootRun   # creates its table with schema.sql
```

For servers of your own, set `REDIS_HOST` and `REDIS_PORT`, or `DB_URL`, `DB_USER` and `DB_PASSWORD`.
