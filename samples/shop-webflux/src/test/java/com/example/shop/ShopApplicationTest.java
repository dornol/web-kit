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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/** The same requests as in the sample for Spring MVC get the same answers. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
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
        assertProblem(get("kim", "/actuator/metrics"), 403, "FORBIDDEN");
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
    void failureOfAnotherServerIsNotOurs(CapturedOutput output) throws Exception {
        String location = order("pen", 1).headers().firstValue("Location").orElseThrow();

        HttpResponse<String> response = get("kim", location + "/delivery");

        assertProblem(response, 502, "BAD_GATEWAY");
        String traceId = response.headers().firstValue("X-Trace-Id").orElseThrow();
        // The line for the request is written after the response.
        for (int i = 0; i < 50 && !output.getAll().contains("GET " + location + "/delivery 502 "); i++) {
            Thread.sleep(100);
        }
        assertThat(output)
                .containsPattern(traceId + ".*Call GET http://localhost:9/deliveries/\\d+ failed \\d+ms")
                .contains("ALERT GET " + location + "/delivery failed with BAD_GATEWAY, traceId=" + traceId)
                .containsPattern(traceId + ".*GET " + location + "/delivery 502 \\d+ms user=kim code=BAD_GATEWAY");
        assertThat(get("admin", "/actuator/metrics/web-kit.errors?tag=code:BAD_GATEWAY").statusCode()).isEqualTo(200);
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

    @Test
    void addressesOfTheFrontendSurviveAReload() throws Exception {
        for (String path : new String[] {"/", "/pages/orders/1"}) {
            HttpResponse<String> page = send(request(null, path).header("Accept", "text/html"));
            assertThat(page.statusCode()).isEqualTo(200);
            assertThat(page.body()).contains("<script src=\"/app.js\">");
        }
        assertProblem(send(request(null, "/pages/gone.js").header("Accept", "*/*")), 404, "NOT_FOUND");
        assertProblem(send(request("kim", "/nowhere").header("Accept", "application/json")), 404, "NOT_FOUND");
    }
}
