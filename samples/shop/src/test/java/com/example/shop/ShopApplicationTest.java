package com.example.shop;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/** Uses web-kit like an application does, with all features turned on together. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {"shop.export-duration=1s",
        "shop.delivery-check-interval=2s", "web-kit.error-reports.interval=1s"})
@ExtendWith(OutputCaptureExtension.class)
class ShopApplicationTest {

    @LocalServerPort
    int port;

    final HttpClient client = HttpClient.newHttpClient();

    private HttpRequest.Builder request(String user, String path) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json").header("Accept-Language", "en");
        return user == null ? builder : builder.header("Authorization",
                "Basic " + Base64.getEncoder().encodeToString((user + ":pw").getBytes()));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String user, String path) throws Exception {
        return send(request(user, path));
    }

    private HttpResponse<String> order(String product, int quantity) throws Exception {
        return send(request("kim", "/orders").POST(BodyPublishers.ofString(
                "{\"product\":\"" + product + "\",\"quantity\":" + quantity + "}")));
    }

    private static void assertProblem(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo(code);
        assertThat(JsonPath.<String>read(response.body(), "$.traceId"))
                .isEqualTo(response.headers().firstValue("X-Trace-Id").orElseThrow());
    }

    @Test
    void everyKindOfErrorHasTheSameFormat() throws Exception {
        String location = order("pen", 1).headers().firstValue("Location").orElseThrow();

        assertProblem(order("", 0), 400, "VALIDATION_FAILED");
        assertProblem(order("car", 1), 404, "PRODUCT_NOT_FOUND");
        assertProblem(get(null, location), 401, "UNAUTHORIZED");
        assertProblem(get("lee", location), 403, "NOT_YOUR_ORDER");
        assertProblem(get("kim", "/orders/export"), 403, "FORBIDDEN");
        assertProblem(get("kim", "/nowhere"), 404, "NOT_FOUND");
        assertThat(get("kim", location).statusCode()).isEqualTo(200);
    }

    @Test
    void outOfStockIsTranslatedAndHasData() throws Exception {
        HttpResponse<String> english = order("book", 99);
        HttpResponse<String> korean = send(request("kim", "/orders").setHeader("Accept-Language", "ko")
                .POST(BodyPublishers.ofString("{\"product\":\"book\",\"quantity\":99}")));

        assertProblem(english, 409, "OUT_OF_STOCK");
        assertThat(JsonPath.<Integer>read(english.body(), "$.available")).isEqualTo(10);
        assertThat(JsonPath.<String>read(english.body(), "$.detail")).isEqualTo("Only 10 left");
        assertThat(JsonPath.<String>read(korean.body(), "$.detail")).isEqualTo("재고가 10개뿐입니다");
    }

    @Test
    void repeatedPaymentIsAnsweredFromTheStore() throws Exception {
        int id = JsonPath.read(order("pen", 1).body(), "$.id");
        String key = UUID.randomUUID().toString();

        HttpResponse<String> first = pay(id, key);
        HttpResponse<String> second = pay(id, key);

        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(second.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertProblem(pay(id, UUID.randomUUID().toString()), 409, "ALREADY_PAID");
        assertProblem(pay(id, null), 400, "IDEMPOTENCY_KEY_REQUIRED");
    }

    private HttpResponse<String> pay(int orderId, String key) throws Exception {
        HttpRequest.Builder request = request("kim", "/payments")
                .POST(BodyPublishers.ofString("{\"orderId\":" + orderId + "}"));
        return send(key != null ? request.header("Idempotency-Key", key) : request);
    }

    @Test
    void secondExportIsRejectedAndReported(CapturedOutput output) throws Exception {
        var first = client.sendAsync(request("admin", "/orders/export").build(), BodyHandlers.ofString());
        Thread.sleep(300);
        HttpResponse<String> second = get("admin", "/orders/export");

        assertProblem(second, 503, "SERVICE_UNAVAILABLE");
        assertThat(first.get(5, TimeUnit.SECONDS).body()).startsWith("id,product,quantity,paid\n");
        String traceId = second.headers().firstValue("X-Trace-Id").orElseThrow();
        assertThat(output).contains("ALERT GET /orders/export failed with SERVICE_UNAVAILABLE, 1 times, traceId=" + traceId)
                .containsPattern(traceId + ".*GET /orders/export 503 \\d+ms user=admin code=SERVICE_UNAVAILABLE");
        assertThat(get("admin", "/actuator/metrics/web-kit.errors?tag=code:SERVICE_UNAVAILABLE").statusCode())
                .isEqualTo(200);
    }

    @Test
    void couponsCannotBeGuessed() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertProblem(get("lee", "/coupons/GUESS" + i), 404, "COUPON_NOT_FOUND");
        }
        HttpResponse<String> rejected = get("lee", "/coupons/WELCOME10");
        assertProblem(rejected, 429, "TOO_MANY_REQUESTS");
        assertThat(rejected.headers().firstValue("Retry-After")).isPresent();
        assertThat(get("kim", "/coupons/WELCOME10").body()).contains("\"discountPercent\":10");
    }

    @Test
    void failureOfAnotherServerIsNotOurs(CapturedOutput output) throws Exception {
        String location = order("pen", 1).headers().firstValue("Location").orElseThrow();

        assertProblem(get("kim", location + "/delivery"), 502, "BAD_GATEWAY");

        assertThat(output).containsPattern("Call GET http://localhost:9/deliveries/\\d+ failed \\d+ms")
                .contains("ALERT GET " + location + "/delivery failed with BAD_GATEWAY");
    }

    @Test
    void failedTaskIsReported(CapturedOutput output) throws Exception {
        for (int i = 0; i < 50 && !output.getAll().contains("DeliveryClient.check failed with"); i++) {
            Thread.sleep(100);
        }
        assertThat(output.getAll()).contains("ALERT com.example.shop.web.DeliveryClient.check failed with "
                + "org.springframework.web.client.ResourceAccessException");
    }

    @Test
    void browsersSeePagesAndOtherClientsJson() throws Exception {
        int id = JsonPath.read(order("pen", 3).body(), "$.id");
        assertThat(page("kim", "/").body()).contains("pen x 3", "/pages/orders/" + id);
        assertThat(page("kim", "/pages/orders/" + id).body()).contains("Order " + id, "Not paid");

        assertErrorPage(page("kim", "/pages/orders/999999"), 404, "ORDER_NOT_FOUND");
        assertErrorPage(page("lee", "/pages/orders/" + id), 403, "NOT_YOUR_ORDER");
        assertErrorPage(page("kim", "/orders/export"), 403, "FORBIDDEN");
        HttpResponse<String> login = page(null, "/");
        assertErrorPage(login, 401, "UNAUTHORIZED");
        assertThat(login.headers().firstValue("WWW-Authenticate").orElseThrow()).startsWith("Basic realm=\"shop\"");

        assertProblem(get("kim", "/pages/orders/999999"), 404, "ORDER_NOT_FOUND");
    }

    private HttpResponse<String> page(String user, String path) throws Exception {
        return send(request(user, path).header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8"));
    }

    private static void assertErrorPage(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/html");
        assertThat(response.body()).contains("<h1>" + status + "</h1>", code,
                response.headers().firstValue("X-Trace-Id").orElseThrow());
    }

    @Test
    void documentIsClosedWithoutTheLocalProfile() throws Exception {
        assertProblem(get(null, "/v3/api-docs"), 404, "NOT_FOUND");
        assertProblem(get(null, "/swagger-ui/index.html"), 404, "NOT_FOUND");
    }

    @Test
    void domainOnlyKnowsTheCoreOfWebKit() throws Exception {
        try (var files = Files.list(Path.of("src/main/java/com/example/shop/domain"))) {
            assertThat(files).isNotEmpty().allSatisfy(file -> assertThat(Files.readAllLines(file))
                    .filteredOn(line -> line.startsWith("import "))
                    .allMatch(line -> line.matches("import (java\\.|io\\.github\\.dornol\\.webkit\\.core\\.).*")));
        }
    }

    @Test
    void paymentsAreAudited(CapturedOutput output) throws Exception {
        int id = JsonPath.read(order("pen", 1).body(), "$.id");
        pay(id, UUID.randomUUID().toString());
        pay(id, UUID.randomUUID().toString());

        String expected = "AUDIT order.pay by kim from 127.0.0.1: /payments ";
        for (int i = 0; i < 50 && !output.getAll().contains(expected + "409"); i++) {
            Thread.sleep(100);
        }
        assertThat(output).contains(expected + "200, code=null", expected + "409, code=ALREADY_PAID");
    }
}
