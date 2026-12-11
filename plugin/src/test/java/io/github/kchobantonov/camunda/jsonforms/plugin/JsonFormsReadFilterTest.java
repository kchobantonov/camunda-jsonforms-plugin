package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.camunda.bpm.engine.BadUserRequestException;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.camunda.bpm.engine.rest.dto.VariableValueDto;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.camunda.bpm.engine.variable.value.FileValue;
import org.camunda.bpm.engine.variable.value.SerializableValue;
import org.camunda.bpm.engine.variable.value.TypedValue;
import org.camunda.spin.Spin;
import org.camunda.spin.plugin.impl.SpinProcessEnginePlugin;
import org.camunda.spin.plugin.variable.SpinValues;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JsonFormsReadFilterTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private ProcessEngine engine;
    private String pathSchema;

    private static final String PROCESS =
            """
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
              xmlns:camunda="http://camunda.org/schema/1.0/bpmn" targetNamespace="test">
              <process id="readForm" isExecutable="true" camunda:historyTimeToLive="P1D">
                <startEvent id="start"/><sequenceFlow id="flow" sourceRef="start" targetRef="task"/>
                <userTask id="task" camunda:formKey="FORM_KEY"/>
              </process>
            </definitions>
            """;
    private static final String SCHEMA =
            """
            {"$schema":"http://json-schema.org/draft-07/schema#", "type":"object",
             "definitions":{"person":{"type":"object", "properties":{
               "name":{"type":"string", "readOnly":true},
               "password":{"writeOnly":true}, "ordinary":{"writeOnly":false},
               "children":{"type":"array", "items":{"$ref":"#/definitions/person"}}
             }}},
             "properties":{
               "profile":{"$ref":"#/definitions/person"},
               "people":{"type":"array", "items":{"$ref":"#/definitions/person"}},
               "secret":{"writeOnly":true}, "attachment":{"type":"string", "format":"binary"}
             }}
            """;
    private static final String PERSON =
            """
            {"name":"Alice", "password":"secret", "ordinary":"shown",
             "children":[{"name":"Bob", "password":"child secret"}]}
            """;
    private static final String PUBLIC_PERSON =
            """
            {"name":"Alice", "ordinary":"shown", "children":[{"name":"Bob"}]}
            """;

    @Test
    void missingMalformedAndUnscopedSchemasNeverExposeTaskVariables() throws Exception {
        for (String invalid : List.of("", "null", "[]", "{} {}", "{", "{}", "false", "true")) {
            String deployment =
                    engine.getRepositoryService()
                            .createDeployment()
                            .addString(
                                    "read.bpmn",
                                    PROCESS.replace(
                                            "FORM_KEY",
                                            "embedded:app:webjars/forms/jsonforms.html?deployment=forms/Read"))
                            .addString("forms/Read.schema.json", invalid)
                            .deploy()
                            .getId();
            try {
                String instance =
                        engine.getRuntimeService()
                                .startProcessInstanceByKey(
                                        "readForm", Map.of("secret", "must not escape"))
                                .getId();
                String task =
                        engine.getTaskService()
                                .createTaskQuery()
                                .processInstanceId(instance)
                                .singleResult()
                                .getId();
                if (List.of("{}", "false", "true").contains(invalid)) {
                    assertTrue(engine.getFormService().getTaskFormVariables(task).isEmpty());
                } else {
                    assertThrows(
                            BadUserRequestException.class,
                            () -> engine.getFormService().getTaskFormVariables(task));
                }
            } finally {
                engine.getRepositoryService().deleteDeployment(deployment, true);
            }
        }
        String deployment = deploy(SCHEMA, true);
        try {
            pathSchema = null;
            String instance =
                    engine.getRuntimeService()
                            .startProcessInstanceByKey(
                                    "readForm", Map.of("secret", "must not escape"))
                            .getId();
            String task =
                    engine.getTaskService()
                            .createTaskQuery()
                            .processInstanceId(instance)
                            .singleResult()
                            .getId();
            assertThrows(
                    BadUserRequestException.class,
                    () -> engine.getFormService().getTaskFormVariables(task));
        } finally {
            engine.getRepositoryService().deleteDeployment(deployment, true);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void startFormDefaultsAreFilteredIncludingSelectorsOutsideRequestedNames(boolean deserialize) {
        String start =
                PROCESS.replace(
                                "<startEvent id=\"start\"/>",
                                """
            <startEvent id="start" camunda:formKey="embedded:app:webjars/forms/jsonforms.html?deployment=forms/Read">
              <extensionElements><camunda:formData>
                <camunda:formField id="secret" type="string" defaultValue="hidden"/>
                <camunda:formField id="selector" type="string" defaultValue="private"/>
                <camunda:formField id="label" type="string" defaultValue="visible"/>
                <camunda:formField id="internal" type="string" defaultValue="unlisted"/>
              </camunda:formData></extensionElements>
            </startEvent>
            """)
                        .replace("FORM_KEY", "unrelated");
        var deployment =
                engine.getRepositoryService()
                        .createDeployment()
                        .addString("start.bpmn", start)
                        .addString(
                                "forms/Read.schema.json",
                                """
                    {"properties":{"label":{},"selector":{},"secret":{}},
                     "if":{"properties":{"selector":{"const":"private"}},"required":["selector"]},
                     "then":{"properties":{"secret":{"writeOnly":true}}}}
                    """)
                        .deploy();
        try {
            String definition =
                    engine.getRepositoryService()
                            .createProcessDefinitionQuery()
                            .deploymentId(deployment.getId())
                            .singleResult()
                            .getId();
            var form = engine.getFormService();
            assertEquals(
                    Set.of("label", "selector"),
                    form.getStartFormVariables(definition, null, deserialize).keySet());
            assertTrue(
                    form.getStartFormVariables(definition, List.of("secret"), deserialize)
                            .isEmpty());
            assertEquals(
                    "visible",
                    form.getStartFormVariables(definition, List.of("label"), deserialize)
                            .get("label"));
            // The defaults belong to the deployed form; repeated reads must never strip them there.
            assertEquals(
                    "hidden",
                    form.getStartFormData(definition).getFormFields().stream()
                            .filter(field -> field.getId().equals("secret"))
                            .findFirst()
                            .orElseThrow()
                            .getValue()
                            .getValue());
        } finally {
            engine.getRepositoryService().deleteDeployment(deployment.getId(), true);
        }
    }

    @BeforeAll
    void startEngine() {
        var config = new StandaloneInMemProcessEngineConfiguration();
        config.setJdbcUrl("jdbc:h2:mem:read-filter-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        config.setProcessEngineName("read-filter-" + System.nanoTime());
        config.setJobExecutorActivate(false);
        config.setProcessEnginePlugins(
                List.of(
                        new SpinProcessEnginePlugin(),
                        new JsonFormsFormServicePlugin(
                                path ->
                                        path.endsWith(".schema.json") && pathSchema != null
                                                ? new ByteArrayInputStream(
                                                        pathSchema.getBytes(StandardCharsets.UTF_8))
                                                : null)));
        engine = config.buildProcessEngine();
    }

    @AfterAll
    void closeEngine() {
        if (engine != null) engine.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deepSpinAndObjectValuesAreRedactedWithoutChangingStorage(boolean deserialize)
            throws Exception {
        String deployment = deploy(SCHEMA, false);
        try {
            Map<String, Object> person = MAPPER.readValue(PERSON, LinkedHashMap.class);
            String instance =
                    engine.getRuntimeService()
                            .startProcessInstanceByKey(
                                    "readForm",
                                    Map.of(
                                            "profile",
                                            SpinValues.jsonValue(PERSON).create(),
                                            "people",
                                            Variables.objectValue(new ArrayList<>(List.of(person)))
                                                    .serializationDataFormat("application/json")
                                                    .create(),
                                            "secret",
                                            "root secret",
                                            "unlisted",
                                            "not for this form",
                                            "attachment",
                                            Variables.fileValue("file.txt")
                                                    .file("bytes".getBytes())
                                                    .mimeType("text/plain")
                                                    .create()))
                            .getId();
            String task =
                    engine.getTaskService()
                            .createTaskQuery()
                            .processInstanceId(instance)
                            .singleResult()
                            .getId();
            VariableMap values =
                    engine.getFormService().getTaskFormVariables(task, null, deserialize);
            assertEquals(Set.of("profile", "people", "attachment"), values.keySet());
            assertEquals(MAPPER.readTree(PUBLIC_PERSON), json(values.getValueTyped("profile")));
            assertEquals(
                    MAPPER.readTree("[" + PUBLIC_PERSON + "]"),
                    json(values.getValueTyped("people")));
            for (String name : List.of("profile", "people")) {
                TypedValue original =
                        engine.getRuntimeService().getVariableTyped(instance, name, deserialize);
                TypedValue filtered = values.getValueTyped(name);
                assertEquals(original.getType(), filtered.getType());
                assertEquals(
                        original.getType().getValueInfo(original),
                        filtered.getType().getValueInfo(filtered));
                assertEquals(
                        ((SerializableValue) original).isDeserialized(),
                        ((SerializableValue) filtered).isDeserialized());
                // Both REST representations must be free of secrets, even when the engine also
                // offers a deserialized value alongside its serialized representation.
                Object dto = VariableValueDto.fromTypedValue(filtered, false).getValue();
                JsonNode publicData =
                        dto instanceof String text
                                ? MAPPER.readTree(text)
                                : MAPPER.valueToTree(dto);
                assertFalse(publicData.toString().contains("secret"));
            }
            FileValue file = values.getValueTyped("attachment");
            assertEquals("file.txt", file.getFilename());
            assertEquals("text/plain", file.getMimeType());
            assertArrayEquals("bytes".getBytes(), file.getValue().readAllBytes());
            assertTrue(
                    json(engine.getRuntimeService().getVariableTyped(instance, "profile", false))
                            .has("password"));
            assertTrue(
                    json(engine.getRuntimeService().getVariableTyped(instance, "people", false))
                            .get(0)
                            .has("password"));
            // A requested subset cannot bypass the filter.
            VariableMap subset =
                    engine.getFormService()
                            .getTaskFormVariables(task, List.of("profile", "secret"), deserialize);
            assertEquals(Set.of("profile"), subset.keySet());
            assertEquals(MAPPER.readTree(PUBLIC_PERSON), json(subset.getValueTyped("profile")));
        } finally {
            engine.getRepositoryService().deleteDeployment(deployment, true);
        }
    }

    @Test
    void pathBasedSchemasAlsoFilterNestedData() throws Exception {
        pathSchema = SCHEMA;
        String deployment = deploy(SCHEMA, true);
        try {
            String instance =
                    engine.getRuntimeService()
                            .startProcessInstanceByKey(
                                    "readForm",
                                    Map.of("profile", SpinValues.jsonValue(PERSON).create()))
                            .getId();
            String task =
                    engine.getTaskService()
                            .createTaskQuery()
                            .processInstanceId(instance)
                            .singleResult()
                            .getId();
            assertEquals(
                    MAPPER.readTree(PUBLIC_PERSON),
                    json(
                            engine.getFormService()
                                    .getTaskFormVariables(task, null, false)
                                    .getValueTyped("profile")));
        } finally {
            engine.getRepositoryService().deleteDeployment(deployment, true);
            pathSchema = null;
        }
    }

    @Test
    void patternsAdditionalPropertiesTupleItemsAndEscapedKeysAreFiltered() throws Exception {
        VariableMap values =
                Variables.createVariables()
                        .putValueTyped(
                                "data",
                                SpinValues.jsonValue(
                                                """
                {"a/b~c":"secret", "token_x":"secret", "extra":"secret",
                 "tuple":["secret","public","secret"], "public":"shown"}
                """)
                                        .create());
        JsonFormsReadFilter.filter(
                values,
                """
                {"properties":{"data":{"type":"object",
                  "properties":{"a/b~c":{"writeOnly":true}, "public":{}, "tuple":{
                    "type":"array", "items":[{"writeOnly":true},{}], "additionalItems":{"writeOnly":true}
                  }}, "patternProperties":{"^token_":{"writeOnly":true}},
                  "additionalProperties":{"writeOnly":true}
                }}}
                """);
        assertEquals(
                MAPPER.readTree("{\"public\":\"shown\",\"tuple\":[\"public\"]}"),
                json(values.getValueTyped("data")));
    }

    @Test
    void conditionalBranchesAreEvaluatedBeforeRemovingSecrets() throws Exception {
        String schema =
                """
                {"properties":{"data":{"type":"object", "properties":{"mode":{"writeOnly":true}},
                  "if":{"properties":{"mode":{"const":"private"}}},
                  "then":{"properties":{"privateValue":{"writeOnly":true}}},
                  "else":{"properties":{"otherValue":{"writeOnly":true}}}
                }}}
                """;
        for (String mode : List.of("private", "public")) {
            VariableMap values =
                    Variables.createVariables()
                            .putValueTyped(
                                    "data",
                                    SpinValues.jsonValue(
                                                    "{\"mode\":\""
                                                            + mode
                                                            + "\",\"privateValue\":\"one\",\"otherValue\":\"two\"}")
                                            .create());
            JsonFormsReadFilter.filter(values, schema);
            assertEquals(
                    MAPPER.readTree(
                            mode.equals("private")
                                    ? "{\"otherValue\":\"two\"}"
                                    : "{\"privateValue\":\"one\"}"),
                    json(values.getValueTyped("data")));
        }
    }

    @Test
    void invalidDataAndAlternativeSchemasCannotExposeWriteOnlyValues() throws Exception {
        VariableMap values =
                Variables.createVariables()
                        .putValueTyped(
                                "data",
                                SpinValues.jsonValue("{\"password\":123,\"public\":\"shown\"}")
                                        .create());
        JsonFormsReadFilter.filter(
                values,
                """
                {"properties":{"data":{"anyOf":[{}, {"properties":{
                  "password":{"type":"string", "writeOnly":true}
                }}]}}}
                """);
        assertEquals(MAPPER.readTree("{\"public\":\"shown\"}"), json(values.getValueTyped("data")));
    }

    @Test
    void nullsAndUnchangedScalarsKeepTheirOriginalTypedValues() {
        VariableMap values =
                Variables.createVariables()
                        .putValueTyped(
                                "nil",
                                Variables.serializedObjectValue((String) null)
                                        .serializationDataFormat("application/json")
                                        .objectTypeName("java.util.Map")
                                        .create())
                        .putValue("zero", 0L)
                        .putValue("false", false)
                        .putValue("empty", "");
        Map<String, TypedValue> originals = new LinkedHashMap<>();
        values.keySet().forEach(name -> originals.put(name, values.getValueTyped(name)));
        JsonFormsReadFilter.filter(values, "{}");
        originals.forEach((name, value) -> assertSame(value, values.getValueTyped(name)));
    }

    @Test
    void deserializedSpinValuesWithoutSerializedDataAreAlsoRedacted() throws Exception {
        VariableMap values =
                Variables.createVariables()
                        .putValueTyped("profile", SpinValues.jsonValue(Spin.JSON(PERSON)).create());
        JsonFormsReadFilter.filter(values, SCHEMA);
        assertEquals(MAPPER.readTree(PUBLIC_PERSON), json(values.getValueTyped("profile")));
        assertFalse(
                ((SerializableValue) values.getValueTyped("profile"))
                        .getValue()
                        .toString()
                        .contains("secret"));
    }

    @Test
    void opaqueNonJsonObjectsCannotLeakNestedSecretsOrLoadApplicationClasses() {
        VariableMap values =
                Variables.createVariables()
                        .putValueTyped(
                                "profile",
                                Variables.serializedObjectValue("opaque")
                                        .serializationDataFormat(
                                                "application/x-java-serialized-object")
                                        .objectTypeName("application.ClassNotOnTheServer")
                                        .create());
        JsonFormsReadFilter.filter(values, SCHEMA);
        assertFalse(values.containsKey("profile"));
    }

    @Test
    void requestingASubsetStillUsesOtherVariablesToEvaluateConditions() throws Exception {
        String deployment =
                deploy(
                        """
                {"properties":{"mode":{},"profile":{}},
                 "if":{"required":["mode"],"properties":{"mode":{"const":"private"}}},
                 "then":{"properties":{"profile":{"properties":{"password":{"writeOnly":true}}}}}}
                """,
                        false);
        try {
            String instance =
                    engine.getRuntimeService()
                            .startProcessInstanceByKey(
                                    "readForm",
                                    Map.of(
                                            "mode",
                                            "private",
                                            "profile",
                                            SpinValues.jsonValue(
                                                            "{\"password\":\"secret\",\"name\":\"Alice\"}")
                                                    .create()))
                            .getId();
            String task =
                    engine.getTaskService()
                            .createTaskQuery()
                            .processInstanceId(instance)
                            .singleResult()
                            .getId();
            assertEquals("private", engine.getRuntimeService().getVariable(instance, "mode"));
            VariableMap full = engine.getFormService().getTaskFormVariables(task, null, false);
            assertEquals(
                    MAPPER.readTree("{\"name\":\"Alice\"}"),
                    json(full.getValueTyped("profile")),
                    "full read");
            VariableMap values =
                    engine.getFormService().getTaskFormVariables(task, List.of("profile"), false);
            assertEquals(Set.of("profile"), values.keySet());
            assertEquals(
                    MAPPER.readTree("{\"name\":\"Alice\"}"), json(values.getValueTyped("profile")));
        } finally {
            engine.getRepositoryService().deleteDeployment(deployment, true);
        }
    }

    private String deploy(String schema, boolean path) throws Exception {
        assertTrue(MAPPER.readTree(schema).isObject(), "test schema must be valid JSON");
        return engine.getRepositoryService()
                .createDeployment()
                .addString(
                        "read.bpmn",
                        PROCESS.replace(
                                "FORM_KEY",
                                Utils.CAMUNDA_JSONFORMS_URL
                                        + (path ? "?path=/forms/Read" : "?deployment=forms/Read")))
                .addString("forms/Read.schema.json", schema)
                .deploy()
                .getId();
    }

    private static JsonNode json(TypedValue value) throws Exception {
        return MAPPER.readTree(((SerializableValue) value).getValueSerialized());
    }

    @Test
    void dynamicReferencesKeepRecursiveSecretsOutOfReadResponses() throws Exception {
        var variables = Variables.createVariables();
        variables.putValueTyped(
                "profile",
                SpinValues.jsonValue(
                                """
            {"label":"Visible","secret":"Hidden","children":[{"label":"Child","secret":"Hidden"}]}
            """)
                        .create());
        JsonFormsReadFilter.filter(
                variables,
                """
            {"$schema":"https://json-schema.org/draft/2020-12/schema",
             "$defs":{"entry":{"$dynamicAnchor":"entry","type":"object","properties":{
               "label":{},"secret":{"writeOnly":true},"children":{"type":"array","items":{"$dynamicRef":"#entry"}}}}},
             "properties":{"profile":{"$ref":"#/$defs/entry"}}}
            """);
        assertEquals(
                MAPPER.readTree(
                        """
            {"label":"Visible","children":[{"label":"Child"}]}
            """),
                json(variables.getValueTyped("profile")));
    }

    @Test
    void unevaluatedPropertiesHonorWriteOnlyAnnotations() throws Exception {
        var variables = Variables.createVariables();
        variables.putValueTyped(
                "profile",
                SpinValues.jsonValue(
                                """
            {"label":"Visible","secret":"Hidden"}
            """)
                        .create());
        JsonFormsReadFilter.filter(
                variables,
                """
            {"$schema":"https://json-schema.org/draft/2020-12/schema","properties":{
              "profile":{"type":"object","properties":{"label":{}},"unevaluatedProperties":{"writeOnly":true}}}}
            """);
        assertEquals(
                MAPPER.readTree(
                        """
            {"label":"Visible"}
            """),
                json(variables.getValueTyped("profile")));
    }

    @Test
    void recursiveReferencesKeepNestedSecretsOutOfReadResponses() throws Exception {
        var variables =
                Variables.createVariables()
                        .putValue("label", "Visible")
                        .putValue("secret", "Hidden");
        variables.putValueTyped(
                "children",
                SpinValues.jsonValue(
                                """
            [{"label":"Child","secret":"Hidden"}]
            """)
                        .create());
        JsonFormsReadFilter.filter(
                variables,
                """
            {"$schema":"https://json-schema.org/draft/2019-09/schema","$recursiveAnchor":true,
             "type":"object","properties":{"label":{},"secret":{"writeOnly":true},
             "children":{"type":"array","items":{"$recursiveRef":"#"}}}}
            """);
        assertFalse(variables.containsKey("secret"));
        assertEquals(
                MAPPER.readTree(
                        """
            [{"label":"Child"}]
            """),
                json(variables.getValueTyped("children")));
    }
}
