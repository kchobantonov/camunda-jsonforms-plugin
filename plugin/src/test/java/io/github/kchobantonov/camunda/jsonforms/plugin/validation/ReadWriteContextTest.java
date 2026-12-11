package io.github.kchobantonov.camunda.jsonforms.plugin.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsValidatorException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.camunda.bpm.engine.delegate.VariableScope;
import org.junit.jupiter.api.Test;

class ReadWriteContextTest {
    private static final String SCHEMA =
            """
            {
              "$schema": "http://json-schema.org/draft-07/schema#",
              "type": "object",
              "definitions": {"identifier": {"type": "string", "readOnly": true}},
              "properties": {
                "id": {"$ref": "#/definitions/identifier"},
                "secret": {"type": "string", "writeOnly": true},
                "ordinary": {"readOnly": false, "writeOnly": false},
                "nested": {
                  "type": "array",
                  "items": {"type": "object", "properties": {"a/b~c": {"readOnly": true}}}
                }
              },
              "allOf": [{
                "if": {"required": ["locked"], "properties": {"locked": {"const": true}}},
                "then": {"properties": {"conditional": {"readOnly": true}}}
              }]
            }
            """;

    @Test
    void submissionsRejectReadOnlyThroughReferencesAndAcceptWriteOnly() {
        DefaultJsonFormsValidator validator = validator(SCHEMA);
        assertTrue(
                validator.validate(
                        Map.of("secret", "value", "ordinary", "value"), (VariableScope) null));
        JsonFormsValidatorException error =
                assertThrows(
                        JsonFormsValidatorException.class,
                        () -> validator.validate(Map.of("id", "changed"), (VariableScope) null));
        assertEquals("readOnly", error.toJsonFormsErrors().iterator().next().getKeyword());
        assertEquals("/id", error.toJsonFormsErrors().iterator().next().getInstancePath());
    }

    @Test
    void nestedAccessErrorsHaveEscapedJsonPointerPaths() {
        JsonFormsValidatorException error =
                assertThrows(
                        JsonFormsValidatorException.class,
                        () ->
                                validator(SCHEMA)
                                        .validate(
                                                Map.of("nested", List.of(Map.of("a/b~c", "value"))),
                                                (VariableScope) null));
        assertEquals(
                "/nested/0/a~1b~0c", error.toJsonFormsErrors().iterator().next().getInstancePath());
    }

    @Test
    void readOnlyAppliesOnlyInTheSelectedConditionalBranch() {
        DefaultJsonFormsValidator validator = validator(SCHEMA);
        assertTrue(
                validator.validate(
                        Map.of("locked", false, "conditional", "value"), (VariableScope) null));
        JsonFormsValidatorException error =
                assertThrows(
                        JsonFormsValidatorException.class,
                        () ->
                                validator.validate(
                                        Map.of("locked", true, "conditional", "value"),
                                        (VariableScope) null));
        assertTrue(
                error.toJsonFormsErrors().stream()
                        .anyMatch(
                                e ->
                                        "readOnly".equals(e.getKeyword())
                                                && "/conditional".equals(e.getInstancePath())));
    }

    @Test
    void readContextRejectsWriteOnlyAndAllowsReadOnlyAndFalseAnnotations() {
        Schema schema = JsonFormsSchemaValidation.registry().getSchema(SCHEMA);
        assertTrue(read(schema, "{\"id\":\"shown\",\"ordinary\":\"value\"}").isEmpty());
        List<Error> errors = read(schema, "{\"secret\":\"hidden\"}");
        assertEquals(1, errors.size());
        assertEquals("writeOnly", errors.get(0).getKeyword());
        assertEquals("/secret", errors.get(0).getInstanceLocation().toString());
    }

    @Test
    void requiredRemainsIndependentOfAccessAnnotationsInBothContexts() {
        String schema =
                """
                {"type":"object", "required":["id", "secret"], "properties": {
                  "id":{"readOnly":true}, "secret":{"writeOnly":true}
                }}
                """;
        JsonFormsValidatorException error =
                assertThrows(
                        JsonFormsValidatorException.class,
                        () ->
                                validator(schema)
                                        .validate(Map.of("secret", "value"), (VariableScope) null));
        assertEquals("required", error.toJsonFormsErrors().iterator().next().getKeyword());
        List<Error> errors =
                read(JsonFormsSchemaValidation.registry().getSchema(schema), "{\"id\":\"value\"}");
        assertEquals("required", errors.get(0).getKeyword());
    }

    @Test
    void accessAssertionsParticipateInAnyOfBranchSelection() {
        DefaultJsonFormsValidator validator =
                validator(
                        """
                {"type":"object", "properties":{"value":{"anyOf":[
                  {"type":"string", "readOnly":true}, {"type":"integer"}
                ]}}}
                """);
        assertTrue(validator.validate(Map.of("value", 42L), (VariableScope) null));
        assertThrows(
                JsonFormsValidatorException.class,
                () -> validator.validate(Map.of("value", "changed"), (VariableScope) null));
    }

    @Test
    void declaredLegacyDraftsRetainAccessEnforcement() {
        for (String draft : List.of("04", "06", "07")) {
            String schema =
                    "{\"$schema\":\"http://json-schema.org/draft-"
                            + draft
                            + "/schema#\",\"type\":\"object\",\"properties\":{\"id\":{\"readOnly\":true}}}";
            assertThrows(
                    JsonFormsValidatorException.class,
                    () ->
                            validator(schema)
                                    .validate(Map.of("id", "changed"), (VariableScope) null));
        }
    }

    @Test
    void noAccessContextTreatsBothAnnotationsAsInformational() {
        Schema schema = JsonFormsSchemaValidation.registry().getSchema(SCHEMA);
        assertTrue(
                schema.validate("{\"id\":\"value\",\"secret\":\"value\"}", InputFormat.JSON)
                        .isEmpty());
    }

    private static List<Error> read(Schema schema, String data) {
        return schema.validate(
                data,
                InputFormat.JSON,
                context ->
                        context.executionConfig(config -> config.readOnly(false).writeOnly(true)));
    }

    private static DefaultJsonFormsValidator validator(String schema) {
        return new DefaultJsonFormsValidator(null) {
            @Override
            protected String getFormKey(VariableScope scope) {
                return "embedded:app:webjars/forms/jsonforms.html?form=test";
            }

            @Override
            protected String getDeploymentId(VariableScope scope) {
                return "test";
            }

            @Override
            protected InputStream getSchema(String formKey, String deploymentId) {
                return new ByteArrayInputStream(schema.getBytes(StandardCharsets.UTF_8));
            }
        };
    }
}
