package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Schema;
import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;
import io.github.kchobantonov.camunda.jsonforms.plugin.validation.JsonFormsValidator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.camunda.bpm.engine.AuthorizationException;
import org.camunda.bpm.engine.BadUserRequestException;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.camunda.bpm.engine.task.DelegationState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JsonFormsTaskActionsTest {
    private ProcessEngine engine;
    private final Map<Object, Object> beans = new HashMap<>();
    private final AtomicInteger validations = new AtomicInteger();
    private String instance;
    private String task;
    static final String BPMN =
            """
        <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:camunda="http://camunda.org/schema/1.0/bpmn" targetNamespace="test">
          <error id="rejected" errorCode="REJECT"/><escalation id="review" escalationCode="REVIEW"/>
          <process id="actions" isExecutable="true" camunda:historyTimeToLive="1">
            <startEvent id="start"/><sequenceFlow id="flow" sourceRef="start" targetRef="work"/>
            <userTask id="work" camunda:formKey="embedded:app:webjars/forms/jsonforms.html?deployment=forms/Actions">
              <extensionElements><camunda:properties><camunda:property name="jsonFormsValidator" value="${jsonFormsValidator}"/></camunda:properties></extensionElements>
            </userTask>
            <boundaryEvent id="error" attachedToRef="work"><errorEventDefinition errorRef="rejected"/></boundaryEvent>
            <sequenceFlow id="errorFlow" sourceRef="error" targetRef="errorReview"/><userTask id="errorReview"/>
            <boundaryEvent id="escalation" attachedToRef="work" cancelActivity="false"><escalationEventDefinition escalationRef="review"/></boundaryEvent>
            <sequenceFlow id="escalationFlow" sourceRef="escalation" targetRef="escalationReview"/><userTask id="escalationReview"/>
          </process>
        </definitions>
        """;
    static final String SCHEMA =
            """
        {"type":"object","properties":{
           "intent":{"enum":["complete","resolve","error","escalate"]},
           "approval":{"const":true},"requestId":{"$ref":"#/definitions/id"},
           "result":{"const":"reviewed"},"reason":{"$ref":"#/definitions/reason"},"severity":{"const":"manual"}},
         "additionalProperties":false,
         "definitions":{"reason":{"type":"string","minLength":5},"id":{"readOnly":true}},
         "allOf":[
           {"if":{"not":{"required":["intent"]}},"then":{"required":["approval"]}},
           {"if":{"properties":{"intent":{"const":"complete"}},"required":["intent"]},"then":{"required":["approval"]}},
           {"if":{"properties":{"intent":{"const":"resolve"}},"required":["intent"]},"then":{"required":["result"]}},
           {"if":{"properties":{"intent":{"const":"error"}},"required":["intent"]},"then":{"required":["reason"]}},
           {"if":{"properties":{"intent":{"const":"escalate"}},"required":["intent"]},"then":{"required":["severity"]}}]}
        """;

    private void open(boolean actions, boolean formValidator) {
        var config = new StandaloneInMemProcessEngineConfiguration();
        config.setJdbcUrl("jdbc:h2:mem:actions-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        config.setProcessEngineName("actions-" + System.nanoTime());
        config.setJobExecutorActivate(false);
        beans.put(
                "jsonFormsValidator",
                new DefaultJsonFormsValidator(null, true) {
                    @Override
                    protected void additionalValidations(Schema schema, ObjectNode object) {
                        validations.incrementAndGet();
                    }
                });
        config.setBeans(beans);
        config.setProcessEnginePlugins(
                List.of(
                        new JsonFormsParseListenerProcessEnginePlugin(),
                        new JsonFormsTaskServicePlugin(true, actions)));
        engine = config.buildProcessEngine();
        var deployment =
                engine.getRepositoryService()
                        .createDeployment()
                        .addString(
                                "actions.bpmn",
                                formValidator
                                        ? BPMN
                                        : BPMN.replace(
                                                "<camunda:property name=\"jsonFormsValidator\" value=\"${jsonFormsValidator}\"/>",
                                                ""))
                        .addString("forms/Actions.schema.json", SCHEMA)
                        .deploy();
        var definition =
                engine.getRepositoryService()
                        .createProcessDefinitionQuery()
                        .deploymentId(deployment.getId())
                        .singleResult();
        instance =
                engine.getRuntimeService()
                        .startProcessInstanceById(
                                definition.getId(), Map.of("requestId", "server-owned"))
                        .getId();
        task =
                engine.getTaskService()
                        .createTaskQuery()
                        .processInstanceId(instance)
                        .singleResult()
                        .getId();
    }

    @AfterEach
    void close() {
        if (engine != null) engine.close();
    }

    private Map<String, Object> valid(String action) {
        return switch (action) {
            case "resolve" -> Map.of("intent", "resolve", "result", "reviewed");
            case "bpmnError" -> Map.of("intent", "error", "reason", "Valid reason");
            default -> Map.of("intent", "escalate", "severity", "manual");
        };
    }

    private void invoke(String action, Map<String, Object> values) {
        switch (action) {
            case "resolve" -> {
                engine.getTaskService().delegateTask(task, "reviewer");
                engine.getTaskService().resolveTask(task, values);
            }
            case "bpmnError" ->
                    engine.getTaskService().handleBpmnError(task, "REJECT", "Refused", values);
            default -> engine.getTaskService().handleEscalation(task, "REVIEW", values);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"resolve", "bpmnError", "bpmnEscalation"})
    void invalidActionVariablesAreRefusedBeforeStorageOrLifecycleChanges(String action) {
        open(true, true);
        for (String forbidden : List.of("injected", "requestId")) {
            for (Object value : new Object[] {"bad", null}) {
                var input = new HashMap<>(valid(action));
                input.put(forbidden, value);
                assertThrows(JsonFormsValidatorException.class, () -> invoke(action, input));
                assertEquals(
                        Map.of("requestId", "server-owned"),
                        engine.getRuntimeService().getVariables(instance));
                assertEquals(
                        task,
                        engine.getTaskService()
                                .createTaskQuery()
                                .processInstanceId(instance)
                                .singleResult()
                                .getId());
            }
        }
        assertThrows(JsonFormsValidatorException.class, () -> invoke(action, Map.of()));
        assertEquals(0, validations.get());
        invoke(action, valid(action));
        assertEquals(1, validations.get());
        assertEquals("server-owned", engine.getRuntimeService().getVariable(instance, "requestId"));
        if (action.equals("resolve"))
            assertEquals(
                    DelegationState.RESOLVED,
                    engine.getTaskService()
                            .createTaskQuery()
                            .taskId(task)
                            .singleResult()
                            .getDelegationState());
        else if (action.equals("bpmnError"))
            assertEquals(
                    "errorReview",
                    engine.getTaskService()
                            .createTaskQuery()
                            .processInstanceId(instance)
                            .singleResult()
                            .getTaskDefinitionKey());
        else
            assertEquals(
                    2,
                    engine.getTaskService().createTaskQuery().processInstanceId(instance).count());
    }

    @ParameterizedTest
    @ValueSource(strings = {"resolve", "bpmnError", "bpmnEscalation"})
    void unauthorizedActionsDoNotRunTheValidator(String action) {
        open(true, true);
        engine.getProcessEngineConfiguration().setAuthorizationEnabled(true);
        engine.getIdentityService().setAuthenticatedUserId("unprivileged");
        try {
            assertThrows(AuthorizationException.class, () -> invoke(action, valid(action)));
        } finally {
            engine.getIdentityService().clearAuthentication();
        }
        assertEquals(0, validations.get());
        assertEquals(
                Map.of("requestId", "server-owned"),
                engine.getRuntimeService().getVariables(instance));
    }

    @Test
    void overloadsWithoutVariablesCannotBypassRequiredActionPayloads() {
        open(true, true);
        engine.getTaskService().delegateTask(task, "reviewer");
        assertThrows(
                JsonFormsValidatorException.class, () -> engine.getTaskService().resolveTask(task));
        assertThrows(
                JsonFormsValidatorException.class,
                () -> engine.getTaskService().handleBpmnError(task, "REJECT"));
        assertThrows(
                JsonFormsValidatorException.class,
                () -> engine.getTaskService().handleBpmnError(task, "REJECT", "reason"));
        assertThrows(
                JsonFormsValidatorException.class,
                () -> engine.getTaskService().handleEscalation(task, "REVIEW"));
        assertEquals(
                Map.of("requestId", "server-owned"),
                engine.getRuntimeService().getVariables(instance));
    }

    @Test
    void aCustomValidatorReturningFalseAlsoRefusesCompletionAndActions() {
        open(true, true);
        beans.put("jsonFormsValidator", (JsonFormsValidator) (values, scope) -> false);
        assertThrows(
                JsonFormsValidatorException.class,
                () -> engine.getTaskService().complete(task, Map.of("approval", true)));
        for (String action : List.of("resolve", "bpmnError", "bpmnEscalation")) {
            assertThrows(JsonFormsValidatorException.class, () -> invoke(action, valid(action)));
        }
        assertEquals(
                Map.of("requestId", "server-owned"),
                engine.getRuntimeService().getVariables(instance));
    }

    @Test
    void customOptOutAndTasksWithoutAValidatorRetainNativeBehavior() {
        open(true, false);
        invoke("resolve", Map.of("unrestricted", true));
        assertEquals(true, engine.getRuntimeService().getVariable(instance, "unrestricted"));
        assertEquals(0, validations.get());
    }

    @Test
    void disabledActionGuardRetainsTheCompatibilityBehavior() {
        open(false, true);
        invoke("resolve", Map.of("unrestricted", true));
        assertEquals(true, engine.getRuntimeService().getVariable(instance, "unrestricted"));
        assertEquals(0, validations.get());
    }

    @Test
    void resolveRequiresPendingDelegationAndKeepsAssignmentOnRefusal() {
        open(true, true);
        engine.getTaskService().setAssignee(task, "reviewer");
        assertThrows(
                BadUserRequestException.class,
                () -> engine.getTaskService().resolveTask(task, valid("resolve")));
        assertEquals(
                "reviewer",
                engine.getTaskService()
                        .createTaskQuery()
                        .taskId(task)
                        .singleResult()
                        .getAssignee());
        assertEquals(0, validations.get());
    }
}
