# web-kit

Gives every error response of a Spring Boot application the same shape: an RFC 9457 `ProblemDetail` with a stable `code`.

- **License:** MIT
- **JDK:** 17+
- **Spring Boot:** 4.0, 4.1, 4.2, with Spring MVC or [WebFlux](#webflux). Boot 3 is not supported.

```json
{
  "title": "Conflict",
  "status": 409,
  "detail": "Insufficient balance",
  "instance": "/accounts/1/withdraw",
  "code": "INSUFFICIENT_BALANCE",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

Successful responses are left alone.

## Installation

```kotlin
// build.gradle.kts
implementation("io.github.dornol:web-kit-mvc-spring-boot-starter:0.1.0")
// or, for WebFlux
implementation("io.github.dornol:web-kit-webflux-spring-boot-starter:0.1.0")
```

```xml
<!-- pom.xml -->
<dependency>
    <groupId>io.github.dornol</groupId>
    <artifactId>web-kit-mvc-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

| Module | Use it in | Runtime dependencies |
| --- | --- | --- |
| `web-kit-core` | Domain code | None |
| `web-kit-mvc-spring-boot-starter` | The Spring MVC application | `web-kit-web`, `spring-boot-starter-webmvc` |
| `web-kit-webflux-spring-boot-starter` | The WebFlux application | `web-kit-web`, `spring-boot-starter-webflux` |
| `web-kit-test` | Tests, optional. See [Testing](#testing) | `web-kit-web`, `spring-boot-starter-test` |
| `web-kit-web` | Nowhere. The starters bring it | `web-kit-core`, `spring-boot-starter`, JSpecify |

Use only one of the two starters for the application. With both, Spring Boot starts a Spring MVC application. The starter configures itself. Validation, `spring-tx` and Spring Security are optional and are picked up when present.

## Quick start

[`samples/shop`](samples/shop) is a small application that uses most of the features described here, and [`samples/shop-webflux`](samples/shop-webflux) is the same with WebFlux.

Define errors in the domain and throw them. `web-kit-core` knows nothing about HTTP or Spring.

```java
public enum AccountError implements ErrorCode {
    ACCOUNT_NOT_FOUND(ErrorType.NOT_FOUND, "Account not found"),
    INSUFFICIENT_BALANCE(ErrorType.CONFLICT, "Insufficient balance");

    private final ErrorType type;
    private final String message;

    AccountError(ErrorType type, String message) {
        this.type = type;
        this.message = message;
    }

    @Override public ErrorType type() { return type; }
    @Override public String code() { return name(); }
    @Override public String message() { return message; }
}
```

```java
throw new BusinessException(AccountError.INSUFFICIENT_BALANCE);
```

`ErrorType` only picks the status:

| `ErrorType` | Status |
| --- | --- |
| `INVALID` | 400 |
| `UNAUTHENTICATED` | 401 |
| `PERMISSION_DENIED` | 403 |
| `NOT_FOUND` | 404 |
| `CONFLICT` | 409 |
| `LIMIT_EXCEEDED` | 429 |
| `INTERNAL` | 500 |
| `EXTERNAL` | 502 |
| `EXTERNAL_TIMEOUT` | 504 |

`message()` is always sent to the client, even for `INTERNAL`, so keep internal details out of it. Pass them as the `cause`; it is logged for 5xx errors.

### Several enums

Use as many enums as you like, for example one per domain. There is nothing to register. Only `code()` has to be unique across them: responses, translations and metrics use it without the name of the enum. Names such as `ORDER_NOT_FOUND` instead of `NOT_FOUND` avoid clashes.

web-kit does not check this while the application runs. [One test](#testing) does.

### Arguments and data

```java
// OUT_OF_STOCK(ErrorType.CONFLICT, "Short by {0} item(s)")
throw new BusinessException(StockError.OUT_OF_STOCK)
        .args(3)                    // fills {0}
        .data("productId", "A-100") // extra fields for the client
        .data("available", 7);
```

```json
{
  "title": "Conflict",
  "status": 409,
  "detail": "Short by 3 item(s)",
  "instance": "/orders",
  "code": "OUT_OF_STOCK",
  "productId": "A-100",
  "available": 7
}
```

- Messages with `args` use `java.text.MessageFormat`: `1000` becomes `1,000`, so pass identifiers as strings, and write `'` as `''`. Without `args` the message is used literally.
- `data` is sent to the client as is. Do not put sensitive values there. `null` values are left out.
- `data` cannot replace the standard fields (`type`, `title`, `status`, `detail`, `instance`, `code`, `traceId`, `errors`). web-kit ignores such keys and logs a warning.

## What is handled

| Exception | Status | `code` | `detail` |
| --- | --- | --- | --- |
| `BusinessException` | From `ErrorType` | `ErrorCode.code()` | `ErrorCode.message()` |
| Validation failures | 400 | `VALIDATION_FAILED` | Fixed text, plus `errors` |
| `OptimisticLockingFailureException`, `DataIntegrityViolationException` | 409 | `CONFLICT` | Fixed text |
| `PropertyReferenceException` from Spring Data, such as an unknown field in `?sort=` | 400 | `BAD_REQUEST` | Fixed text |
| `RestClient`, `RestTemplate`, `WebClient`: [another server failed](#calls-to-other-servers) | 502, 504 | `BAD_GATEWAY`, `GATEWAY_TIMEOUT` | Fixed text |
| `InvocationRejectedException` from `@ConcurrencyLimit` | 503 | `SERVICE_UNAVAILABLE` | Fixed text |
| Exceptions with `@ResponseStatus` | From the annotation | [By status](#default-codes) | 4xx: the reason, 5xx: fixed text |
| Spring MVC exceptions (404, 405, malformed JSON, ...) | Spring's default | [By status](#default-codes) | 4xx: Spring's text, 5xx: fixed text |
| Anything else | 500 | `INTERNAL_ERROR` | Fixed text |
| Errors outside Spring MVC: exceptions in servlet filters, `sendError` | From the response, or from `ErrorType` for a `BusinessException` | [By status](#default-codes), or `ErrorCode.code()` | Fixed text or none, or `ErrorCode.message()` |

5xx errors are logged as `ERROR` with the stack trace, 4xx errors as `WARN`. Except for `BusinessException`, exception messages of 5xx errors never reach the client.

Good to know:

- Only the outermost exception counts. A `BusinessException` wrapped in another exception is answered with 500.
- `ConstraintViolationException` is always 400, even when a service was called with wrong values because of a server bug.
- Unknown sort fields are only recognized for the built-in and derived methods of repositories. With `@Query` they stay 500, because they look the same as a mistake in the query.
- Errors outside Spring MVC arrive at `/error`, where browsers that ask for HTML still get the error page of Spring Boot. For all other errors they get JSON too, unless you turn on [HTML error pages](#html-error-pages).
- Requests that the servlet container rejects itself, such as malformed HTTP, are not converted.

### Validation errors

```json
{
  "title": "Bad Request",
  "status": 400,
  "detail": "The request is not valid",
  "instance": "/orders",
  "code": "VALIDATION_FAILED",
  "errors": [{ "field": "items[0].quantity", "message": "must be greater than or equal to 1" }]
}
```

`field` is missing when the error is about the whole object. Rejected values are neither returned nor logged.

Add `spring-boot-starter-validation` to the application. Without it, Spring ignores `@Valid`.

Malformed JSON and missing or mistyped request parameters fail before validation. They are answered with `BAD_REQUEST` and have no `errors`.

### Exceptions of other libraries

web-kit does not know the exceptions of your libraries, so they are answered with 500. Register an `ErrorCodeMapper` bean to give them an error code of the application, here for [file-kit](https://github.com/dornol/file-kit):

```java
@Bean
ErrorCodeMapper fileErrors() {
    return exception -> exception instanceof FileStorageException file
            ? switch (file.getMessageKey()) {
                case FileStorageException.FILE_NOT_FOUND -> FileError.FILE_NOT_FOUND;
                case FileStorageException.FILE_TOO_LARGE -> FileError.FILE_TOO_LARGE;
                default -> null; // stays 500
            }
            : null;
}
```

- The answer is the same as for a `BusinessException` with that code, including translations. The log and an `ErrorReporter` still get the original exception.
- The message of the code is sent to the client, the one of the exception is not. For placeholders or data, catch the exception and throw a `BusinessException` instead.
- It comes before the rules of the table above, so it can also give a data conflict or a failed call a code of its own. Exceptions of Spring that are an `ErrorResponse`, such as `ResponseStatusException`, keep their answer.
- With several beans, the first code counts. Use `@Order` if that matters.

### HTML error pages

By default browsers see the JSON as well. If the application renders pages, for example with Thymeleaf, set `web-kit.html-errors=true`. Requests whose `Accept` header names `text/html` then get the error page, while `fetch` and similar clients still get JSON:

```html
<!-- templates/error.html, or for single statuses templates/error/409.html and templates/error/4xx.html -->
<h1 th:text="${status}">500</h1>
<p th:text="${detail}">An error occurred</p>
<p th:if="${traceId}">Trace id: <span th:text="${traceId}"></span></p>
```

- Besides the attributes of Spring Boot, the page has `detail`, `code`, `traceId`, `errors` and the data of a `BusinessException`. Data never replaces another attribute.
- The status, alerts, metrics and logs are the same as for JSON.
- This is decided by the request, not by the controller. An API opened in the address bar of a browser shows the error page too.
- With Spring Security, permit `DispatcherType.ERROR` as shown [below](#spring-security). A login page works with the usual entry point of Spring Security; only the 403 comes from web-kit then.
- Forms that show their own validation errors with a `BindingResult` are not affected.
- `@Idempotent` needs a request header, which plain HTML forms cannot send.

### Calls to other servers

When a call with `RestClient`, `RestTemplate`, `WebClient` or an `@HttpExchange` client based on them fails, the response tells whether another server is to blame:

| Failure | Status |
| --- | --- |
| Timeout | 504 `GATEWAY_TIMEOUT` |
| No connection, broken connection, 5xx from the other server | 502 `BAD_GATEWAY` |
| 4xx from the other server, or JSON that does not fit the class | 500 `INTERNAL_ERROR` |

A 4xx usually means that your request was wrong. If it has a meaning for the user, such as a declined card, catch it and throw a `BusinessException`. With the HTTP client of the JDK, a timeout while the body is being read is answered with 502.

Set timeouts, for example with `spring.http.clients.connect-timeout` and `spring.http.clients.read-timeout`. Without them a call may wait very long.

### Default codes

| Status | `code` | Status | `code` |
| --- | --- | --- | --- |
| 400 | `BAD_REQUEST` | 415 | `UNSUPPORTED_MEDIA_TYPE` |
| 401 | `UNAUTHORIZED` | 422 | `UNPROCESSABLE_CONTENT` |
| 403 | `FORBIDDEN` | 429 | `TOO_MANY_REQUESTS` |
| 404 | `NOT_FOUND` | 500 | `INTERNAL_ERROR` |
| 405 | `METHOD_NOT_ALLOWED` | 502 | `BAD_GATEWAY` |
| 406 | `NOT_ACCEPTABLE` | 503 | `SERVICE_UNAVAILABLE` |
| 409 | `CONFLICT` | 504 | `GATEWAY_TIMEOUT` |
| 413 | `CONTENT_TOO_LARGE` | Other 4xx | `CLIENT_ERROR` |
| | | Other 5xx | `INTERNAL_ERROR` |

## Spring Security

web-kit provides an `AuthenticationEntryPoint` and an `AccessDeniedHandler`, but **you have to connect them**. It never creates a `SecurityFilterChain`.

```java
@Bean
SecurityFilterChain chain(HttpSecurity http, AuthenticationEntryPoint entryPoint,
        AccessDeniedHandler deniedHandler) throws Exception {
    return http
            .authorizeHttpRequests(requests -> requests
                    .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                    .anyRequest().authenticated())
            .oauth2ResourceServer(server -> server.jwt(jwt -> { })
                    .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
            .exceptionHandling(handling -> handling
                    .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
            .build();
}
```

Permit `DispatcherType.ERROR`. Otherwise Spring Security also protects `/error`, and an exception in a filter is answered with 401 instead of 500.

With the OAuth2 resource server on the classpath, the default beans send the usual `WWW-Authenticate: Bearer` header.

For HTTP Basic, wrap the entry point yourself, and pass it to `httpBasic` as well:

```java
@Bean
ProblemAuthenticationEntryPoint entryPoint(ProblemResponseWriter writer) {
    var basic = new BasicAuthenticationEntryPoint();
    basic.setRealmName("my-app");
    return new ProblemAuthenticationEntryPoint(writer, basic);
}
```

Entry points that redirect to a login page are not supported.

## Trace id

When tracing puts a `traceId` into the MDC, as Micrometer Tracing does, error bodies contain it and every response has an `X-Trace-Id` header. It is the same id as in the logs. web-kit never creates one, so without tracing both are left out.

```kotlin
implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
```

## Alerts and metrics

Register an `ErrorReporter` bean to be told about every 5xx response, including those from servlet filters:

```java
@Bean
ErrorReporter slackReporter(SlackClient slack) {
    return report -> slack.sendAsync(report.method() + " " + report.path()
            + " failed with " + report.code() + ", traceId=" + report.traceId());
}
```

web-kit only calls the bean. `SlackClient` stands for whatever your application uses to send messages.

It runs once per request on the request thread, so do slow work asynchronously. If it throws, web-kit logs a warning and answers as usual. It is not called for 4xx responses or when the client has disconnected.

### Repeated errors

When a database is down, every request fails, and every one would cause an alert. Set an interval to combine them:

```yaml
web-kit:
  error-reports:
    interval: 1m
```

The first error is reported at once. The same error is then only counted, and reported once per interval, with the number in `count()` and the values of the last one:

```java
return report -> slack.sendAsync(report.code() + " x" + report.count() + " " + report.path());
```

- Errors are the same if they have the same `code`, the same type of root cause, and were thrown at the same place in the code, whatever the path of the request. So two other servers that time out at once can look like one error.
- Combined reports come on a thread of web-kit instead of the request thread. Those still waiting when the application stops are lost; the log has every error.
- Every server counts for itself.
- It also applies to a [`TaskErrorReporter`](#scheduled-and-asynchronous-methods).

### Metrics

With Micrometer, web-kit counts 4xx and 5xx responses in `web-kit.errors`, tagged with `code` and `status`. Set `management.metrics.enable.web-kit=false` to turn it off.

401 and 403 responses are counted only when the beans for [Spring Security](#spring-security) are connected.

### Scheduled and asynchronous methods

An `ErrorReporter` only sees requests. Register a `TaskErrorReporter` bean to be told about failed `@Scheduled` methods and failed `void` methods with `@Async`:

```java
@Bean
TaskErrorReporter slackTaskReporter(SlackClient slack) {
    return report -> slack.sendAsync(report.task() + " failed: " + report.exception());
}
```

- `task()` is the class and the method, such as `com.example.OrderJob.cleanUp`. The arguments of `@Async` methods are left out.
- The report comes for every failed run. Logging and the next runs stay as they are.
- `traceId()` is usually `null`, because the trace of a scheduled method has already ended.
- `@Async` methods that return a `Future` are not reported, because their caller gets the exception. The same goes for errors within a reactive `@Scheduled` method.
- If the application has its own `AsyncConfigurer`, inject the `AsyncUncaughtExceptionHandler` of web-kit and return it there.

## Request logging

Set `web-kit.request-logging.enabled=true` to log one line when a request is finished:

```text
POST /orders 409 35ms code=OUT_OF_STOCK
```

- Requests slower than `web-kit.request-logging.slow-threshold` are logged as `WARN`, all others as `INFO`.
- The line has the final status, also for asynchronous responses, errors from servlet filters and requests rejected by Spring Security.
- `code` is the one of the error response. The trace id is not repeated, because Spring Boot already prints it in front of each line.
- The values are also available as key-value pairs (`method`, `path`, `status`, `durationMs`, `code`, `user`) for structured logging.
- Bodies and headers are never logged.

The query string is off by default. With `web-kit.request-logging.include-query=true`, the values of `password`, `token`, `access_token`, `refresh_token`, `id_token`, `secret`, `client_secret`, `api_key`, `apikey`, `code` and `state` are replaced by `***`. Only exact names match, ignoring case, so add your own with `web-kit.request-logging.masked-params`.

Secrets in the path itself, such as `/reset/{token}`, are not masked. Exclude such paths.

### Calls to other servers

Set `web-kit.client-logging.enabled=true` to log one line per call as well:

```text
Call GET https://pay.example.com/v1/charges 200 120ms
Call GET https://pay.example.com/v1/charges failed 2003ms error=HttpTimeoutException
```

- It needs `spring-boot-starter-restclient` or `spring-boot-starter-webclient`, and covers clients made with the injected `RestClient.Builder`, `RestTemplateBuilder` or `WebClient.Builder`, not `RestClient.create()`.
- A `WebClient` call that is given up, for example by `timeout`, is logged as `cancelled`.
- Failed calls and those slower than `web-kit.client-logging.slow-threshold` are logged as `WARN`. The time ends when the headers of the response arrive.
- The query string, bodies and headers are never logged.
- Some services have a secret in the path, such as the webhooks of Slack. List their hosts in `web-kit.client-logging.exclude-hosts`.
- With `RestClient` and `RestTemplate`, request bodies are held in memory while they are sent, which matters for large uploads.

## OpenAPI documentation

With [springdoc](https://springdoc.org), web-kit adds the error responses to the API document. Add springdoc yourself, in the version for your Spring Boot version:

| Spring Boot | springdoc |
| --- | --- |
| 4.0 | 3.0.3 |
| 4.1 | 3.2.0 |
| 4.2 | 3.3.1 |

springdoc 3.2.1 is built for Spring Boot 4.2. With Boot 4.1 and Gradle's `platform`, it mixes both versions and the application may not start.

### The document is closed by default

springdoc serves `/v3/api-docs` and the Swagger UI to everyone. web-kit turns both off unless you set `springdoc.api-docs.enabled`. Open them only where you need them, for example in `application-local.yml`:

```yaml
springdoc:
  api-docs:
    enabled: true
```

Set it in a configuration file, an environment variable or on the command line. `@PropertySource` is read too late.

### What is added

- 500 for every operation, and 400 with `VALIDATION_FAILED` for operations with validated parameters
- the errors you list with `@ApiErrors`, as examples of their status
- the `Idempotency-Key` header and the 400, 409 and 422 errors of [`@Idempotent`](#idempotent-requests)
- the 429 error of [`@RateLimit`](#rate-limits)

```java
@ApiErrors(type = StockError.class, codes = {"OUT_OF_STOCK", "PRODUCT_NOT_FOUND"})
@PostMapping("/orders")
OrderResponse order(@Valid @RequestBody OrderRequest request) { ... }
```

Without `codes`, all codes of the enum are listed. Repeat the annotation for several enums. A code that does not exist makes `/v3/api-docs` fail, and the log names it. web-kit does not add its automatic errors to a response that you describe with `@ApiResponse`.

`codes` has the values of `ErrorCode.code()` as strings, which the compiler does not check. [One test](#testing) finds typos in all controllers.

## Idempotent requests

`@Idempotent` keeps a double click or a retry from paying twice:

```java
@Idempotent
@PostMapping("/payments")
PaymentResponse pay(@RequestBody PaymentRequest request) { ... }
```

The client sends an `Idempotency-Key` header, for example a UUID, and the same one again when it repeats the request.

| Situation | Response |
| --- | --- |
| New key | The request is processed |
| Same key and same request | The stored response, with `Idempotency-Replayed: true` |
| The first request is still running | 409 `IDEMPOTENCY_IN_PROGRESS` |
| Same key, but another body or query | 422 `IDEMPOTENCY_KEY_REUSED` |
| No key, or more than 255 characters | 400 `IDEMPOTENCY_KEY_REQUIRED` |
| The store cannot be reached | 503, and the request is not processed |

- Keys count per user, method and path. Without login, all clients share them, so keys must be hard to guess.
- Successful responses, redirects and 4xx errors are stored. 5xx, 408, 425 and 429 are not, so the client can try again with the same key.
- After a stored error such as `VALIDATION_FAILED`, the corrected request needs a new key.
- Responses are stored with their body for 24 hours. Mind personal data. `Set-Cookie` is not stored.
- Responses are held in memory until they are complete. Do not use it for streaming or large downloads.

### In the client

Use one key per action of the user, not per request. Create it when the action starts and keep it until the result is certain:

| Result | Key |
| --- | --- |
| Network error or timeout | Keep it and try again. The request may have been processed |
| 5xx, 408, 425, 429 | Keep it and try again |
| 409 `IDEMPOTENCY_IN_PROGRESS` | Keep it and try again a little later |
| Success, or any other 4xx | Drop it |
| The user changes the input | Drop it. The old key would get 422 |

```js
let attempt = null;

async function pay(payment) {
  const body = JSON.stringify(payment);
  if (attempt?.body !== body) {
    attempt = { key: crypto.randomUUID(), body };
  }

  // After a network error, the attempt is still there for the next call.
  const response = await fetch('/payments', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'Idempotency-Key': attempt.key },
    body,
  });
  const result = await response.json();

  const retryable = response.status >= 500
    || [408, 425, 429].includes(response.status)
    || result.code === 'IDEMPOTENCY_IN_PROGRESS';
  if (!retryable) attempt = null;

  if (!response.ok) throw result;
  return result;
}
```

- Automatic retries must send the same key, so do not create it inside the function that is retried, such as `mutationFn` of TanStack Query.
- If the input changes while the result is unknown, both requests may be processed. For payments, look up the state first.
- A reload loses the key. Where that matters, keep it in `sessionStorage` together with the order.
- Still disable the button while a request is running.
- `crypto.randomUUID()` only works with HTTPS or on `localhost`.
- If the API is on another origin, allow the `Idempotency-Key` header in its CORS settings.

### Store

With `spring-boot-starter-data-redis`, web-kit uses the Redis of the application. Services that share one need different `spring.application.name` values. Set a short timeout too, because the default lets requests wait for up to a minute when Redis is gone:

```yaml
spring:
  application:
    name: payment
  data:
    redis:
      timeout: 1s
```

Without Redis, use the database with `web-kit.idempotency.store=jdbc`. It is tested with PostgreSQL and MySQL. web-kit does not create the table, so add it to your migrations:

```sql
CREATE TABLE web_kit_idempotency (
    id         varchar(255) NOT NULL PRIMARY KEY,
    content    text         NOT NULL, -- MySQL: mediumtext, because text ends at 64 KB
    expires_at bigint       NOT NULL
);
CREATE INDEX web_kit_idempotency_expires_at ON web_kit_idempotency (expires_at);
```

The application does not start without the table. Expired rows are deleted along the way, up to 500 at a time. The state is stored in transactions of its own, not in the one of your service, so the [limits](#limits) are the same as with Redis. The clocks of the servers have to be roughly in sync.

For development, set `web-kit.idempotency.store=memory`. It only works with a single server. For anything else, provide an `IdempotencyStore` bean. An application that uses `@Idempotent` without a store does not start.

### Limits

This is not a complete guarantee. If the server dies after the database commit but before the response is stored, a request repeated after `in-progress-ttl` is processed again. The same happens if a request takes longer than that. Protect important data with a unique constraint as well.

With `web-kit.enabled=false`, `@Idempotent` has no effect.

## Rate limits

`@RateLimit` keeps one client from calling a method too often, for example to guess coupon codes:

```java
@RateLimit(requests = 5, per = "1m")
@GetMapping("/coupons/{code}")
CouponResponse coupon(@PathVariable String code) { ... }
```

Further requests get 429 `TOO_MANY_REQUESTS`, with the seconds to wait in the `Retry-After` header. Repeat the annotation for several limits, such as 5 per minute and 20 per day.

- Requests count per user, or per IP address without login. IPv6 addresses count per network (`/64`).
- They count per method, whatever the values in the path. Requests that fail count too.
- The time starts with the first request, and the count starts again when it is over. So up to twice the number can get through around that moment.
- If the store cannot be reached, requests are **allowed**, with a warning in the log.
- It only works for controller methods. A login that Spring Security handles in a filter is not one.

**Behind a proxy or load balancer**, all requests seem to come from its address and would share one limit. Set `server.forward-headers-strategy`, but only if the proxy overwrites the `X-Forwarded-For` header. Otherwise clients can choose their address and avoid the limit.

### Other keys

To count by something else, inject `RateLimiter`. It throws the exception for the same 429:

```java
void sendCode(String phoneNumber) {
    rateLimiter.acquire("sms", phoneNumber, 3, Duration.ofMinutes(10));
    ...
}
```

Only a hash of the key is stored. With WebFlux, call it on a thread that may block.

### Store

With `spring-boot-starter-data-redis`, all servers count together in the Redis of the application. As for [`@Idempotent`](#store), set `spring.application.name` and a short timeout. Without Redis, set `web-kit.rate-limit.store=memory`. Every server then counts for itself, and a restart clears it. For anything else, provide a `RateLimitStore` bean. An application that uses `@RateLimit` without a store does not start.

With `web-kit.enabled=false`, `@RateLimit` has no effect and there is no `RateLimiter` bean.

## Audit records

`@Audited` records who called a controller method and how it ended, for example for actions of administrators:

```java
@Audited("order.cancel")
@PostMapping("/orders/{id}/cancel")
void cancel(@PathVariable long id) { ... }
```

Where the records go is up to the application. Register an `AuditWriter` bean; without one, an application with `@Audited` does not start:

```java
@Bean
AuditWriter auditWriter(JdbcClient jdbc) {
    return entry -> jdbc.sql("INSERT INTO audit (at, action, username, address, path, status) VALUES (?, ?, ?, ?, ?, ?)")
            .params(Timestamp.from(entry.time()), entry.action(), entry.user(), entry.address(), entry.path(), entry.status())
            .update();
}
```

- A record has the time, action, user, IP address, method, path, path variables, status, `code` of an error and trace id. `succeeded()` tells whether the request went through.
- Failed requests are recorded too, including those that `@PreAuthorize`, validation or `@RateLimit` rejects. Requests that the rules of the security filter chain reject are not, because they never reach a controller.
- The query string and the body are left out, because they may contain secrets. An id in the body is therefore not in the record. Use paths such as `/orders/{id}/payment` if you need it.
- The record is written after the request, outside its transaction. If the writer throws, the record is logged as `ERROR` and the response stays as it is. If a change must never exist without its record, write that record in the transaction of your service instead.
- A response that `@Idempotent` repeats has no second record.
- Behind a proxy, set `server.forward-headers-strategy`. Otherwise the address is the one of the proxy.
- With WebFlux, the writer runs on a separate thread and may block. The status is `null` if the client went away before the response.

## Single-page applications

If the build output of React, Vue or a similar framework is in `src/main/resources/static`, addresses such as `/orders/1` exist only in the browser, and a reload is answered with 404. Set `web-kit.spa.enabled=true` to answer them with `index.html`:

```yaml
web-kit:
  spa:
    enabled: true
spring:
  web:
    resources:
      cache:
        cachecontrol:
          max-age: 365d   # for files with a hash in their name, such as app.3f2a1c.js
```

- Controllers and files come first. Only what would be a 404 gets the page, and only if the `Accept` header names `text/html`, as browsers do when they open a page. Scripts, styles and `fetch` still get their 404.
- Paths below `/api` and `/actuator` never get the page. Change that with `web-kit.spa.exclude-paths`. Paths whose last part has a dot, such as `/report.pdf`, do not get it either.
- `index.html` is sent with `Cache-Control: no-cache`, whatever is set for the other files. Otherwise browsers would ask for files of the previous version after a deployment.
- Use a prefix such as `/api` for the API. If the frontend and a controller share an address, the controller answers.
- With Spring Security, permit the page and its files, and protect the API: `.requestMatchers("/api/**").authenticated().anyRequest().permitAll()`.
- `index.html` is looked for in `spring.web.resources.static-locations` when the application starts. If it is missing, there is a warning and nothing else changes.
- It is not needed if the frontend is served by nginx, a CDN or its own server.

## Concurrency limits

Spring already limits how many calls of a method run at the same time on one server, so web-kit does not. Add `@EnableResilientMethods` to a configuration class, because Spring Boot does not turn it on:

```java
@ConcurrencyLimit(limit = 3, policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
public byte[] exportExcel() { ... }
```

web-kit answers rejected calls with 503 `SERVICE_UNAVAILABLE`. An `ErrorReporter` is told about them too. Without `policy`, further calls wait instead.

## WebFlux

`web-kit-webflux-spring-boot-starter` has the same features, settings and error responses. The same mistake gets the same JSON as with Spring MVC, except for lists that depend on the framework, such as the media types in the `Accept` header of a 415.

`ErrorReporter`, `@ApiErrors`, `@Idempotent`, `@Audited` and the other classes for applications are the same ones. Only the classes for Spring Security are in the package `io.github.dornol.webkit.webflux`, and are connected like this:

```java
@Bean
SecurityWebFilterChain chain(ServerHttpSecurity http, ServerAuthenticationEntryPoint entryPoint,
        ServerAccessDeniedHandler deniedHandler) {
    return http
            .authorizeExchange(exchanges -> exchanges.anyExchange().authenticated())
            .oauth2ResourceServer(server -> server.jwt(jwt -> { })
                    .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
            .exceptionHandling(handling -> handling
                    .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
            .build();
}
```

For springdoc, use one of its `webflux` starters.

What is different:

- An `ErrorReporter` runs on a thread that serves other requests as well. It must not block.
- Once the first element of a `Flux` has been sent, an error can only end the response. It is still logged, reported and counted. Use `collectList()` if clients need a proper error.
- `Mono.timeout` around a call throws a plain `TimeoutException`, which is answered with 500, because it does not tell what was slow. Set `spring.http.clients.read-timeout` to get 504.
- The error responses, the lines of the request log and the reports have the trace id. For the lines of your own code and of the client log, set `spring.reactor.context-propagation=auto`.
- Bean Validation outside the parameters of controllers, such as in a `@Validated` service, uses the language of the server for its messages.

For `@Idempotent` (its stores and threads are the same for `@RateLimit`):

- When the client goes away, WebFlux stops processing its request. web-kit lets requests with a key finish and stores the response, so a repeated request does not do the work twice.
- The stores block, so web-kit calls them on separate threads. The controller method runs there as well.
- The request body is read as a whole, up to `spring.http.codecs.max-in-memory-size`. Uploads as `PartEvent` are not supported.
- It only works for controller methods, not for functional endpoints.

## Messages and languages

The fixed texts are built in for English and Korean; other languages get English. The language comes from the `LocaleResolver` of the application, by default the `Accept-Language` header.

Override the texts or translate error codes in the `messages.properties` files of the application:

```properties
# messages_ko.properties
web-kit.error.INSUFFICIENT_BALANCE=잔액이 부족합니다
```

| Key | Used for |
| --- | --- |
| `web-kit.error.<code>` | `BusinessException`. Falls back to `ErrorCode.message()`. |
| `web-kit.detail.validation-failed` | Validation failures |
| `web-kit.detail.conflict` | Data conflicts |
| `web-kit.detail.unknown-property` | Unknown fields, such as in `?sort=` |
| `web-kit.detail.server-error` | 5xx |
| `web-kit.detail.unauthorized` | 401 from Spring Security |
| `web-kit.detail.forbidden` | 403 from Spring Security |
| `web-kit.message.type-mismatch` | `errors[].message` when a form value has the wrong type |

Other errors of Spring, such as an unknown address or a number that is not one, have the English texts of Spring. Translate them with the keys of Spring, `problemDetail.` and the class of the exception:

```properties
# messages_ko.properties, for Spring MVC
problemDetail.org.springframework.web.servlet.resource.NoResourceFoundException=페이지를 찾을 수 없습니다
problemDetail.org.springframework.beans.TypeMismatchException=''{0}'' 값의 형식이 올바르지 않습니다
```

WebFlux has classes of its own, such as `org.springframework.web.reactive.resource.NoResourceFoundException`.

- Spring Boot needs the base file `messages.properties`, even an empty one. With only `messages_ko.properties` it ignores the messages.
- Set `spring.messages.fallback-to-system-locale=false`. By default, Spring Boot answers a language without its own file in the language of the server: on a Korean server, an English request would get the text of `messages_ko.properties`.
- Requests without `Accept-Language` get the default language of the server. Set `spring.web.locale` to choose it.

## Testing

`web-kit-test` finds mistakes that the compiler does not see, and shortens tests of error responses:

```kotlin
testImplementation("io.github.dornol:web-kit-test:0.1.0")
```

```java
class ErrorCodesTest {

    @Test
    void codesAreUnique() {
        ErrorCodeAssertions.assertCodesAreUnique("com.example.shop");
    }

    @Test
    void apiErrorsHaveNoTypos() {
        ErrorCodeAssertions.assertApiErrorsExist("com.example.shop");
    }
}
```

Both look through the package and those below it, so they find new enums and controllers by themselves. They do not start the application.

For responses there are checks of the status, the `code` and the content type:

```java
// MockMvc
mvc.perform(get("/orders/999")).andExpect(ProblemResultMatchers.problem(OrderError.ORDER_NOT_FOUND));
mvc.perform(post("/orders")...).andExpect(ProblemResultMatchers.validationFailed("product", "quantity"));

// WebTestClient
client.get().uri("/orders/999").exchange()
        .expectBody().consumeWith(ProblemExpectations.problem(OrderError.ORDER_NOT_FOUND));

// any other client, without the content type
ProblemAssertions.assertProblem(OrderError.ORDER_NOT_FOUND, response.statusCode(), response.body());
```

For errors of web-kit itself, pass the status and the code: `problem(401, "UNAUTHORIZED")`. MockMvc does not perform error dispatches, so test errors from servlet filters with a real server.

## Configuration

IDEs that support Spring Boot complete these settings and show their descriptions.

| Property | Default | Description |
| --- | --- | --- |
| `web-kit.enabled` | `true` | Turns web-kit off. Its Spring Security beans disappear too, so a filter chain that injects them no longer starts. |
| `web-kit.html-errors` | `false` | Shows the error page of the application to browsers instead of JSON |
| `web-kit.spa.enabled` | `false` | Answers unknown addresses with `index.html` when a browser opens them |
| `web-kit.spa.exclude-paths` | `/api/**`, `/actuator/**` | Path patterns that never get `index.html` |
| `web-kit.trace-id.header-name` | `X-Trace-Id` | Name of the trace id header |
| `web-kit.error-reports.interval` | | Reports repeated errors together, once per interval. Without it, every error is reported |
| `web-kit.request-logging.enabled` | `false` | Logs one line per request |
| `web-kit.request-logging.exclude-paths` | `/actuator/**` | Path patterns that are not logged |
| `web-kit.request-logging.slow-threshold` | `1s` | Slower requests are logged as `WARN` |
| `web-kit.request-logging.include-query` | `false` | Logs the query string, with sensitive values masked |
| `web-kit.request-logging.masked-params` | | Parameters to mask in addition to the built-in ones |
| `web-kit.request-logging.include-user` | `false` | Logs the name of the authenticated user |
| `web-kit.client-logging.enabled` | `false` | Logs one line per call to another server |
| `web-kit.client-logging.slow-threshold` | `1s` | Slower calls are logged as `WARN` |
| `web-kit.client-logging.exclude-hosts` | | Hosts whose calls are not logged |
| `web-kit.idempotency.store` | `redis` | `redis`, `jdbc`, or `memory` for development |
| `web-kit.idempotency.ttl` | `24h` | How long responses are kept |
| `web-kit.idempotency.in-progress-ttl` | `5m` | When a request without a result counts as lost |
| `web-kit.rate-limit.store` | `redis` | `redis`, or `memory` to count on each server alone |

## Customizing

- **Your own `@ExceptionHandler` wins.** A `@RestControllerAdvice` of the application comes first, even without `@Order`.
- **A `ResponseEntityExceptionHandler` bean replaces the one of web-kit completely**, including the handling of `BusinessException`.
- An `ErrorCodeMapper` bean gives [exceptions of other libraries](#exceptions-of-other-libraries) an error code, without a handler of its own.
- An `ErrorController` bean of the application replaces the one of web-kit. With WebFlux, an `ErrorWebExceptionHandler` bean does.
- Your own `AuthenticationEntryPoint` or `AccessDeniedHandler` bean replaces the default of the same type.

## Build

```bash
./gradlew build                            # compile and test with Boot 4.0
./gradlew build -PtestBootVersion=4.2.1    # test with another Boot version
./gradlew :samples:shop:bootRun            # run the sample
./gradlew :samples:shop-webflux:bootRun    # run the one for WebFlux
dornguard check                            # code quality rules, see .dornguard.yml
```

[dornguard](https://github.com/dornol/dornguard) is a separate tool and not part of the Gradle build.

CI runs both for every push to `main` and every pull request: the tests with Boot 4.0 on Java 17, 4.1 on Java 21 and 4.2 on Java 25. The tests need Docker.

`docs/PLAN.md`, `docs/PLAN-2.md` and `docs/PLAN-3.md` describe the design (in Korean).

## License

[MIT](LICENSE)
