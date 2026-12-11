package io.github.kchobantonov.camunda.jsonforms.plugin.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsErrorObject;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsValidatorException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import org.camunda.bpm.engine.ProcessEngineException;
import org.camunda.bpm.engine.delegate.VariableScope;
import org.camunda.bpm.engine.variable.Variables;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.i18n.LocaleContextHolder;

class SubmissionValidationTest {
    @Test
    void loanPictureAcceptsTheDataUriProducedByTheFilePicker() throws Exception {
        String schema =
                Files.readString(
                        Path.of(
                                "../demo/src/main/resources/processes/Loan/RequestLoan.schema.json"));
        Validator validator = new Validator(schema, false);
        assertTrue(
                validator.submit(
                        Map.of(
                                "action",
                                "submit-no-file",
                                "loanRequest",
                                Map.of(
                                        "name",
                                        "Demo",
                                        "amount",
                                        100,
                                        "loanStartDate",
                                        "2026-12-10",
                                        "loanEndDate",
                                        "2026-12-11",
                                        "picture",
                                        "data:image/png;base64,iVBORw=="))));
    }

    @Test
    void requiredAndAdditionalPropertyErrorsCarryAjvParameters() {
        Validator validator =
                new Validator(
                        """
                {"type":"object","required":["a/b~c"],"additionalProperties":false}
                """,
                        false);
        var errors =
                assertThrows(
                                JsonFormsValidatorException.class,
                                () -> validator.submit(Map.of("extra", "value")))
                        .toJsonFormsErrors();
        assertTrue(
                errors.stream()
                        .anyMatch(
                                e ->
                                        "required".equals(e.getKeyword())
                                                && Map.of("missingProperty", "a/b~c")
                                                        .equals(e.getParams())
                                                && "".equals(e.getInstancePath())));
        assertTrue(
                errors.stream()
                        .anyMatch(
                                e ->
                                        "additionalProperties".equals(e.getKeyword())
                                                && Map.of("additionalProperty", "extra")
                                                        .equals(e.getParams())));
        assertNotNull(JsonFormsErrorObject.builder().message("custom").build().getParams());
        assertNotNull(new JsonFormsErrorObject("/sample", "custom").getParams());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"x\":1,\"x\":2}", "{} {}", "[] trailing", " "})
    void malformedSerializedValuesAreFieldErrors(String json) {
        Validator validator = new Validator("{}", false);
        var value =
                Variables.serializedObjectValue(json)
                        .serializationDataFormat("application/json")
                        .objectTypeName("java.util.Map")
                        .create();
        var error =
                assertThrows(
                                JsonFormsValidatorException.class,
                                () -> validator.submit(Map.of("a/b~c", value)))
                        .toJsonFormsErrors()
                        .iterator()
                        .next();
        assertEquals("/a~1b~0c", error.getInstancePath());
        assertNotNull(error.getParams());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"type\":[\"string\",\"null\"]}",
                "{\"enum\":[null,\"value\"]}",
                "{\"const\":null}",
                "{\"anyOf\":[{\"type\":\"string\"},{\"type\":\"null\"}]}",
                "{\"$ref\":\"#/definitions/nullable\"}",
                "{\"allOf\":[{\"type\":[\"string\",\"null\"]}]}"
            })
    void explicitlyNullableRequiredPropertiesKeepJavaNull(String property) {
        Validator validator =
                new Validator(
                        """
                {"definitions":{"nullable":{"type":["string","null"]}},
                 "required":["sample"],"properties":{"sample":%s}}
                """
                                .formatted(property),
                        false);
        assertTrue(validator.submit(Collections.singletonMap("sample", null)));
    }

    @Test
    void nullOmissionAndIntersectingConstraintsAreStillEnforced() {
        Validator optional =
                new Validator("{\"properties\":{\"sample\":{\"type\":\"string\"}}}", false);
        assertTrue(optional.submit(Collections.singletonMap("sample", null)));
        Validator required =
                new Validator(
                        "{\"required\":[\"sample\"],\"properties\":{\"sample\":{\"type\":\"string\"}}}",
                        false);
        assertThrows(
                JsonFormsValidatorException.class,
                () -> required.submit(Collections.singletonMap("sample", null)));
        Validator conflict =
                new Validator(
                        """
                {"properties":{"sample":{"type":"string","anyOf":[{"type":"null"}]}}}
                """,
                        false);
        assertThrows(
                JsonFormsValidatorException.class,
                () -> conflict.submit(Collections.singletonMap("sample", null)));
    }

    @Test
    void fileStreamsRemainUnreadAndCannotSatisfyOtherTypes() {
        Validator validator =
                new Validator(
                        """
                {"definitions":{"file":{"type":["string","null"],"format":"binary"}},
                 "required":["sample"],"properties":{"sample":{"$ref":"#/definitions/file"}}}
                """,
                        true);
        InputStream stream =
                new ByteArrayInputStream(new byte[] {1, 2, 3}) {
                    @Override
                    public synchronized int read() {
                        fail("Validation consumed the file");
                        return -1;
                    }

                    @Override
                    public synchronized int read(byte[] b, int off, int len) {
                        fail("Validation consumed the file");
                        return -1;
                    }
                };
        assertTrue(validator.submit(Map.of("sample", stream)));
        assertTrue(validator.submit(Map.of("sample", stream)));
        assertThrows(
                JsonFormsValidatorException.class, () -> validator.submit(Map.of("sample", 42)));
        assertEquals(1, validator.loads);
        Validator wrongType =
                new Validator(
                        "{\"properties\":{\"sample\":{\"type\":\"object\",\"format\":\"binary\"}}}",
                        false);
        assertThrows(
                JsonFormsValidatorException.class,
                () -> wrongType.submit(Map.of("sample", stream)));
    }

    @Test
    void deploymentSchemasAreIsolatedAndPathSchemasReflectEdits() {
        Validator deployment = new Validator("{\"properties\":{\"sample\":{\"const\":1}}}", true);
        assertTrue(deployment.submit(Map.of("sample", 1)));
        deployment.schema = "{\"properties\":{\"sample\":{\"const\":2}}}";
        assertThrows(
                JsonFormsValidatorException.class, () -> deployment.submit(Map.of("sample", 2)));
        deployment.deployment = "next";
        assertTrue(deployment.submit(Map.of("sample", 2)));
        Validator path = new Validator("{\"properties\":{\"sample\":{\"const\":1}}}", false);
        assertTrue(path.submit(Map.of("sample", 1)));
        path.schema = "{\"properties\":{\"sample\":{\"const\":2}}}";
        assertTrue(path.submit(Map.of("sample", 2)));
        assertThrows(JsonFormsValidatorException.class, () -> path.submit(Map.of("sample", 1)));
    }

    @Test
    void requestLocaleIsPerValidationAndNeverFallsBackToJvmLanguage() {
        Locale previous = Locale.getDefault();
        var context = LocaleContextHolder.getLocaleContext();
        try {
            Locale.setDefault(Locale.GERMAN);
            Validator validator = new Validator("{\"required\":[\"label\"]}", true);
            LocaleContextHolder.setLocale(Locale.forLanguageTag("bg"));
            var bulgarian =
                    assertThrows(
                            JsonFormsValidatorException.class, () -> validator.submit(Map.of()));
            assertTrue(bulgarian.getMessage().contains("задължителното"));
            LocaleContextHolder.resetLocaleContext();
            var english =
                    assertThrows(
                            JsonFormsValidatorException.class, () -> validator.submit(Map.of()));
            assertTrue(english.getMessage().contains("required property"));
            LocaleContextHolder.setLocale(Locale.forLanguageTag("zz"));
            assertTrue(
                    assertThrows(
                                    JsonFormsValidatorException.class,
                                    () -> validator.submit(Map.of()))
                            .getMessage()
                            .contains("required property"));
            assertEquals(1, validator.loads, "A cached schema must not cache the caller's locale");
        } finally {
            Locale.setDefault(previous);
            LocaleContextHolder.setLocaleContext(context);
        }
    }

    @Test
    void bulgarianBundleHasEveryLibraryMessage() throws Exception {
        Properties base = new Properties();
        Properties translated = new Properties();
        try (var input = getClass().getResourceAsStream("/jsv-messages.properties")) {
            base.load(input);
        }
        try (var input =
                new InputStreamReader(
                        getClass().getResourceAsStream("/jsv-messages_bg.properties"),
                        StandardCharsets.UTF_8)) {
            translated.load(input);
        }
        assertEquals(base.stringPropertyNames(), translated.stringPropertyNames());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://json-schema.org/draft/2019-09/schema",
                "https://json-schema.org/draft/2020-12/schema"
            })
    void modernDraftsEnforceTheirKeywordsAndAccessAnnotations(String dialect) {
        Validator validator =
                new Validator(
                        """
                        {"$schema":"%s","type":"object","$defs":{"label":{"type":"string"}},
                         "properties":{"sample":{"$ref":"#/$defs/label"},"editable":{"readOnly":false},"fixed":{"readOnly":true}},
                         "dependentRequired":{"sample":["editable"]},"unevaluatedProperties":false}
                        """
                                .formatted(dialect),
                        false);
        assertTrue(validator.submit(Map.of("sample", "valid", "editable", "yes")));
        assertThrows(
                JsonFormsValidatorException.class,
                () -> validator.submit(Map.of("sample", "valid")));
        assertThrows(
                JsonFormsValidatorException.class, () -> validator.submit(Map.of("extra", true)));
        assertThrows(
                JsonFormsValidatorException.class,
                () -> validator.submit(Map.of("fixed", "changed")));
    }

    @Test
    void missingSchemaPolicyCanBeStrictWithoutChangingItsDefault() {
        for (boolean strict : new boolean[] {false, true}) {
            var validator =
                    new DefaultJsonFormsValidator(null, strict) {
                        @Override
                        protected String getFormKey(VariableScope scope) {
                            return "embedded:app:webjars/forms/jsonforms.html?deployment=missing";
                        }

                        @Override
                        protected String getDeploymentId(VariableScope scope) {
                            return "test";
                        }

                        @Override
                        protected InputStream getSchema(String formKey, String deploymentId) {
                            return null;
                        }
                    };
            if (strict)
                assertThrows(
                        ProcessEngineException.class,
                        () -> validator.validate(Map.of(), (VariableScope) null));
            else assertTrue(validator.validate(Map.of(), (VariableScope) null));
        }
    }

    @Test
    void explicitNullCannotCreateUndeclaredVariablesOrClearReadOnlyVariables() {
        Validator validator =
                new Validator(
                        """
                {"definitions":{"locked":{"type":"string","readOnly":true}},
                 "properties":{"editable":{"type":"string"},"locked":{"$ref":"#/definitions/locked"}},
                 "additionalProperties":false}
                """,
                        false);
        assertTrue(validator.submit(Collections.singletonMap("editable", null)));
        assertThrows(
                JsonFormsValidatorException.class,
                () -> validator.submit(Collections.singletonMap("unknown", null)));
        assertThrows(
                JsonFormsValidatorException.class,
                () -> validator.submit(Collections.singletonMap("locked", null)));
        Validator conditional =
                new Validator(
                        """
                {"properties":{"mode":{},"value":{"type":"string"}},
                 "if":{"properties":{"mode":{"const":"locked"}}},
                 "then":{"properties":{"value":{"readOnly":true}}}}
                """,
                        false);
        var input = new HashMap<String, Object>();
        input.put("mode", "locked");
        input.put("value", null);
        assertThrows(JsonFormsValidatorException.class, () -> conditional.submit(input));
    }

    @Test
    void allActionsUseTheSameSchemaAndItsPayloadDiscriminator() {
        Validator validator =
                new Validator(
                        """
                        {"type":"object","required":["intent"],
                         "properties":{"intent":{"enum":["complete","escalate"]},"approval":{"type":"boolean"},"reason":{"$ref":"#/definitions/reason"}},
                         "additionalProperties":false,"definitions":{"reason":{"type":"string","minLength":5}},
                         "if":{"properties":{"intent":{"const":"escalate"}}},
                         "then":{"required":["reason"]},"else":{"required":["approval"]}}
                        """,
                        true);
        for (String action : List.of("resolve", "bpmnError", "bpmnEscalation")) {
            assertTrue(
                    validator.validateAction(
                            action, Map.of("intent", "escalate", "reason", "Valid reason"), null));
            assertTrue(
                    validator.validateAction(
                            action, Map.of("intent", "complete", "approval", true), null));
            assertThrows(
                    JsonFormsValidatorException.class,
                    () -> validator.validateAction(action, Map.of("intent", "escalate"), null));
            assertThrows(
                    JsonFormsValidatorException.class,
                    () ->
                            validator.validateAction(
                                    action, Map.of("intent", "escalate", "reason", "x"), null));
            assertThrows(
                    JsonFormsValidatorException.class,
                    () ->
                            validator.validateAction(
                                    action,
                                    Map.of(
                                            "intent",
                                            "escalate",
                                            "reason",
                                            "Valid reason",
                                            "injected",
                                            true),
                                    null));
            assertThrows(
                    JsonFormsValidatorException.class,
                    () ->
                            validator.validateAction(
                                    action, Collections.singletonMap("injected", null), null));
            assertThrows(
                    JsonFormsValidatorException.class,
                    () -> validator.validateAction(action, Map.of(), null));
        }
        assertTrue(validator.submit(Map.of("intent", "escalate", "reason", "Valid reason")));
        assertTrue(validator.submit(Map.of("intent", "complete", "approval", true)));
        assertEquals(1, validator.loads);
    }

    private static class Validator extends DefaultJsonFormsValidator {
        String schema;
        String deployment = "test";
        final boolean cached;
        int loads;

        Validator(String schema, boolean cached) {
            super(null);
            this.schema = schema;
            this.cached = cached;
        }

        boolean submit(Map<String, Object> values) {
            return validate(values, (VariableScope) null);
        }

        @Override
        protected String getFormKey(VariableScope scope) {
            return "embedded:app:webjars/forms/jsonforms.html?"
                    + (cached ? "deployment=forms/Test" : "path=/forms/Test");
        }

        @Override
        protected String getDeploymentId(VariableScope scope) {
            return deployment;
        }

        @Override
        protected InputStream getSchema(String formKey, String deploymentId) {
            loads++;
            return new ByteArrayInputStream(schema.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    void defaultSchemaLoadingDoesNotEnableRemoteResources() {
        Assertions.assertTrue(
                JsonFormsSchemaValidation.registry()
                        .getSchemaLoader()
                        .getResourceLoaders()
                        .isEmpty());
    }
}
