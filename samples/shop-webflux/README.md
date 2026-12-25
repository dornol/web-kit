# Sample: shop-webflux

The orders and payments of [`shop`](../shop), with WebFlux and `WebClient`. It only has what is written differently, so error pages, Redis and a database are shown there.

```bash
./gradlew :samples:shop-webflux:bootRun
```

- Requests to try: [`requests.http`](requests.http), for the HTTP client of IntelliJ IDEA
- Swagger UI: <http://localhost:8081/swagger-ui.html>, only with the profile `local`, which `bootRun` uses by default
- Users: `kim`, `lee` and `admin`, all with the password `pw`

| Look at | For |
| --- | --- |
| `domain/` | Errors that only need `web-kit-core`, the same as with Spring MVC |
| `web/OrderController` | `@ApiErrors` and `@Idempotent` on methods that return a `Mono` |
| `web/SecurityConfiguration` | 401 and 403 responses |
| `web/DeliveryClient` | 502 when another server is down, and logged calls |
| `web/AlertingErrorReporter` | Alerts for 5xx, which must not block here |
| `application.yml` | `spring.reactor.context-propagation`, for the trace id in the log |
