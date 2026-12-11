package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.camunda.bpm.engine.ProcessEngineException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FormBundleIntegrityTest {
    private final JsonFormsFormService service = new JsonFormsFormService(path -> null);

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "{} {}", "{", "[] trailing"})
    void invalidJsonIsNeverEmbeddedInADeployedFormResponse(String json) {
        assertThrows(
                ProcessEngineException.class,
                () ->
                        service.bundle(
                                "forms/Input",
                                name ->
                                        new ByteArrayInputStream(
                                                json.getBytes(StandardCharsets.UTF_8)),
                                "test"));
    }

    @Test
    void unreadableOptionalResourcesAreErrorsRatherThanSilentlyMissing() {
        assertThrows(
                ProcessEngineException.class,
                () ->
                        service.bundle(
                                "forms/Input",
                                name -> {
                                    if (name.endsWith(".i18n.json"))
                                        return new InputStream() {
                                            @Override
                                            public int read() throws IOException {
                                                throw new IOException("unreadable");
                                            }
                                        };
                                    return new ByteArrayInputStream(
                                            "{}".getBytes(StandardCharsets.UTF_8));
                                },
                                "test"));
    }

    @Test
    void bomAndUidataArePreservedAsValidJson() throws Exception {
        try (var bundle =
                service.bundle(
                        "forms/Input",
                        name ->
                                new ByteArrayInputStream(
                                        "\uFEFF{}".getBytes(StandardCharsets.UTF_8)),
                        "test")) {
            var json = new ObjectMapper().readTree(bundle);
            assertTrue(json.has("forms/Input.uidata.json"));
            assertEquals(5, json.size());
        }
    }
}
