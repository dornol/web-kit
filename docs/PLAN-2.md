# web-kit 2차 설계문서

2026년 12월 25일 · 1차 설계는 [PLAN.md](PLAN.md)

## 목표와 범위

에러 응답 통일 위에, 서비스마다 반복해서 만드는 웹 기능을 더한다. 1차와 같이 Boot 4.0, 4.1, 4.2에서 테스트한다.

| 순서 | 기능                  | 패키지                         | 켜지는 조건                            |
| ---- | --------------------- | ------------------------------ | -------------------------------------- |
| 1    | 에러 알림 훅과 메트릭 | `web`                          | `ErrorReporter` 빈, Micrometer         |
| 2    | 요청 로깅             | `mvc.logging`, `webflux`       | `web-kit.request-logging.enabled=true`         |
| 3    | OpenAPI 에러 문서화   | `web.openapi`                  | springdoc                              |
| 4    | 중복 요청 방지        | `web.guard`, `mvc.guard`, `webflux` | `@Idempotent`를 붙인 API          |
| 5    | 외부 호출 실패, 정렬  | `web.internal`                 | 자동                                   |
| 6    | 백그라운드 에러 알림  | `web.task`                     | `TaskErrorReporter` 빈                 |
| 7    | 외부 호출 로깅        | `web.logging`                  | `web-kit.client-logging.enabled=true`  |
| 8    | 중복 요청 DB 저장소   | `web.guard`                    | `web-kit.idempotency.store=jdbc` |
| 9    | HTML 에러 페이지      | `mvc`, `webflux`               | `web-kit.html-errors=true`             |
| 10   | WebFlux 지원          | `webflux`                      | WebFlux 스타터                         |
| 11   | 반복되는 알림 묶기    | `web.internal`                 | `web-kit.error-reports.interval`              |
| 12   | 요청 횟수 제한        | `web.guard`, `mvc.guard`, `webflux` | `@RateLimit`를 붙인 API           |

1번이 요청에 남기는 에러 `code`를 2번이 쓰므로 이 순서로 한다. 단계마다 테스트와 README를 함께 끝낸다.

### 기능별로 모듈을 나누지 않는다

주로 직접 관리하는 프로젝트에서 쓰므로 기능마다 모듈을 만들지 않는다. MVC와 WebFlux만 스타터를 나눈다([10번](#10-webflux-지원)). 대신 아래를 지킨다.

- 새 필수 의존성을 추가하지 않는다. Redis, springdoc, Micrometer는 `compileOnly`로 두고 앱에 있을 때만 켠다.
- 기존 앱의 동작을 바꾸는 기능은 설정이나 애노테이션으로 켠다. 예외는 OpenAPI 문서를 기본으로 닫는 것이다.
- 기능별로 패키지를 나누고 서로의 클래스를 직접 참조하지 않는다. 공개 클래스는 최소로 둔다.
- 웹이 아닌 곳에서도 쓸 기능이나 무거운 필수 의존성이 생기면 그때 모듈을 나눈다. `web-kit-core`는 계속 분리한다.

## 1. 에러 알림 훅과 메트릭

앱이 `ErrorReporter` 빈을 만들면 5xx마다 호출한다. Slack 전송 같은 구현은 앱의 몫이다.

```java
public interface ErrorReporter {
    void report(ErrorReport report);
}

public record ErrorReport(int status, String code, @Nullable Throwable exception,
        String method, String path, @Nullable String traceId) {
}
```

- 대상은 5xx다. 4xx와 클라이언트 연결 끊김은 부르지 않는다. `/error`로 온 5xx도 부르되, 한 요청에 한 번만 부른다.
- 요청 스레드에서 동기로 부른다. 오래 걸리는 전송은 앱이 비동기로 처리한다.
- 훅이 던진 예외는 warn으로 남기고 무시한다. 에러 응답은 그대로 나간다.
- 쿼리 문자열은 넘기지 않는다. 개인정보나 토큰이 들어 있을 수 있다.

`ErrorReporter`와 `ErrorReport`는 공개 타입이다. HTML로 응답한 5xx도 알린다.

메트릭은 `MeterRegistry`가 있을 때 카운터 `web-kit.errors`를 올린다. 태그는 `code`와 `status`이고 4xx도 센다. 경로는 태그로 넣지 않는다. 값이 무한히 늘 수 있고, Boot의 `http.server.requests`에 이미 있다. 끄려면 Boot의 `management.metrics.enable.web-kit=false`를 쓴다.

## 2. 요청 로깅

요청이 끝날 때 한 줄을 남긴다.

```text
POST /orders 409 35ms code=OUT_OF_STOCK
```

`traceId`는 Boot가 로그 앞부분에 이미 찍으므로 다시 넣지 않는다. JSON 로그를 쓰는 앱을 위해 같은 값을 key-value로도 남긴다.

| 설정                             | 기본값         | 설명                            |
| -------------------------------- | -------------- | ------------------------------- |
| `web-kit.request-logging.enabled`        | `false`        | 켜기                            |
| `web-kit.request-logging.exclude-paths`  | `/actuator/**` | 남기지 않을 경로                |
| `web-kit.request-logging.slow-threshold` | `1s`           | 넘으면 warn. 그 밖에는 info     |
| `web-kit.request-logging.include-query`  | `false`        | 쿼리 문자열 포함                |
| `web-kit.request-logging.masked-params`  | 없음           | 값을 `***`로 가릴 파라미터 추가 |
| `web-kit.request-logging.include-user`   | `false`        | 로그인 사용자 이름 포함         |

- `password`, `token`, `access_token`, `refresh_token`, `id_token`, `secret`, `client_secret`, `api_key`, `apikey`, `code`, `state`는 항상 가린다. `masked-params`는 여기에 더하는 이름이다. 설정을 바꾸다가 기본값이 빠지는 일을 막는다. 이름 전체가 같을 때만 가리고 대소문자는 구분하지 않는다.
- 필터에서 난 에러는 `/error` 처리가 끝난 뒤에 남긴다. 그래야 최종 status와 `code`가 나온다.
- 사용자 이름은 인터셉터가 요청에 보관한다. 로깅 필터는 security 필터보다 바깥이라 직접 볼 수 없다.
- 경로 자체에 있는 비밀값(`/reset/{token}`)은 가리지 못한다. README에 적는다.
- 요청·응답 본문과 헤더는 남기지 않는다. 개인정보와 메모리 문제가 있어 이번 범위에서 뺀다.
- 비동기 응답은 실제로 끝난 시점에 한 번만 남긴다.
- 경로의 줄바꿈 문자는 바꿔서 남긴다. 가짜 로그 줄을 끼워 넣지 못하게 한다.

## 3. OpenAPI 에러 문서화

springdoc이 만드는 문서에 에러 응답을 더한다.

### 공개 여부

springdoc은 의존성만 추가해도 `/v3/api-docs`와 Swagger UI를 연다. API 목록과 에러 코드가 노출되므로 운영에서는 닫혀 있어야 한다.

- 의존성으로 springdoc이나 Swagger UI를 끌어오지 않는다. 앱이 고른다.
- 앱이 `springdoc.api-docs.enabled`를 정하지 않으면 **web-kit이 `false`를 기본값으로 넣는다.** 앱의 설정이 항상 우선한다.
- 닫은 이유와 여는 방법을 기동 로그에 info로 한 번 남긴다.
- README는 `local`, `dev` 프로필에서만 여는 예를 싣는다.

### 문서 내용

| 응답                        | 넣는 방법                         |
| --------------------------- | --------------------------------- |
| 에러 본문의 공통 스키마     | 자동                              |
| 500                         | 자동                              |
| 400 `VALIDATION_FAILED`     | 검증 애노테이션이 있는 API에 자동 |
| 도메인 에러(`OUT_OF_STOCK`) | `@ApiErrors`를 붙인 API           |
| 중복 요청 방지 에러 3개     | `@Idempotent`를 붙인 API에 자동   |

어떤 `BusinessException`을 던지는지는 코드만 보고 알 수 없으므로 앱이 적어야 한다.

```java
@ApiErrors(type = StockError.class, codes = {"OUT_OF_STOCK", "PRODUCT_NOT_FOUND"})
@PostMapping("/orders")
OrderResponse order(@Valid @RequestBody OrderRequest request) { ... }
```

- `type`은 `ErrorCode`를 구현한 enum이다. `codes`를 생략하면 전부 넣는다.
- `codes`에는 응답에 나가는 `code()` 값을 적는다. enum이 여럿이면 애노테이션을 반복한다.
- 앱이 `@ApiResponse`로 직접 적은 응답에는 자동 에러를 넣지 않는다.
- 앱이 예외 처리기를 교체하면 응답 모양이 달라질 수 있으므로 문서에도 넣지 않는다.
- 없는 이름을 적으면 문서를 만들 때 실패한다. 오타가 조용히 묻히지 않는다.
- 같은 status의 에러가 여럿이면 응답 하나에 예시를 여러 개 넣는다.
- springdoc은 Boot 버전마다 맞는 버전이 다르다. `compileOnly`로 두고 앱이 버전을 고른다. Boot 4.0은 3.0.3, 4.1은 3.2.0, 4.2는 3.3.1로 테스트한다. 3.2.1은 Boot 4.2 기준이라 4.1에서 쓰면 버전이 섞인다.

## 4. 중복 요청 방지

`@Idempotent`를 붙인 API는 같은 `Idempotency-Key`의 요청을 한 번만 처리하고, 다시 오면 저장한 응답을 돌려준다.

```java
@Idempotent
@PostMapping("/payments")
PaymentResponse pay(@RequestBody PaymentRequest request) { ... }
```

| 상황                    | 응답                           |
| ----------------------- | ------------------------------ |
| 처음 온 키              | 처리하고 응답을 저장           |
| 끝난 키, 같은 요청      | 저장한 응답                    |
| 처리 중인 키            | 409 `IDEMPOTENCY_IN_PROGRESS`  |
| 같은 키인데 본문이 다름 | 422 `IDEMPOTENCY_KEY_REUSED`   |
| 키가 없음               | 400 `IDEMPOTENCY_KEY_REQUIRED` |

- 키는 사용자, 메서드, 경로와 묶어 저장한다. 다른 사용자의 응답을 받을 수 없다.
- 2xx, 3xx, 4xx는 저장한다. 5xx와 일시적인 408, 425, 429는 저장하지 않고 같은 키로 다시 시도할 수 있게 한다.
- 같은 Redis를 쓰는 서비스는 `spring.application.name`으로 구분한다.
- 저장한 응답에는 `Idempotency-Replayed: true`를 붙인다. `Set-Cookie`는 저장하지 않는다.
- 앱의 인터셉터보다 뒤에서 동작한다. 권한을 검사하는 인터셉터를 건너뛰지 않는다.
- `@Idempotent`를 쓰는데 저장소가 없으면 기동하지 않는다.
- 저장 기간은 24시간, 처리 중 상태의 만료는 5분이 기본값이다. 서버가 죽어도 키가 영원히 잠기지 않는다.
- 저장소는 `IdempotencyStore` 인터페이스다. Redis 구현을 제공한다. DB 구현은 8번에 있다. 메모리 구현은 서버가 한 대인 개발·테스트용이고, `web-kit.idempotency.store=memory`로 직접 골라야만 쓴다.
- 저장소에 연결할 수 없으면 처리하지 않고 503으로 응답한다. 중복 결제보다 실패가 낫다.
- 응답 본문이 저장소에 남으므로 개인정보에 주의하라고 README에 적는다.

**완전한 보장은 아니다.** 업무 처리를 커밋한 직후 응답을 저장하기 전에 서버가 죽으면, 만료 뒤의 재시도가 한 번 더 처리될 수 있다. 결제처럼 중요한 업무는 DB unique 제약을 함께 둔다.

## 5. 외부 호출 실패와 잘못된 정렬

`RestClient`, `RestTemplate`의 실패를 우리 서버의 버그와 구분한다.

- 시간 초과는 504, 연결 실패와 상대 서버의 5xx는 502다.
- 상대 서버의 4xx는 500으로 둔다. 우리가 요청을 잘못 만든 경우가 많다. 의미 있는 4xx는 앱이 `BusinessException`으로 바꾼다.
- 응답 본문을 읽다가 끊기면 `ResourceAccessException`이 아니므로 원인이 네트워크 `IOException`인지 본다. JDK 클라이언트는 이때 시간 초과를 구분해 주지 않아 502가 된다.
- `WebClient`는 다루지 않는다.

Spring Data의 `PropertyReferenceException`은 400이다. `@Query`에 붙인 잘못된 정렬은 쿼리를 잘못 쓴 것과 구분할 수 없어 500으로 둔다.

## 6. 백그라운드 에러 알림

`TaskErrorReporter` 빈이 있으면 `@Scheduled`와 `void` `@Async`의 실패를 알린다. 요청 정보가 없으므로 `ErrorReporter`와 나눈다.

- 스케줄러의 `ErrorHandler`를 바꾸지 않고 `TaskScheduler`를 감싼다. `ErrorHandler`를 바꾸면 한 번만 도는 작업의 예외가 숨는다. 예외는 알린 뒤 다시 던지므로 로그와 다음 실행이 그대로다.
- Spring은 `AsyncConfigurer`를 하나만 허용한다. 앱에 있으면 등록하지 않고, 앱이 web-kit의 `AsyncUncaughtExceptionHandler`를 가져다 쓴다.
- `@Async`의 인자는 넘기지 않는다. 개인정보가 들어 있을 수 있다.

## 7. 외부 호출 로깅

Boot의 `RestClientCustomizer`, `RestTemplateCustomizer`로 인터셉터를 넣어 호출마다 한 줄을 남긴다. 쿼리 문자열에는 API 키가 흔히 들어가므로 설정으로도 켤 수 없게 한다. 경로에 비밀값이 있는 서비스는 호스트 단위로 제외한다.

## 8. 중복 요청 DB 저장소

- 테이블은 앱이 만든다. 없으면 기동하지 않는다. Flyway 등이 먼저 돌 수 있게 모든 빈을 만든 뒤에 확인한다.
- DB마다 다른 upsert 문법 대신 기본 키 충돌과 조건부 UPDATE로 한 요청만 이기게 한다. PostgreSQL과 MySQL에서 테스트한다.
- 문장마다 별도의 짧은 트랜잭션을 쓴다. 앱의 트랜잭션이나 풀의 auto-commit 설정에 영향을 받지 않는다.
- 만료된 행은 1분에 한 번, 요청 처리 중에 500건까지 기본 키로 지운다.

## 9. HTML 에러 페이지

Thymeleaf처럼 화면을 만드는 앱에서 브라우저에 JSON 대신 에러 페이지를 보여 준다.

- `Accept`에 `text/html`이 JSON보다 먼저 있으면 화면 요청으로 본다. `*/*`는 스크립트로 보고 JSON으로 응답한다. 컨트롤러 종류로 나누지 않는 이유는 404처럼 컨트롤러가 없는 에러가 있기 때문이다.
- 직접 그리지 않고 `sendError`로 `/error`에 넘긴다. 템플릿을 고르는 규칙은 Boot의 것을 그대로 쓴다.
- 템플릿에 `detail`, `code`, `traceId`와 부가 데이터를 넘긴다. 부가 데이터는 기존 값을 덮어쓰지 않는다.
- API 서버의 동작이 바뀌지 않도록 기본은 끈다.

## 10. WebFlux 지원

| 모듈 | 내용 |
| --- | --- |
| `web-kit-web` | 서블릿도 WebFlux도 모르는 공통 코드. 앱이 쓰는 타입은 `webkit.web` 아래에, 스타터끼리 쓰는 코드는 `webkit.web.internal`에 둔다 |
| `web-kit-mvc-spring-boot-starter` | 서블릿 필터, 인터셉터, `/error`, HTML 에러 페이지 |
| `web-kit-webflux-spring-boot-starter` | `WebFilter`, `WebExceptionHandler`, `HandlerAdapter` |

Boot는 webmvc와 webflux가 함께 있으면 서블릿 앱으로 띄운다. 그래서 스타터를 나눌 수밖에 없다.

- **에러 응답**: `ErrorWebExceptionHandler` 하나로 처리한다. 컨트롤러 예외도 아무도 처리하지 않으면 여기까지 오고, 앱의 `@ExceptionHandler`와 Security는 그 안쪽에서 먼저 처리한다. `ResponseEntityExceptionHandler`를 상속한 advice는 필요 없다.
- **같은 JSON**: Spring이 스택마다 다르게 적은 문구는 MVC에 맞춘다. 같은 컨트롤러를 두 스타터로 띄워 응답을 비교하는 테스트(`parityTest`)로 확인한다.
- **`traceId`**: MDC 대신 요청의 관측(observation)에서 꺼낸다. 스레드가 바뀌어도 값이 같다.
- **요청 로깅**: 에러 응답은 모든 필터의 바깥에서 만들어지므로, 최종 status를 알 수 있는 `HttpHandler` 바깥에서 남긴다.
- **중복 요청 방지**: WebFlux에는 인터셉터가 없어서 컨트롤러를 부르는 `HandlerAdapter` 앞에 하나를 더 둔다. 클라이언트가 끊겨도 처리를 끝내고 응답을 저장한다. 중간에 멈추면 재시도 때 두 번 처리되기 때문이다.
- **저장소**: 논블로킹 저장소를 따로 만들지 않고, 기존 저장소를 `boundedElastic` 스레드에서 부른다. 저장소 종류와 `IdempotencyStore` 인터페이스가 하나로 유지된다.

## 11. 반복되는 알림 묶기

DB가 죽으면 모든 요청이 실패하고 알림도 요청 수만큼 간다. `web-kit.error-reports.interval`을 정하면 첫 에러는 바로 알리고, 같은 에러는 간격마다 한 번 건수(`count`)와 함께 알린다.

- **같은 에러**: `code`, 근본 예외의 종류, JDK 밖에서 처음 던져진 위치가 같은 것. 경로로 나누면 DB 장애 하나가 API 수만큼 알림이 되고, 예외 종류만 보면 서로 다른 버그가 묻힌다.
- 에러가 멈춰도 마지막 건수가 전달되도록 타이머로 보낸다. 서버를 끄면 기다리던 건수는 버린다. 로그에는 모두 남는다.
- `TaskErrorReporter`에도 똑같이 적용한다. 메트릭은 묶지 않는다.

## 12. 요청 횟수 제한

`@RateLimit(requests = 5, per = "1m")`을 붙인 API는 한도를 넘으면 429와 `Retry-After`로 응답한다. 다른 기준으로 세려면 `RateLimiter`를 주입받아 부른다.

- **기준**: 로그인한 사용자, 없으면 IP. IPv6는 한 사람이 `/64`를 통째로 가지므로 `/64`로 센다.
- **세는 방법**: 첫 요청부터 시작하는 고정 구간. 경계에서 최대 두 배까지 통과할 수 있지만, 저장소에 숫자 하나만 두면 된다.
- **저장소 장애**: 통과시킨다. `@Idempotent`와 반대인데, 제한 때문에 모두를 막는 쪽이 더 큰 장애이기 때문이다.
- **순서**: 중복 요청 방지보다 먼저 검사한다. 거절된 요청이 `Idempotency-Key`를 쓰지 않는다.
- **저장소**: Redis와 메모리. DB는 요청마다 쓰기가 생기므로 제공하지 않는다.
- 저장소가 없거나 애노테이션의 값이 잘못되면 기동하지 않는다.

## 하지 않는 것

- 요청·응답 본문 로깅
- 동시 실행 제한. 서버 한 대 안의 제한은 Spring 7의 `@ConcurrencyLimit`을 쓰고, web-kit은 거절된 호출을 503으로 응답하기만 한다. 횟수 제한은 12번에 있다
- 배포 설정과 CI (미룸)

## 완료 조건

- [x] 훅은 5xx에서 한 번만 불리고, 훅이 실패해도 응답이 같다
- [x] `MeterRegistry`가 없는 앱이 기동한다
- [x] 요청 로그에 가려야 할 값이 나오지 않고, 비동기 응답도 한 줄이다
- [x] 설정이 없으면 `/v3/api-docs`가 404이고, 앱이 켜면 에러 응답이 문서에 나온다
- [x] 같은 키로 동시에 보낸 요청 중 하나만 처리된다
- [x] 다른 사용자의 저장된 응답을 받을 수 없다
- [x] 외부 서버가 죽으면 502, 느리면 504이고 상대 서버의 응답 내용이 나가지 않는다
- [x] 스케줄 작업이 실패하면 알리고, 다음 실행은 그대로 돈다
- [x] 외부 호출 로그에 쿼리 문자열이 나오지 않는다
- [x] PostgreSQL과 MySQL에서 동시에 온 같은 키 중 하나만 처리된다
- [x] 브라우저는 에러 페이지를, 스크립트는 JSON을 받고, 두 경우의 status와 알림이 같다
- [x] 새 기능을 켜지 않은 앱의 동작과 필수 의존성이 그대로다
- [x] 같은 에러에 MVC와 WebFlux가 같은 JSON을 응답한다
- [x] WebFlux에서 처리 중에 클라이언트가 끊겨도 한 번만 처리되고, 재시도가 저장된 응답을 받는다
- [x] 같은 에러가 반복되면 첫 번째와 간격마다 한 번만 알리고, 건수가 맞다
- [x] 한도를 넘은 요청은 처리되지 않고, MVC와 WebFlux의 응답이 같다
- [x] Boot 4.0, 4.1, 4.2에서 테스트 통과
