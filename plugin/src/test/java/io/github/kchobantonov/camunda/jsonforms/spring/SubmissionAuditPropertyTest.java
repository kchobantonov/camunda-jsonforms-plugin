package io.github.kchobantonov.camunda.jsonforms.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsPathResourceResolver;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsSubmissionAudit;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsTaskServicePlugin;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import org.camunda.bpm.engine.impl.cfg.ProcessEnginePlugin;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeansException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

class SubmissionAuditPropertyTest {
    @ParameterizedTest
    @ValueSource(strings = {"unset", "false", "true"})
    void propertiesControlTheActualFormAndTaskServicePaths(String setting) throws Exception {
        try (var context = new AnnotationConfigApplicationContext()) {
            var properties = new HashMap<String, Object>();
            if (!setting.equals("unset"))
                properties.put("camunda.jsonforms.submission-audit.enabled", setting);
            properties.put(
                    "camunda.jsonforms.submission-audit.variable-name", "__acceptedSubmission");
            properties.put("camunda.jsonforms.submission-audit.excluded-variables[0]", "secret");
            context.getEnvironment()
                    .getPropertySources()
                    .addFirst(new MapPropertySource("audit", properties));
            context.registerBean(JsonFormsPathResourceResolver.class, () -> path -> null);
            context.register(JsonFormsPluginConfig.class);
            context.refresh();
            boolean enabled = setting.equals("true");
            assertEquals(enabled, context.getBean(JsonFormsSubmissionAudit.class).isEnabled());
            assertEquals(
                    enabled ? 1 : 0,
                    context.getBeansOfType(JsonFormsTaskServicePlugin.class).size());
            var config = new StandaloneInMemProcessEngineConfiguration();
            config.setJdbcUrl(
                    "jdbc:h2:mem:audit-property-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
            config.setProcessEngineName("audit-property-" + System.nanoTime());
            config.setJobExecutorActivate(false);
            config.setBeans(Map.of("jsonFormsValidator", context.getBean("jsonFormsValidator")));
            config.setProcessEnginePlugins(
                    new ArrayList<>(context.getBeansOfType(ProcessEnginePlugin.class).values()));
            var engine = config.buildProcessEngine();
            try {
                engine.getRepositoryService()
                        .createDeployment()
                        .addClasspathResource("variable-roundtrip.bpmn")
                        .addString("forms/Variables.schema.json", "{\"type\":\"object\"}")
                        .deploy();
                for (String route : new String[] {"submit-form", "resolve"}) {
                    String instance =
                            engine.getRuntimeService()
                                    .startProcessInstanceByKey("variableRoundTrip")
                                    .getId();
                    String task =
                            engine.getTaskService()
                                    .createTaskQuery()
                                    .processInstanceId(instance)
                                    .singleResult()
                                    .getId();
                    var input =
                            Map.<String, Object>of("label", "accepted", "secret", "excluded-value");
                    if (route.equals("submit-form"))
                        engine.getFormService().submitTaskForm(task, input);
                    else {
                        engine.getTaskService().delegateTask(task, "reviewer");
                        engine.getTaskService().resolveTask(task, input);
                    }
                    var historic =
                            engine.getHistoryService()
                                    .createHistoricVariableInstanceQuery()
                                    .taskIdIn(task)
                                    .variableName("__acceptedSubmission")
                                    .singleResult();
                    if (enabled) {
                        assertNotNull(historic);
                        var snapshot = new ObjectMapper().readTree((String) historic.getValue());
                        assertEquals(
                                "string", snapshot.path("variableTypes").path("label").asText());
                        assertFalse(snapshot.has("variables"));
                        assertEquals(
                                "accepted",
                                engine.getHistoryService()
                                        .createHistoricVariableInstanceQuery()
                                        .taskIdIn(task)
                                        .variableName("label")
                                        .singleResult()
                                        .getValue());
                        assertNull(
                                engine.getHistoryService()
                                        .createHistoricVariableInstanceQuery()
                                        .taskIdIn(task)
                                        .variableName("secret")
                                        .singleResult());
                    } else assertNull(historic);
                }
            } finally {
                engine.close();
            }
        }
    }

    @Test
    void blankSnapshotNamesFailAtStartup() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment()
                    .getPropertySources()
                    .addFirst(
                            new MapPropertySource(
                                    "audit",
                                    Map.of(
                                            "camunda.jsonforms.submission-audit.enabled", "true",
                                            "camunda.jsonforms.submission-audit.variable-name",
                                                    " ")));
            context.registerBean(JsonFormsPathResourceResolver.class, () -> path -> null);
            context.register(JsonFormsPluginConfig.class);
            assertThrows(BeansException.class, context::refresh);
        }
    }
}
