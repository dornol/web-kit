package io.github.dornol.webkit.web.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RateLimitGuardTest {

    @ParameterizedTest
    @CsvSource({"192.0.2.1, 192.0.2.1", "2001:db8:1:2:3:4:5:6, 20010db800010002", "2001:db8:1:2::9, 20010db800010002",
            "[2001:db8:1:3::9], 20010db800010003", "fe80::1%lo0, fe80000000000000", "::ffff:192.0.2.1, 192.0.2.1",
            "un:known, un:known"})
    void addressesOfOneIpv6NetworkCountAsOne(String address, String expected) {
        assertThat(RateLimitGuard.network(address)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"0, 1", "1, 1", "1000, 1", "1001, 2", "59999, 60"})
    void retryAfterIsRoundedUp(long millis, String expected) {
        assertThat(new RateLimitException(Duration.ofMillis(millis)).getHeaders().getFirst("Retry-After"))
                .isEqualTo(expected);
    }

    @Test
    void textFollowsTheLocaleOfTheResponse() {
        var exception = new RateLimitException(Duration.ofSeconds(1));
        assertThat(exception.updateAndGetBody(null, Locale.KOREAN).getDetail()).startsWith("요청이 너무 많습니다");
        assertThat(exception.updateAndGetBody(null, Locale.ENGLISH).getDetail()).startsWith("There have been too many");
    }
}
