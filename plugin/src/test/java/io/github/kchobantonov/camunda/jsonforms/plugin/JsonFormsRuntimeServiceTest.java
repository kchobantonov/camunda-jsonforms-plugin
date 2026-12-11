package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.camunda.bpm.engine.AuthorizationException;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.delegate.VariableScope;
import org.camunda.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.camunda.bpm.engine.impl.cfg.ProcessEnginePlugin;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.camunda.bpm.engine.runtime.ProcessInstantiationBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JsonFormsRuntimeServiceTest {
    private ProcessEngine engine;
    private Runnable duringValidation = () -> {};
    private final AtomicInteger runs = new AtomicInteger();
    private static final String BPMN =
            """
        <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
          xmlns:camunda="http://camunda.org/schema/1.0/bpmn" targetNamespace="test">
          <process id="guardedStart" isExecutable="true" camunda:historyTimeToLive="P1D">
            <startEvent id="start" camunda:formKey="embedded:app:webjars/forms/jsonforms.html?deployment=forms/Start">
              <extensionElements><camunda:properties>
                <camunda:property name="jsonFormsValidator" value="${jsonFormsValidator}"/>
              </camunda:properties></extensionElements>
            </startEvent>
            <sequenceFlow id="flow" sourceRef="start" targetRef="review"/>
            <userTask id="review"/>
          </process>
        </definitions>
        """;

    private void open(boolean guarded) {
        var config = new StandaloneInMemProcessEngineConfiguration();
        config.setJdbcUrl("jdbc:h2:mem:start-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        config.setProcessEngineName("start-" + System.nanoTime());
        config.setJobExecutorActivate(false);
        config.setBeans(
                Map.of(
                        "jsonFormsValidator",
                        new DefaultJsonFormsValidator(null) {
                            @Override
                            public boolean validate(
                                    Map<String, Object> values, VariableScope scope) {
                                runs.incrementAndGet();
                                duringValidation.run();
                                return super.validate(values, scope);
                            }
                        }));
        var plugins = new ArrayList<ProcessEnginePlugin>();
        plugins.add(new JsonFormsParseListenerProcessEnginePlugin());
        if (guarded) plugins.add(new JsonFormsRuntimeServicePlugin());
        config.setProcessEnginePlugins(plugins);
        engine = config.buildProcessEngine();
    }

    private String deploy(String tenant, boolean validator) {
        var deployment = engine.getRepositoryService().createDeployment();
        if (tenant != null) deployment.tenantId(tenant);
        deployment.addString(
                "start.bpmn",
                validator ? BPMN : BPMN.replace("${jsonFormsValidator}", "${permissive}"));
        deployment.addString(
                "forms/Start.schema.json",
                """
            {"type":"object","properties":{"label":{"type":"string","minLength":1},
              "identifier":{"readOnly":true}},"required":["label"],"additionalProperties":false}
            """);
        var deployed = deployment.deploy();
        return engine.getRepositoryService()
                .createProcessDefinitionQuery()
                .deploymentId(deployed.getId())
                .singleResult()
                .getId();
    }

    @AfterEach
    void close() {
        if (engine != null) {
            engine.close();
            engine = null;
        }
        runs.set(0);
        duringValidation = () -> {};
    }

    @ParameterizedTest
    @ValueSource(strings = {"key", "id", "return"})
    void rejectsInvalidSubmissionsWithoutCreatingAnInstance(String route) {
        open(true);
        String id = deploy(null, true);
        for (Map<String, Object> invalid :
                List.<Map<String, Object>>of(
                        Map.of(),
                        Map.of("label", ""),
                        Map.of("label", "ok", "extra", true),
                        Map.of("label", "ok", "identifier", "changed"))) {
            assertThrows(JsonFormsValidatorException.class, () -> start(route, id, invalid));
            assertEquals(0, engine.getRuntimeService().createProcessInstanceQuery().count());
        }
        start(route, id, Map.of("label", "valid"));
        assertEquals(1, engine.getRuntimeService().createProcessInstanceQuery().count());
        assertEquals(5, runs.get());
    }

    private void start(String route, String id, Map<String, Object> values) {
        if (route.equals("key")) {
            engine.getRuntimeService().startProcessInstanceByKey("guardedStart", values);
            return;
        }
        if (route.equals("id")) {
            engine.getRuntimeService().startProcessInstanceById(id, values);
            return;
        }
        ProcessInstantiationBuilder builder =
                engine.getRuntimeService().createProcessInstanceById(id);
        switch (route) {
            case "before", "local" -> builder.startBeforeActivity("review");
            case "after" -> builder.startAfterActivity("start");
            case "transition" -> builder.startTransition("flow");
        }
        if (route.equals("local")) builder.setVariablesLocal(values);
        else builder.setVariables(values);
        builder.executeWithVariablesInReturn();
    }

    @Test
    void instructionVariablesCannotOverwriteValidatedProcessVariables() {
        open(true);
        String id = deploy(null, true);
        assertThrows(
                JsonFormsValidatorException.class,
                () ->
                        engine.getRuntimeService()
                                .createProcessInstanceById(id)
                                .setVariable("label", "valid")
                                .startBeforeActivity("review")
                                .setVariable("identifier", "forbidden")
                                .execute());
        assertThrows(
                JsonFormsValidatorException.class,
                () ->
                        engine.getRuntimeService()
                                .createProcessInstanceById(id)
                                .setVariable("label", "valid")
                                .startBeforeActivity("review")
                                .setVariableLocal("identifier", "forbidden")
                                .execute());
        assertEquals(0, engine.getRuntimeService().createProcessInstanceQuery().count());
    }

    @Test
    void tenantlessSelectionUsesTheEngineResolver() {
        open(true);
        String shared = deploy(null, true);
        deploy("tenant-a", true);
        var instance =
                engine.getRuntimeService()
                        .createProcessInstanceByKey("guardedStart")
                        .processDefinitionWithoutTenantId()
                        .setVariable("label", "valid")
                        .execute();
        assertEquals(shared, instance.getProcessDefinitionId());
        assertNull(instance.getTenantId());
        assertEquals(
                "tenant-a",
                engine.getRuntimeService()
                        .createProcessInstanceByKey("guardedStart")
                        .processDefinitionTenantId("tenant-a")
                        .setVariable("label", "valid")
                        .execute()
                        .getTenantId());
    }

    @Test
    void ordinaryStartAndFormSubmissionValidateExactlyOnce() {
        open(true);
        String id = deploy(null, true);
        engine.getRuntimeService().startProcessInstanceById(id, Map.of("label", "valid"));
        assertEquals(1, runs.get());
        engine.getFormService().submitStartForm(id, Map.of("label", "valid"));
        assertEquals(2, runs.get());
    }

    @Test
    void unauthorizedCallerDoesNotRunTheValidator() {
        open(true);
        String id = deploy(null, true);
        engine.getProcessEngineConfiguration().setAuthorizationEnabled(true);
        engine.getIdentityService().setAuthenticatedUserId("unprivileged");
        try {
            assertThrows(
                    AuthorizationException.class,
                    () -> engine.getRuntimeService().startProcessInstanceById(id, Map.of()));
            assertEquals(0, runs.get());
        } finally {
            engine.getIdentityService().clearAuthentication();
        }
    }

    @Test
    void optInLeavesExistingDirectStartsUnchanged() {
        open(false);
        String id = deploy(null, true);
        engine.getRuntimeService().startProcessInstanceById(id, Map.of("extra", true));
        assertEquals(0, runs.get());
    }

    @Test
    void processWithoutAFormIsUnchanged() {
        open(true);
        String plain =
                BPMN.replaceAll("(?s)<startEvent.*?</startEvent>", "<startEvent id=\"start\"/>")
                        .replace("guardedStart", "plainStart");
        engine.getRepositoryService().createDeployment().addString("plain.bpmn", plain).deploy();
        var instance =
                engine.getRuntimeService()
                        .startProcessInstanceByKey("plainStart", Map.of("extra", true));
        engine.getTaskService()
                .complete(
                        engine.getTaskService()
                                .createTaskQuery()
                                .processInstanceId(instance.getId())
                                .singleResult()
                                .getId());
        engine.getRuntimeService()
                .restartProcessInstances(instance.getProcessDefinitionId())
                .processInstanceIds(instance.getId())
                .startBeforeActivity("review")
                .execute();
        assertEquals(1, engine.getRuntimeService().createProcessInstanceQuery().count());
        engine.getRuntimeService()
                .createProcessInstanceById(instance.getProcessDefinitionId())
                .startBeforeActivity("review")
                .execute();
        assertEquals(2, engine.getRuntimeService().createProcessInstanceQuery().count());
        assertEquals(0, runs.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {"before", "after", "transition", "local"})
    void guardedStartInstructionsAreRefusedEvenWithValidVariables(String route) {
        open(true);
        String id = deploy(null, true);
        assertThrows(
                JsonFormsValidatorException.class,
                () -> start(route, id, Map.of("label", "valid")));
        assertEquals(0, engine.getRuntimeService().createProcessInstanceQuery().count());
        assertEquals(0, runs.get());
    }

    @Test
    void guardedRestartIsRefusedSynchronouslyAndAsynchronously() {
        open(true);
        String definition = deploy(null, true);
        String id =
                engine.getRuntimeService()
                        .startProcessInstanceById(definition, Map.of("label", "valid"))
                        .getId();
        engine.getTaskService()
                .complete(
                        engine.getTaskService()
                                .createTaskQuery()
                                .processInstanceId(id)
                                .singleResult()
                                .getId());
        assertThrows(
                JsonFormsValidatorException.class,
                () ->
                        engine.getRuntimeService()
                                .restartProcessInstances(definition)
                                .processInstanceIds(id)
                                .startBeforeActivity("review")
                                .execute());
        assertThrows(
                JsonFormsValidatorException.class,
                () ->
                        engine.getRuntimeService()
                                .restartProcessInstances(definition)
                                .processInstanceIds(id)
                                .startBeforeActivity("review")
                                .executeAsync());
        assertEquals(0, engine.getRuntimeService().createProcessInstanceQuery().count());
    }

    @Test
    void theDefinitionValidatedIsTheDefinitionStartedEvenIfDeploymentChangesDuringValidation() {
        open(true);
        String original = deploy(null, true);
        duringValidation =
                () -> {
                    duringValidation = () -> {};
                    ((ProcessEngineConfigurationImpl) engine.getProcessEngineConfiguration())
                            .getCommandExecutorTxRequiresNew()
                            .execute(
                                    context -> {
                                        engine.getRepositoryService()
                                                .createDeployment()
                                                .addString("newer.bpmn", BPMN)
                                                .addString(
                                                        "forms/Start.schema.json",
                                                        "{\"type\":\"object\"}")
                                                .deploy();
                                        return null;
                                    });
                };
        var builder =
                engine.getRuntimeService()
                        .createProcessInstanceByKey("guardedStart")
                        .setVariable("label", "valid");
        assertEquals(original, builder.execute().getProcessDefinitionId());
        Assertions.assertNotEquals(original, builder.execute().getProcessDefinitionId());
    }
}
