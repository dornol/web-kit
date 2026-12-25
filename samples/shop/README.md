# Sample: shop

Orders and payments with every feature of web-kit turned on. It keeps its data in memory.

```bash
./gradlew :samples:shop:bootRun
```

- Requests to try: [`requests.http`](requests.http), for the HTTP client of IntelliJ IDEA
- Swagger UI: <http://localhost:8080/swagger-ui.html>, only with the profile `local`, which `bootRun` uses by default
- Users: `kim`, `lee` and `admin`, all with the password `pw`

| Look at | For |
| --- | --- |
| `domain/` | Errors that only need `web-kit-core` |
| `web/OrderController` | `@ApiErrors` and `@Idempotent` |
| `web/OrderExporter` | `@ConcurrencyLimit` |
| `web/SecurityConfiguration` | 401 and 403 responses |
| `web/DeliveryClient` | 502 when another server is down, logged calls, a failing `@Scheduled` method |
| `web/AlertingErrorReporter` | Alerts for 5xx and failed tasks |
| `ApiDocsTest` | Finding typos in `@ApiErrors` |
| `application*.yml`, `messages*.properties` | Settings and translations |

To keep the payments in Redis instead of memory:

```bash
SPRING_PROFILES_ACTIVE=local,redis ./gradlew :samples:shop:bootRun
```

Set `REDIS_HOST` and `REDIS_PORT` if it is not on `localhost:6379`.
