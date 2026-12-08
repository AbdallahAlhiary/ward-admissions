package io.github.abdallahalhiary.wardadmissions.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.support.ApiTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Generates the OpenAPI description from the running controllers and checks it against docs/api/openapi.json, so the
 * committed contract cannot drift from the code. springdoc is a test dependency only: the deployed API does not serve
 * its own description. After an intended API change, regenerate with {@code -Dopenapi.update=true}.
 */
class OpenApiSpecTest extends ApiTest {

    private static final Path COMMITTED = Path.of("../docs/api/openapi.json");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    @Test
    void theCommittedContractMatchesTheCode() throws IOException {
        ObjectNode spec = (ObjectNode)
                JSON.readTree(admin().get("/v3/api-docs").expect(200).body());
        spec.putObject("info")
                .put("title", "Ward Admissions API")
                .put("version", "1")
                .put("description", "Reached only through the site's own /api path; see docs/api.md.");
        spec.putArray("servers").addObject().put("url", "/");
        String generated = JSON.writeValueAsString(JSON.treeToValue(spec, Object.class)) + "\n";

        List<String> paths = new ArrayList<>();
        spec.get("paths").propertyNames().forEach(paths::add);
        assertThat(paths).allMatch(p -> p.startsWith("/api/v1/")).hasSizeGreaterThan(30);
        JsonNode problemCodes = spec.at("/paths/~1api~1v1~1patients/post/responses");
        assertThat(problemCodes.isMissingNode()).isFalse();

        if (Boolean.getBoolean("openapi.update")) {
            Files.writeString(COMMITTED, generated, StandardCharsets.UTF_8);
        }
        assertThat(Files.readString(COMMITTED, StandardCharsets.UTF_8))
                .as("docs/api/openapi.json is out of date: rerun with -Dopenapi.update=true and review the diff")
                .isEqualTo(generated);
    }
}
