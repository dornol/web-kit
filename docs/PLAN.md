# web-kit 1차 설계문서

2026년 12월 25일 · @동혁 · 다음 단계는 [PLAN-2.md](PLAN-2.md)

## 목표와 범위

`web-kit`은 Spring Boot 앱의 에러 응답을 `ProblemDetail` 하나로 통일하는 라이브러리다. 1차 배포는 `core`와 `mvc` starter 두 개다.

| 1차에 포함                          | 1차에서 제외            |
| ----------------------------------- | ----------------------- |
| 예외 타입, 전역 예외 처리, `/error` | SSR(view), WebFlux 모듈 |
| 검증 에러 포맷                      | 요청/응답 로깅          |
| 401/403 포맷, 다국어                | 동시 실행 제한          |
| traceId 본문·헤더 노출              | 알림 훅, 메트릭         |
| 메시지 파라미터, 부가 데이터        | 외부 API 예외 자동 변환 |

### 전제

- Java 17 이상, Spring Boot 4.x. 4.0으로 컴파일하고 4.0, 4.1, 4.2의 최신 패치에서 테스트한다. Boot 3은 지원하지 않는다.
- 좌표는 `io.github.dornol:web-kit-*`, 라이선스는 MIT, 배포처는 Maven Central이다.
- 성공 응답은 감싸지 않는다.

## 모듈 구조와 의존성

의존 방향은 starter → core 한쪽뿐이다. 앱의 domain은 core만 참조한다.

```text
web-kit/
├── web-kit-core                      io.github.dornol.webkit.core
└── web-kit-mvc-spring-boot-starter   io.github.dornol.webkit.mvc
```

| 모듈       | 의존성                                                                                                | 규칙                                 |
| ---------- | ----------------------------------------------------------------------------------------------------- | ------------------------------------ |
| core       | 런타임 없음                                                                                           | Spring, Jakarta, SLF4J도 넣지 않는다 |
| mvc        | `api`: core, `spring-boot-starter-webmvc`, jspecify                                                   | 자동설정 포함                        |
| mvc (선택) | `compileOnly`: spring-tx, jakarta.validation, spring-security, spring-security-oauth2-resource-server | classpath에 있을 때만 활성화         |

모든 패키지에 JSpecify `@NullMarked`를 붙이고, null을 허용하는 곳에만 `@Nullable`을 단다. core에서는 `compileOnly`로만 써서 런타임 의존성 0개를 유지한다.

빌드는 Gradle Kotlin DSL을 쓴다. 배포 설정은 기존 `excel-kit` 저장소(<https://github.com/dornol/excel-kit>)의 관례를 따른다.

이름만 예약: `web-kit-view-spring-boot-starter`. 공통 모듈 `web-kit-web`과 `web-kit-webflux-spring-boot-starter`는 [2차](PLAN-2.md#10-webflux-지원)에서 만들었다.

## core API

core는 HTTP를 모른다. 앱은 `ErrorCode`를 enum으로 구현하고 `BusinessException`을 던진다.

```java
public enum ErrorType {
    INVALID, UNAUTHENTICATED, PERMISSION_DENIED, NOT_FOUND,
    CONFLICT, LIMIT_EXCEEDED, EXTERNAL, EXTERNAL_TIMEOUT, INTERNAL
}

public interface ErrorCode {
    ErrorType type();
    String code();     // 예: "ORDER_NOT_FOUND"
    String message();  // 클라이언트에 노출된다. 번역이 없을 때의 기본값
}

public class BusinessException extends RuntimeException {
    public BusinessException(ErrorCode errorCode);
    public BusinessException(ErrorCode errorCode, @Nullable Throwable cause);
    public ErrorCode errorCode();
    public final BusinessException args(@Nullable Object... args);           // 메시지의 {0}
    public final BusinessException data(String key, @Nullable Object value); // 응답에 추가할 값
    public final List<@Nullable Object> args();
    public final Map<String, @Nullable Object> data();
    // getMessage()는 errorCode.message()에 args를 채운 값
}
```

- `ErrorType`은 HTTP 용어를 쓰지 않는 큰 분류다. 구체적인 에러는 앱의 도메인이 `ErrorCode`로 정의한다. 업무 규칙 위반(예: 잔액 부족)은 `CONFLICT`로 분류한다.
- `errorCode`가 null이면 생성 시점에 `NullPointerException`을 던진다.
- `BusinessException`은 상속할 수 있게 둔다.
- `args`가 있을 때만 메시지를 `MessageFormat`으로 처리한다. 패턴이 깨져 있으면 원래 메시지를 그대로 쓴다.
- `data`는 응답의 최상위에 펼친다. 기본 필드(`type`, `title`, `status`, `detail`, `instance`, `code`, `traceId`, `errors`)와 겹치면 무시하고 warn을 남긴다. null은 응답에서 뺀다.

## mvc starter 동작

MVC에서 처리되는 에러, 401/403, `/error`의 응답은 `application/problem+json`이고 `code`를 가진다. HTML을 요청한 브라우저의 `/error`와, 서블릿 컨테이너가 직접 거절한 요청(깨진 HTTP 요청 등)은 대상이 아니다. `traceId`는 MDC에 값이 있을 때만 넣는다.

```json
{
  "title": "Bad Request",
  "status": 400,
  "detail": "요청 값이 올바르지 않습니다",
  "instance": "/orders",
  "code": "VALIDATION_FAILED",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "errors": [{ "field": "quantity", "message": "1 이상이어야 합니다" }]
}
```

### 예외 매핑

| 예외                                                                                                            | status           | code                | detail                               | 로그                               |
| --------------------------------------------------------------------------------------------------------------- | ---------------- | ------------------- | ------------------------------------ | ---------------------------------- |
| `BusinessException`                                                                                             | ErrorType에 따름 | `ErrorCode.code()`  | `ErrorCode.message()`                | 4xx warn, 5xx error + 스택트레이스 |
| `MethodArgumentNotValidException`, `ConstraintViolationException`, `HandlerMethodValidationException`(파라미터) | 400              | `VALIDATION_FAILED` | 고정 문구                            | warn                               |
| `HandlerMethodValidationException`(반환값)                                                                      | 500              | `INTERNAL_ERROR`    | 고정 문구                            | error + 스택트레이스               |
| `OptimisticLockingFailureException`                                                                             | 409              | `CONFLICT`          | 고정 문구                            | warn                               |
| `DataIntegrityViolationException`                                                                               | 409              | `CONFLICT`          | 고정 문구                            | warn + 스택트레이스                |
| `@ResponseStatus`가 붙은 예외                                                                                   | 애노테이션 값    | 기본 코드 표        | 4xx는 `reason`, 5xx는 고정 문구      | 4xx warn, 5xx error + 스택트레이스 |
| 그 밖의 Spring MVC 예외                                                                                         | Spring 기본값    | 기본 코드 표        | 4xx는 Spring 기본값, 5xx는 고정 문구 | 4xx warn, 5xx error + 스택트레이스 |
| 나머지 `Exception`                                                                                              | 500              | `INTERNAL_ERROR`    | 고정 문구                            | error + 스택트레이스               |

ErrorType 매핑: INVALID 400, UNAUTHENTICATED 401, PERMISSION_DENIED 403, NOT_FOUND 404, CONFLICT 409, LIMIT_EXCEEDED 429, EXTERNAL 502, EXTERNAL_TIMEOUT 504, INTERNAL 500.

`ConstraintViolationException`은 서비스 계층의 서버 버그로 날 수도 있지만 구분하지 않고 400으로 처리한다. 이 한계를 README에 적는다.

### 기본 코드 표

`code`는 공개 API다. `HttpStatus` 이름은 Spring 버전에 따라 바뀌므로(예: 413, 422) 쓰지 않고 아래 표를 라이브러리에 상수로 둔다.

| status      | code                     |
| ----------- | ------------------------ |
| 400         | `BAD_REQUEST`            |
| 401         | `UNAUTHORIZED`           |
| 403         | `FORBIDDEN`              |
| 404         | `NOT_FOUND`              |
| 405         | `METHOD_NOT_ALLOWED`     |
| 406         | `NOT_ACCEPTABLE`         |
| 409         | `CONFLICT`               |
| 413         | `CONTENT_TOO_LARGE`      |
| 415         | `UNSUPPORTED_MEDIA_TYPE` |
| 422         | `UNPROCESSABLE_CONTENT`  |
| 429         | `TOO_MANY_REQUESTS`      |
| 500         | `INTERNAL_ERROR`         |
| 502         | `BAD_GATEWAY`            |
| 503         | `SERVICE_UNAVAILABLE`    |
| 504         | `GATEWAY_TIMEOUT`        |
| 그 밖의 4xx | `CLIENT_ERROR`           |
| 그 밖의 5xx | `INTERNAL_ERROR`         |

### errors 규격

`errors`는 `VALIDATION_FAILED`에만 넣는다. 입력값(rejected value)은 노출하지 않고 로그에도 남기지 않는다. 타입 변환 실패는 Spring 기본 메시지에 클래스명과 입력값이 있으므로 고정 문구로 바꾼다.

| 경우                           | `field`                                           |
| ------------------------------ | ------------------------------------------------- |
| 본문 필드                      | 필드 경로. 중첩과 목록은 `items[0].quantity` 형태 |
| 객체 단위 에러                 | 생략하고 `message`만 넣는다                       |
| 메서드 파라미터                | 파라미터 이름                                     |
| 목록 본문의 항목               | `[1].quantity` 형태                               |
| `ConstraintViolationException` | property path에서 메서드 이름을 뺀 나머지         |

### 처리 규칙

- 핸들러는 `ResponseEntityExceptionHandler`를 상속한다. `code`와 `traceId`는 `createResponseEntity`에서 채운다. 이 메서드는 예외 객체를 받지 않으므로 `code`가 이미 있으면 유지하고, 없을 때만 기본 코드 표로 채운다. `instance`도 여기서 요청 경로로 채운다. Spring 7.1(Boot 4.2)부터는 Spring이 채워 주지 않는다.
- `BusinessException`은 status와 상관없이 `ErrorCode.message()`(번역이 있으면 번역)를 `detail`에 넣는다. 그 밖의 5xx와 DB 예외의 `detail`은 고정 문구다. 예외 메시지, SQL, 클래스명을 노출하지 않는다.
- `@ResponseStatus`가 붙은 예외는 다시 던지지 않는다. 다시 던지면 `sendError`를 거쳐 `/error`로 가서 포맷이 깨진다. catch-all에서 애노테이션을 읽어 `ProblemDetail`로 만들고, `reason`이 없으면 `detail`을 생략한다.
- `AccessDeniedException`, `AuthenticationException`은 다시 던져 security 필터가 처리하게 한다. 별도 advice는 만들지 않는다. 앱 advice보다 앞서게 되기 때문이다. 대신 catch-all이 다시 던질 예외 타입 목록(`SecurityFilterExceptions`)을 주입받고, security가 있을 때만 두 타입을 목록에 등록한다. 이 목록을 `@ResponseStatus`보다 먼저 확인한다.
- `@ResponseStatus`, 다시 던질 타입, DB 예외는 최상위 예외만 본다. 다른 예외로 감싸져 있으면 500이다.
- 선택 의존성의 예외(`ConstraintViolationException`, DB 예외)는 핸들러 메서드에 선언하지 않는다. 해당 라이브러리가 없으면 클래스 로딩이 깨진다. catch-all이 조건부로 등록된 매퍼에 위임한다.
- 클라이언트 연결 끊김은 error로 남기지 않는다. `AsyncRequestNotUsableException`은 무시하고, 그 밖의 연결 끊김(`Broken pipe` 등)은 스택트레이스 없이 warn으로 남긴다.

### `/error`

필터에서 난 예외와 `sendError` 호출은 서블릿 컨테이너가 `/error`로 넘긴다. Boot의 `BasicErrorController`를 상속한 `ProblemErrorController`가 JSON 응답만 바꾼다.

- HTML을 요청하면 Boot의 에러 페이지를 그대로 쓴다.
- 앱에 `ErrorController` 빈이 있으면 물러난다.
- 필터에서 던진 `BusinessException`은 `ErrorCode`의 status, code, 메시지로 응답한다. `ServletException`으로 감싼 경우만 안쪽을 본다.
- 그 밖에는 status만 믿는다. 400, 401, 403, 5xx의 `detail`은 고정 문구이고 나머지는 생략한다. 예외 메시지와 `sendError`의 메시지는 노출하지 않는다.
- `instance`는 `/error`가 아니라 원래 요청 경로다.
- `traceId`는 `TraceIdFilter`가 요청에 보관한 값을 쓴다. `/error` 처리 중의 MDC는 비어 있거나, Spring Security의 관측이 새로 만든 다른 traceId를 갖고 있다.
- Security를 쓰는 앱은 `DispatcherType.ERROR`를 허용해야 한다. 아니면 `/error`가 401로 막힌다. README에 적는다.

### 다국어

앱의 `MessageSource`(`messages.properties`)를 먼저 찾고, 없으면 기본 문구를 쓴다. 조회는 mvc가 하고 core는 관여하지 않는다.

| 대상                              | 키                                 | 없을 때               |
| --------------------------------- | ---------------------------------- | --------------------- |
| `BusinessException`               | `web-kit.error.<ErrorCode.code()>` | `ErrorCode.message()` |
| 검증 실패 `detail`                | `web-kit.detail.validation-failed` | 내장 문구             |
| DB 충돌 `detail`                  | `web-kit.detail.conflict`          | 내장 문구             |
| 5xx `detail`                      | `web-kit.detail.server-error`      | 내장 문구             |
| 401 `detail`                      | `web-kit.detail.unauthorized`      | 내장 문구             |
| 403 `detail`                      | `web-kit.detail.forbidden`         | 내장 문구             |
| 타입 변환 실패 `errors[].message` | `web-kit.message.type-mismatch`    | 내장 문구             |
| `@ResponseStatus`의 `reason`      | `reason` 값 자체                   | `reason` 값           |

- 내장 문구는 영어와 한국어다. 그 밖의 언어는 영어로 응답한다. 앱 파일과 겹치지 않게 `web-kit-messages`라는 별도 이름으로 둔다.
- 언어는 앱의 `LocaleResolver`를 따른다. 기본값은 `Accept-Language`이고, 헤더가 없으면 서버의 기본 언어다.
- 검증 메시지와 그 밖의 Spring MVC 예외는 Spring의 메시지 조회(`problemDetail.*` 등)를 그대로 따른다.
- Boot는 기본 파일(`messages.properties`)이 있어야 `MessageSource`를 만든다. `messages_en.properties`만 있으면 동작하지 않는다는 점을 README에 적는다.
- Boot의 기본 설정은 요청 언어의 파일이 없으면 서버 언어의 파일을 쓴다. `spring.messages.fallback-to-system-locale=false`를 README에서 권한다.

### 자동설정

- advice 순서는 `LOWEST_PRECEDENCE`다. 앱이 만든 advice가 먼저 적용되는지 테스트로 확인한다.
- advice 범위는 제한하지 않는다. 그래야 404, 405도 잡힌다. view 모듈을 만들 때 다시 정한다.
- 앱에 `ResponseEntityExceptionHandler` 빈이 있으면 물러난다(`@ConditionalOnMissingBean`). `WebMvcAutoConfiguration`보다 먼저 적용한다. 이때 `BusinessException` 처리를 포함한 핸들러 전체가 빠진다는 점을 README에 적는다.
- `web-kit.enabled=false`로 전체를 끌 수 있다.

### 401/403

- `AuthenticationEntryPoint`와 `AccessDeniedHandler` 빈을 제공한다. code는 기본 코드 표를 따른다. 앱에 같은 타입의 빈이 있으면 해당 빈만 물러난다(`@ConditionalOnMissingBean`).
- `SecurityFilterChain`은 만들지 않는다. 앱이 빈을 직접 연결한다(resource server 설정 포함).
- 본문은 앱에 설정된 JSON 변환기로 쓴다. `code` 등이 `properties` 아래로 중첩되지 않아야 한다.
- 구현 클래스는 `ProblemAuthenticationEntryPoint`와 `ProblemAccessDeniedHandler`다. 기존 구현(delegate)을 감쌀 수 있다. delegate가 status와 `WWW-Authenticate` 헤더를 정하면 그 뒤에 본문을 쓴다. 본문의 `status`는 delegate가 정한 값과 같다.
- delegate가 `sendError`를 호출하면(Basic 인증 등) 응답이 끝나 버린다. 응답을 감싸 `sendError`를 `setStatus`로 바꾼다.
- 기본 delegate는 resource server가 classpath에 있으면 `BearerTokenAuthenticationEntryPoint`와 `BearerTokenAccessDeniedHandler`, 없으면 없음이다. Basic 인증은 앱이 `ProblemResponseWriter` 빈과 delegate를 넘겨 직접 만든다. 로그인 페이지로 redirect하는 구현은 지원하지 않는다.
- `detail`은 고정 문구다. 인증 예외의 메시지는 본문에 노출하지 않는다. security 필터는 Spring MVC보다 앞이므로 언어는 앱의 `LocaleResolver`에 직접 묻는다.

### traceId

- 직접 생성하지 않는다. Micrometer Tracing이 MDC에 넣은 `traceId`를 읽는다.
- 필터가 `X-Trace-Id` 응답 헤더를 붙인다. Boot의 tracing 필터(`HIGHEST_PRECEDENCE + 1`) 뒤, security 필터(기본 `-100`) 앞인 `HIGHEST_PRECEDENCE + 10`에 둔다.
- 헤더 이름은 `web-kit.trace-id.header-name`으로 바꾼다. 성공 응답에도 헤더가 붙는다.

## 작업 순서와 완료 조건

코딩 에이전트는 아래 순서로 작업하고, 단계마다 테스트를 통과시킨다.

1. 멀티모듈 Gradle 프로젝트 생성
2. core 구현과 단위 테스트
3. 예외 핸들러와 자동설정
4. 401/403, traceId 필터
5. README(설치, 사용 예, 설정값)와 LICENSE
6. 배포 설정(Maven Central). 1차 범위에서 미뤘다. 시작할 때 README의 설치 안내도 고친다

### 완료 조건

- [x] 예외 매핑 표의 모든 행을 status, code, detail, content-type까지 검증
- [x] `errors` 규격 표의 모든 행을 검증
- [x] 404, 405, 잘못된 JSON 요청도 같은 포맷으로 응답
- [x] `BusinessException`이 아닌 5xx 응답에 예외 메시지가 없음
- [x] security, resource server, spring-tx, validation이 각각 없는 classpath에서 앱이 기동
- [x] 앱의 자체 advice와 핸들러가 우선함 (`@Order` 없는 advice의 `AccessDeniedException` 처리 포함)
- [x] 인증 실패 401, 권한 부족 403 (`@PreAuthorize` 포함)
- [x] Bearer와 Basic의 401 응답에 `WWW-Authenticate` 헤더와 본문이 모두 있음
- [x] 고정 문구와 `ErrorCode` 메시지가 언어별로 바뀌고, 앱의 메시지가 우선함
- [x] 필터 예외와 `sendError`도 같은 포맷으로 응답하고, HTML 요청은 Boot의 에러 페이지를 유지
- [x] `args`가 기본 메시지와 번역에 채워지고, `data`가 기본 필드를 덮어쓰지 않음
- [x] tracing이 없으면 `traceId`와 헤더를 생략
- [x] core의 런타임 의존성이 0개
- [x] Boot 4.0, 4.1, 4.2에서 테스트 통과 (`./gradlew build -PtestBootVersion=<버전>`)

### 구현하면서 확인할 것

- Boot 4의 자동설정 클래스 패키지와 테스트 starter 이름은 공식 문서로 확인한다.
- 위 설계와 실제 Spring 동작이 다르면 임의로 바꾸지 말고 보고한다.
