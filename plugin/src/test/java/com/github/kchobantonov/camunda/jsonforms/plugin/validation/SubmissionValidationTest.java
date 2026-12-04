package com.github.kchobantonov.camunda.jsonforms.plugin.validation;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

import org.camunda.bpm.engine.delegate.VariableScope;
import org.camunda.bpm.engine.variable.Variables;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsErrorObject;
import com.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsValidatorException;

class SubmissionValidationTest {
    @Test
    void requiredAndAdditionalPropertyErrorsCarryAjvParameters() {
        Validator validator = new Validator("""
                {"type":"object","required":["a/b~c"],"additionalProperties":false}
                """, false);
        var errors = assertThrows(JsonFormsValidatorException.class,
                () -> validator.submit(Map.of("extra", "value"))).toJsonFormsErrors();
        assertTrue(errors.stream().anyMatch(e -> "required".equals(e.getKeyword())
                && Map.of("missingProperty", "a/b~c").equals(e.getParams())
                && "".equals(e.getInstancePath())));
        assertTrue(errors.stream().anyMatch(e -> "additionalProperties".equals(e.getKeyword())
                && Map.of("additionalProperty", "extra").equals(e.getParams())));
        assertNotNull(JsonFormsErrorObject.builder().message("custom").build().getParams());
        assertNotNull(new JsonFormsErrorObject("/sample", "custom").getParams());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"x\":1,\"x\":2}", "{} {}", "[] trailing", " "})
    void malformedSerializedValuesAreFieldErrors(String json) {
        Validator validator = new Validator("{}", false);
        var value = Variables.serializedObjectValue(json)
                .serializationDataFormat("application/json").objectTypeName("java.util.Map").create();
        var error = assertThrows(JsonFormsValidatorException.class,
                () -> validator.submit(Map.of("a/b~c", value))).toJsonFormsErrors().iterator().next();
        assertEquals("/a~1b~0c", error.getInstancePath());
        assertNotNull(error.getParams());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"type\":[\"string\",\"null\"]}",
        "{\"enum\":[null,\"value\"]}",
        "{\"const\":null}",
        "{\"anyOf\":[{\"type\":\"string\"},{\"type\":\"null\"}]}",
        "{\"$ref\":\"#/definitions/nullable\"}",
        "{\"allOf\":[{\"type\":[\"string\",\"null\"]}]}"
    })
    void explicitlyNullableRequiredPropertiesKeepJavaNull(String property) {
        Validator validator = new Validator("""
                {"definitions":{"nullable":{"type":["string","null"]}},
                 "required":["sample"],"properties":{"sample":%s}}
                """.formatted(property), false);
        assertTrue(validator.submit(Collections.singletonMap("sample", null)));
    }

    @Test
    void nullOmissionAndIntersectingConstraintsAreStillEnforced() {
        Validator optional = new Validator("{\"properties\":{\"sample\":{\"type\":\"string\"}}}", false);
        assertTrue(optional.submit(Collections.singletonMap("sample", null)));
        Validator required = new Validator("{\"required\":[\"sample\"],\"properties\":{\"sample\":{\"type\":\"string\"}}}", false);
        assertThrows(JsonFormsValidatorException.class,
                () -> required.submit(Collections.singletonMap("sample", null)));
        Validator conflict = new Validator("""
                {"properties":{"sample":{"type":"string","anyOf":[{"type":"null"}]}}}
                """, false);
        assertThrows(JsonFormsValidatorException.class,
                () -> conflict.submit(Collections.singletonMap("sample", null)));
    }

    @Test
    void fileStreamsRemainUnreadAndCannotSatisfyOtherTypes() {
        Validator validator = new Validator("""
                {"definitions":{"file":{"type":["string","null"],"format":"binary"}},
                 "required":["sample"],"properties":{"sample":{"$ref":"#/definitions/file"}}}
                """, true);
        InputStream stream = new ByteArrayInputStream(new byte[]{1, 2, 3}) {
            @Override public synchronized int read() { fail("Validation consumed the file"); return -1; }
            @Override public synchronized int read(byte[] b, int off, int len) {
                fail("Validation consumed the file"); return -1;
            }
        };
        assertTrue(validator.submit(Map.of("sample", stream)));
        assertTrue(validator.submit(Map.of("sample", stream)));
        assertThrows(JsonFormsValidatorException.class,
                () -> validator.submit(Map.of("sample", 42)));
        assertEquals(1, validator.loads);
        Validator wrongType = new Validator("{\"properties\":{\"sample\":{\"type\":\"object\",\"format\":\"binary\"}}}", false);
        assertThrows(JsonFormsValidatorException.class, () -> wrongType.submit(Map.of("sample", stream)));
    }

    @Test
    void deploymentSchemasAreIsolatedAndPathSchemasReflectEdits() {
        Validator deployment = new Validator("{\"properties\":{\"sample\":{\"const\":1}}}", true);
        assertTrue(deployment.submit(Map.of("sample", 1)));
        deployment.schema = "{\"properties\":{\"sample\":{\"const\":2}}}";
        assertThrows(JsonFormsValidatorException.class, () -> deployment.submit(Map.of("sample", 2)));
        deployment.deployment = "next";
        assertTrue(deployment.submit(Map.of("sample", 2)));
        Validator path = new Validator("{\"properties\":{\"sample\":{\"const\":1}}}", false);
        assertTrue(path.submit(Map.of("sample", 1)));
        path.schema = "{\"properties\":{\"sample\":{\"const\":2}}}";
        assertTrue(path.submit(Map.of("sample", 2)));
        assertThrows(JsonFormsValidatorException.class, () -> path.submit(Map.of("sample", 1)));
    }

    private static class Validator extends DefaultJsonFormsValidator {
        String schema;
        String deployment = "test";
        final boolean cached;
        int loads;

        Validator(String schema, boolean cached) { super(null); this.schema = schema; this.cached = cached; }
        boolean submit(Map<String, Object> values) { return validate(values, (VariableScope) null); }
        @Override protected String getFormKey(VariableScope scope) {
            return "embedded:app:webjars/forms/jsonforms.html?" + (cached ? "deployment=forms/Test" : "path=/forms/Test");
        }
        @Override protected String getDeploymentId(VariableScope scope) { return deployment; }
        @Override protected InputStream getSchema(String formKey, String deploymentId) {
            loads++;
            return new ByteArrayInputStream(schema.getBytes(StandardCharsets.UTF_8));
        }
    }
}
