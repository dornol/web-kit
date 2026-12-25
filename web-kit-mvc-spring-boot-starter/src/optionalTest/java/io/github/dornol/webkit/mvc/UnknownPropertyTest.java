package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.core.PropertyPath;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class UnknownPropertyTest {

    @Test
    void unknownSortPropertyIsBadRequest(@Autowired MockMvc mvc, CapturedOutput output) throws Exception {
        var request = get("/orders").with(user("kim")).header("Accept-Language", "en");
        assertThat(mvc.perform(request.param("sort", "name")).andReturn().getResponse().getStatus()).isEqualTo(200);

        var response = mvc.perform(get("/orders").with(user("kim")).header("Accept-Language", "en")
                .param("sort", "nothing")).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("\"code\":\"BAD_REQUEST\"",
                "\"detail\":\"The request refers to a field that does not exist\"").doesNotContain("SecretEntity");
        assertThat(output).contains("400 BAD_REQUEST", "SecretEntity");
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {
    }

    record SecretEntity(String name) {
    }

    @RestController
    static class TestController {

        /** Spring Data does the same with a Sort. */
        @GetMapping("/orders")
        String orders(@RequestParam String sort) {
            return PropertyPath.from(sort, SecretEntity.class).getSegment();
        }
    }
}
