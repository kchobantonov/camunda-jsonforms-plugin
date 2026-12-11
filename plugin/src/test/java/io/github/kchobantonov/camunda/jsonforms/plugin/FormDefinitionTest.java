package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.camunda.bpm.engine.ProcessEngineException;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.junit.jupiter.api.Test;

class FormDefinitionTest {
    private Function<String, InputStream> source(Map<String, String> resources) {
        return name ->
                resources.containsKey(name)
                        ? new ByteArrayInputStream(
                                resources.get(name).getBytes(StandardCharsets.UTF_8))
                        : null;
    }

    @Test
    void editorInlineAndReferencedPartsResolveWithoutChangingLegacyLocations() {
        var open =
                source(
                        Map.of(
                                "forms/start.form.json",
                                """
            {"schema":{"type":"object"},"resources":{"uischema":"ui/layout.json"},
             "data":{"label":"initial"},"config":{"trim":true},"i18n":{"en":{}},"custom":{"kept":true}}
            """,
                                "forms/ui/layout.json",
                                "{\"type\":\"VerticalLayout\",\"elements\":[]}"));
        var model = JsonFormsResources.resolve("forms/start.form.json", open);
        assertTrue(model.path("schema").isObject());
        assertEquals("VerticalLayout", model.path("uischema").path("type").asText());
        assertTrue(model.path("custom").path("kept").asBoolean());
        assertFalse(model.has("resources"));
        assertFalse(JsonFormsResources.isDefinition("forms/start"));
    }

    @Test
    void invalidReferencesConflictsAndMissingFilesAreRejected() {
        for (String reference :
                List.of(
                        "../secret.json",
                        "/secret.json",
                        "https://host/model.json",
                        "a\\\\b.json",
                        "model.js",
                        "start.form.json")) {
            var open =
                    source(
                            Map.of(
                                    "forms/start.form.json",
                                    "{\"resources\":{\"schema\":\"" + reference + "\"}}"));
            assertThrows(
                    ProcessEngineException.class,
                    () -> JsonFormsResources.resolve("forms/start.form.json", open));
        }
        for (String json :
                List.of(
                        "{\"schema\":{},\"resources\":{\"schema\":\"missing.json\"}}",
                        "{\"resources\":{\"schema\":\"missing.json\"}}",
                        "{\"resources\":[]}",
                        "{\"resources\":{\"wrong\":\"part.json\"}}",
                        "{} {}")) {
            assertThrows(
                    ProcessEngineException.class,
                    () ->
                            JsonFormsResources.resolve(
                                    "forms/start.form.json",
                                    source(Map.of("forms/start.form.json", json))));
        }
    }

    @Test
    void deployedDefinitionUsesTheSameSchemaForRenderingReadFilteringAndSubmission()
            throws Exception {
        var config = new StandaloneInMemProcessEngineConfiguration();
        config.setJdbcUrl("jdbc:h2:mem:manifest-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        config.setProcessEngineName("manifest-" + System.nanoTime());
        config.setJobExecutorActivate(false);
        config.setBeans(Map.of("jsonFormsValidator", new DefaultJsonFormsValidator(null)));
        config.setProcessEnginePlugins(
                List.of(
                        new JsonFormsParseListenerProcessEnginePlugin(),
                        new JsonFormsFormServicePlugin(path -> null),
                        new JsonFormsTaskServicePlugin()));
        var engine = config.buildProcessEngine();
        try {
            engine.getRepositoryService()
                    .createDeployment()
                    .addString(
                            "model.bpmn",
                            """
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:camunda="http://camunda.org/schema/1.0/bpmn" targetNamespace="test">
                 <process id="model" isExecutable="true" camunda:historyTimeToLive="1">
                  <startEvent id="start"/><sequenceFlow id="flow" sourceRef="start" targetRef="task"/>
                  <userTask id="task" camunda:formKey="embedded:app:webjars/forms/jsonforms.html?deployment=forms/start.form.json">
                   <extensionElements><camunda:properties><camunda:property name="jsonFormsValidator" value="${jsonFormsValidator}"/></camunda:properties></extensionElements>
                  </userTask>
                 </process>
                </definitions>
                """)
                    .addString(
                            "forms/start.form.json",
                            """
                    {"resources":{"schema":"models/input.json"},"config":{"trim":true},"data":{"label":"default"}}
                    """)
                    .addString(
                            "forms/models/input.json",
                            """
                    {"type":"object","properties":{"label":{"const":"accepted"},"secret":{"writeOnly":true}},"required":["label"]}
                    """)
                    .deploy();
            var instance =
                    engine.getRuntimeService()
                            .startProcessInstanceByKey(
                                    "model", Map.of("label", "accepted", "secret", "hidden"));
            String task =
                    engine.getTaskService()
                            .createTaskQuery()
                            .processInstanceId(instance.getId())
                            .singleResult()
                            .getId();
            try (var input = engine.getFormService().getDeployedTaskForm(task)) {
                var bundle = new ObjectMapper().readTree(input);
                assertEquals(
                        "accepted",
                        bundle.path("schema")
                                .path("properties")
                                .path("label")
                                .path("const")
                                .asText());
                assertTrue(bundle.path("config").path("trim").asBoolean());
            }
            assertEquals(
                    Set.of("label"), engine.getFormService().getTaskFormVariables(task).keySet());
            assertThrows(
                    JsonFormsValidatorException.class,
                    () -> engine.getTaskService().complete(task, Map.of("label", "invalid")));
            engine.getTaskService().complete(task, Map.of("label", "accepted"));
        } finally {
            engine.close();
        }
    }
}
