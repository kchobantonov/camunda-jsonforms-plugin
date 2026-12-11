package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.camunda.bpm.engine.rest.impl.CamundaRestResources;
import org.junit.jupiter.api.Test;

class JsonFormsStandalonePluginTest {
    @Test
    void sharedEngineBootstrapsServicesAndValidatorWithoutSpring() {
        var configuration = new StandaloneInMemProcessEngineConfiguration();
        configuration.setJdbcUrl(
                "jdbc:h2:mem:standalone-jsonforms-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        configuration.setProcessEngineName("standalone-jsonforms-" + System.nanoTime());
        configuration.setJobExecutorActivate(false);
        configuration.setBeans(Map.of("existing", "kept"));
        configuration.setProcessEnginePlugins(List.of(new JsonFormsStandalonePlugin()));
        var engine = configuration.buildProcessEngine();
        try {
            assertEquals("kept", configuration.getBeans().get("existing"));
            assertNotNull(configuration.getBeans().get("jsonFormsValidator"));
            assertInstanceOf(JsonFormsFormService.class, engine.getFormService());
            assertInstanceOf(JsonFormsRuntimeService.class, engine.getRuntimeService());
            var tasks = (JsonFormsTaskService) engine.getTaskService();
            assertTrue(tasks.isCompletionValidationEnabled());
            assertTrue(tasks.isActionValidationEnabled());
            engine.getRepositoryService()
                    .createDeployment()
                    .addClasspathResource("variable-roundtrip.bpmn")
                    .addString(
                            "forms/Variables.schema.json",
                            """
                                    {"type":"object","properties":{"label":{"type":"string"}},"required":["label"],"additionalProperties":false}
                                    """)
                    .deploy();
            String instance =
                    engine.getRuntimeService()
                            .startProcessInstanceByKey("variableRoundTrip")
                            .getId();
            String task =
                    tasks.createTaskQuery().processInstanceId(instance).singleResult().getId();
            assertThrows(
                    JsonFormsValidatorException.class,
                    () -> tasks.complete(task, Map.of("extra", true)));
            tasks.delegateTask(task, "reviewer");
            assertThrows(
                    JsonFormsValidatorException.class,
                    () -> tasks.resolveTask(task, Map.of("extra", true)));
            assertThrows(
                    JsonFormsValidatorException.class,
                    () -> tasks.handleBpmnError(task, "REJECT", null, Map.of("extra", true)));
            assertThrows(
                    JsonFormsValidatorException.class,
                    () -> tasks.handleEscalation(task, "REVIEW", Map.of("extra", true)));
            assertTrue(engine.getRuntimeService().getVariables(instance).isEmpty());
            tasks.resolveTask(task, Map.of("label", "accepted"));
            tasks.complete(task, Map.of("label", "accepted"));
            assertEquals("accepted", engine.getRuntimeService().getVariable(instance, "label"));
        } finally {
            engine.close();
        }
    }

    @Test
    void standaloneRestKeepsNativeResourcesAndAddsStructuredValidationFailures() {
        var classes = new JsonFormsStandaloneRestApplication().getClasses();
        assertTrue(classes.containsAll(CamundaRestResources.getResourceClasses()));
        assertTrue(classes.contains(JsonFormsRestExceptionHandler.class));
        assertTrue(classes.contains(JsonFormsValidatorExceptionHandler.class));
    }
}
