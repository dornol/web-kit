package io.github.dornol.webkit.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.RecordComponent;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;

/** IDEs complete the settings from a file that is written by hand, so nothing may be missing in it. */
class ConfigurationMetadataTest {

    private static final Path FILE =
            Path.of("src/main/resources/META-INF/additional-spring-configuration-metadata.json");

    private final String metadata = read(FILE);

    private static String read(Path file) {
        try {
            return Files.readString(file);
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private Map<String, Map<String, Object>> properties() {
        Map<String, Map<String, Object>> result = new TreeMap<>();
        List<Map<String, Object>> properties = JsonPath.read(metadata, "$.properties");
        properties.forEach(property -> result.put((String) property.get("name"), property));
        assertThat(result).hasSameSizeAs(properties);
        return result;
    }

    @Test
    void containsEverySettingOfTheClassesWithItsTypeAndDefault() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(ConfigurationProperties.class));
        var classes = scanner.findCandidateComponents("io.github.dornol.webkit");
        assertThat(classes).hasSizeGreaterThanOrEqualTo(4);

        Map<String, Map<String, Object>> properties = properties();
        for (var definition : classes) {
            Class<?> type = ClassUtils.resolveClassName(definition.getBeanClassName(), null);
            String prefix = type.getAnnotation(ConfigurationProperties.class).value();
            RecordComponent[] components = type.getRecordComponents();
            // The annotation is only on the parameters of the constructor.
            var parameters = type.getDeclaredConstructors()[0].getParameters();
            for (int i = 0; i < components.length; i++) {
                String name = prefix + "." + components[i].getName().replaceAll("([A-Z])", "-$1").toLowerCase();
                assertThat(properties).containsKey(name);
                Map<String, Object> property = properties.get(name);
                Class<?> raw = components[i].getType();
                assertThat(property.get("type")).as(name).isEqualTo(raw.isPrimitive()
                        ? ClassUtils.resolvePrimitiveIfNecessary(raw).getName()
                        : components[i].getGenericType().getTypeName());

                DefaultValue expected = parameters[i].getAnnotation(DefaultValue.class);
                Object actual = property.getOrDefault("defaultValue", List.of());
                assertThat((actual instanceof List<?> list ? list : List.of(actual)).stream().map(String::valueOf))
                        .as(name).containsExactly(expected == null ? new String[0] : expected.value());
            }
        }
    }

    @Test
    void containsTheSameSettingsAsTheReadme() {
        List<String> documented = Pattern.compile("^\\| `(web-kit\\.[a-z.-]+)` \\|.*\\|.*\\|$", Pattern.MULTILINE)
                .matcher(read(Path.of("../README.md")).split("\n## Configuration\n")[1].split("\n## ")[0])
                .results().map((MatchResult match) -> match.group(1)).toList();

        assertThat(properties().keySet()).containsExactlyInAnyOrderElementsOf(documented);
    }

    @Test
    void isCompleteForReaders() {
        assertThat(properties()).allSatisfy((name, property) -> {
            assertThat(ConfigurationPropertyName.isValid(name)).isTrue();
            assertThat((String) property.get("description")).endsWith(".");
        });
        List<String> hints = JsonPath.read(metadata, "$.hints[*].name");
        assertThat(properties()).containsKeys(hints.toArray(String[]::new));
        assertThat(hints).containsExactlyInAnyOrderElementsOf(
                properties().keySet().stream().filter(name -> name.endsWith(".store")).toList());
    }

    /** The build renames the file, because IDEs read this name in a jar and the other one in the sources. */
    @Test
    void hasTheNameForLibrariesAfterTheBuild() throws IOException {
        // Spring Boot has files with the same name.
        List<String> found = new ArrayList<>();
        for (URL file : Collections.list(getClass().getClassLoader()
                .getResources("META-INF/spring-configuration-metadata.json"))) {
            try (InputStream content = file.openStream()) {
                found.add(new String(content.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertThat(found).contains(metadata);
    }
}
