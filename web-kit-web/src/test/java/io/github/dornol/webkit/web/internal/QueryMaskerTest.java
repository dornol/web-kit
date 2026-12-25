package io.github.dornol.webkit.web.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class QueryMaskerTest {

    @ParameterizedTest
    @CsvSource({"page=1&size=20, page=1&size=20", "password=a&page=1, password=***&page=1",
            "PassWord=a, PassWord=***", "pass%77ord=a, pass%77ord=***", "token=a=b, token=***",
            "ssn=1&Ssn=2, ssn=***&Ssn=***", "flag&token=, flag&token=***", "%zz=a, %zz=a", "a=1&a=2, a=1&a=2"})
    void masksSensitiveValuesOnly(String query, String expected) {
        assertThat(new QueryMasker(List.of("SSN")).mask(query)).isEqualTo(expected);
    }
}
