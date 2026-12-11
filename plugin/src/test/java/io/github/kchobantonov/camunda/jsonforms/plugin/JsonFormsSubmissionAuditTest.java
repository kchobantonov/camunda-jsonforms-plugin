package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.camunda.bpm.engine.AuthorizationException;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.ProcessEngineException;
import org.camunda.bpm.engine.delegate.TaskListener;
import org.camunda.bpm.engine.history.HistoricVariableUpdate;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.camunda.bpm.engine.variable.Variables;
import org.camunda.bpm.engine.variable.value.FileValue;
import org.camunda.bpm.engine.variable.value.ObjectValue;
import org.camunda.spin.plugin.impl.SpinProcessEnginePlugin;
import org.camunda.spin.plugin.variable.SpinValues;
import org.camunda.spin.plugin.variable.value.JsonValue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Real engine snapshots, listener ordering, history retention and transactional failure. */
class JsonFormsSubmissionAuditTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String NAME = JsonFormsSubmissionAudit.DEFAULT_VARIABLE_NAME;
    private ProcessEngine engine;
    private String instance;
    private String task;
    private final List<JsonNode> observed = new ArrayList<>();
    private final List<Map<String, Object>> observedVariables = new ArrayList<>();
    private boolean failListener;

    private void open(boolean enabled, String history, List<String> excluded) {
        var audit = new JsonFormsSubmissionAudit(enabled, NAME, excluded);
        var config = new StandaloneInMemProcessEngineConfiguration();
        config.setProcessEngineName("audit-" + System.nanoTime());
        config.setJdbcUrl("jdbc:h2:mem:audit-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        config.setJobExecutorActivate(false);
        config.setHistory(history);
        config.setBeans(
                Map.of(
                        "jsonFormsValidator",
                        new DefaultJsonFormsValidator(null, true),
                        "auditListener",
                        (TaskListener)
                                delegate -> {
                                    Object snapshot = delegate.getVariableLocal(NAME);
                                    observedVariables.add(
                                            new HashMap<>(delegate.getVariablesLocal()));
                                    try {
                                        observed.add(
                                                snapshot == null
                                                        ? null
                                                        : JSON.readTree((String) snapshot));
                                    } catch (Exception exception) {
                                        throw new IllegalStateException(exception);
                                    }
                                    assertEquals(true, delegate.getVariable("approval"));
                                    if (failListener)
                                        throw new IllegalStateException("listener refused");
                                }));
        config.setProcessEnginePlugins(
                List.of(
                        new SpinProcessEnginePlugin(),
                        new JsonFormsParseListenerProcessEnginePlugin(audit),
                        // Audit itself enforces the declared validator on all covered task
                        // commands.
                        new JsonFormsTaskServicePlugin(false, false, audit)));
        engine = config.buildProcessEngine();
        String bpmn =
                JsonFormsTaskActionsTest.BPMN.replace(
                        "</camunda:properties>",
                        "</camunda:properties>"
                                + "<camunda:taskListener event=\"complete\" delegateExpression=\"${auditListener}\"/>");
        engine.getRepositoryService()
                .createDeployment()
                .addString("audit.bpmn", bpmn)
                .addString("forms/Actions.schema.json", JsonFormsTaskActionsTest.SCHEMA)
                .deploy();
        instance =
                engine.getRuntimeService()
                        .startProcessInstanceByKey("actions", Map.of("requestId", "server-owned"))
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

    private JsonNode historic(String id) throws Exception {
        var value =
                engine.getHistoryService()
                        .createHistoricVariableInstanceQuery()
                        .taskIdIn(id)
                        .variableName(NAME)
                        .singleResult();
        return value == null ? null : JSON.readTree((String) value.getValue());
    }

    private void complete(String route, Map<String, Object> values) {
        switch (route) {
            case "submit-form" -> engine.getFormService().submitTaskForm(task, values);
            case "return" -> {
                var returned =
                        engine.getTaskService().completeWithVariablesInReturn(task, values, false);
                assertFalse(returned.containsKey(NAME));
            }
            default -> engine.getTaskService().complete(task, values);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"submit-form", "complete", "return"})
    void snapshotIsAvailableToListenerAndRetainedPerTaskAtAuditHistory(String route)
            throws Exception {
        open(true, "audit", List.of());
        engine.getIdentityService().setAuthenticatedUserId("reviewer");
        try {
            complete(route, Map.of("approval", true));
        } finally {
            engine.getIdentityService().clearAuthentication();
        }
        assertEquals(1, observed.size());
        JsonNode snapshot = observed.get(0);
        assertFalse(snapshot.has("variables"));
        assertEquals(true, observedVariables.get(0).get("approval"));
        assertEquals(JSON.readTree("{\"approval\":true}"), historicValues(task));
        var typed = JSON.treeToValue(snapshot, JsonFormsSubmissionSnapshot.class);
        assertEquals(2, typed.getVersion());
        assertEquals("boolean", typed.getVariableTypes().get("approval"));
        assertEquals(task, snapshot.path("taskId").asText());
        assertEquals(instance, snapshot.path("processInstanceId").asText());
        assertEquals("work", snapshot.path("taskDefinitionKey").asText());
        assertEquals("reviewer", snapshot.path("userId").asText());
        assertEquals(
                route.equals("submit-form") ? "submit-form" : "complete",
                snapshot.path("action").asText());
        assertDoesNotThrow(() -> Instant.parse(snapshot.path("timestamp").asText()));
        assertDoesNotThrow(() -> UUID.fromString(snapshot.path("submissionId").asText()));
        assertEquals(snapshot, historic(task));
        assertEquals(
                0,
                engine.getRuntimeService()
                        .createVariableInstanceQuery()
                        .variableName(NAME)
                        .count());
    }

    private JsonNode historicValues(String taskId) throws Exception {
        var metadata = JSON.treeToValue(historic(taskId), JsonFormsSubmissionSnapshot.class);
        var result = JSON.createObjectNode();
        for (String name : metadata.getVariableTypes().keySet()) {
            var value =
                    engine.getHistoryService()
                            .createHistoricVariableInstanceQuery()
                            .variableId(metadata.getVariableInstanceIds().get(name))
                            .singleResult();
            assertNotNull(value);
            result.set(name, JSON.valueToTree(value.getValue()));
        }
        return result;
    }

    @Test
    void disabledByDefaultLeavesNoSnapshot() throws Exception {
        open(false, "full", List.of());
        complete("submit-form", Map.of("approval", true));
        assertEquals(1, observed.size());
        assertNull(observed.get(0));
        assertNull(historic(task));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "submit-form",
                "complete",
                "return",
                "resolve",
                "bpmnError",
                "bpmnEscalation"
            })
    void invalidOrForgedSubmissionsWriteNeitherSnapshotNorVariables(String action)
            throws Exception {
        open(true, "full", List.of());
        for (var input :
                List.of(
                        Map.<String, Object>of("extra", true),
                        Map.<String, Object>of(NAME, "forged"))) {
            assertThrows(JsonFormsValidatorException.class, () -> invoke(action, input));
            assertNull(engine.getTaskService().getVariableLocal(task, NAME));
            assertNull(historic(task));
            assertEquals(
                    Map.of("requestId", "server-owned"),
                    engine.getRuntimeService().getVariables(instance));
            assertEquals(
                    1,
                    engine.getTaskService().createTaskQuery().processInstanceId(instance).count());
        }
        assertEquals(0, observed.size());
    }

    private void resolveDelegated(String id, Map<String, Object> values) {
        engine.getTaskService().delegateTask(id, "reviewer");
        engine.getTaskService().resolveTask(id, values);
    }

    private void invoke(String action, Map<String, Object> values) {
        switch (action) {
            case "resolve" -> resolveDelegated(task, values);
            case "bpmnError" ->
                    engine.getTaskService().handleBpmnError(task, "REJECT", "Refused", values);
            case "bpmnEscalation" ->
                    engine.getTaskService().handleEscalation(task, "REVIEW", values);
            default -> complete(action, values);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"resolve", "bpmnError", "bpmnEscalation"})
    void eachActionKeepsItsOwnPayloadAndNativeLifecycle(String action) throws Exception {
        open(true, "audit", List.of());
        var values =
                switch (action) {
                    case "resolve" ->
                            Map.<String, Object>of("intent", "resolve", "result", "reviewed");
                    case "bpmnError" ->
                            Map.<String, Object>of("intent", "error", "reason", "Valid reason");
                    default -> Map.<String, Object>of("intent", "escalate", "severity", "manual");
                };
        invoke(action, values);
        JsonNode snapshot = historic(task);
        assertEquals(action, snapshot.path("action").asText());
        assertEquals(JSON.valueToTree(values), historicValues(task));
        assertFalse(snapshot.has("variables"));
        assertFalse(engine.getRuntimeService().getVariables(instance).containsKey(NAME));
        if (action.equals("bpmnError")) {
            assertNull(engine.getTaskService().createTaskQuery().taskId(task).singleResult());
            assertEquals(
                    "errorReview",
                    engine.getTaskService()
                            .createTaskQuery()
                            .processInstanceId(instance)
                            .singleResult()
                            .getTaskDefinitionKey());
        } else {
            assertEquals(
                    snapshot,
                    JSON.readTree((String) engine.getTaskService().getVariableLocal(task, NAME)));
            if (action.equals("bpmnEscalation"))
                assertEquals(
                        2,
                        engine.getTaskService()
                                .createTaskQuery()
                                .processInstanceId(instance)
                                .count());
        }
    }

    @Test
    void listenerFailureRollsBackSnapshotAndNormalWrites() throws Exception {
        open(true, "full", List.of());
        failListener = true;
        assertThrows(RuntimeException.class, () -> complete("complete", Map.of("approval", true)));
        assertEquals(1, observed.size()); // visible to the listener before the command fails
        assertNotNull(observed.get(0));
        assertNull(engine.getTaskService().getVariableLocal(task, NAME));
        assertNull(historic(task));
        assertEquals(
                Map.of("requestId", "server-owned"),
                engine.getRuntimeService().getVariables(instance));
        failListener = false;
        complete("complete", Map.of("approval", true));
        assertNotNull(historic(task));
    }

    @Test
    void laterFailureRestoresPreviousMetadataAndNativeLocalCopies() throws Exception {
        open(true, "full", List.of());
        invoke("resolve", Map.of("intent", "resolve", "result", "reviewed"));
        JsonNode previous = historic(task);
        failListener = true;
        assertThrows(RuntimeException.class, () -> complete("complete", Map.of("approval", true)));
        assertEquals(previous, historic(task));
        assertEquals(
                previous,
                JSON.readTree((String) engine.getTaskService().getVariableLocal(task, NAME)));
        assertEquals("reviewed", engine.getTaskService().getVariableLocal(task, "result"));
        assertFalse(engine.getTaskService().getVariablesLocal(task).containsKey("approval"));
        assertFalse(engine.getRuntimeService().getVariables(instance).containsKey("approval"));
        assertNotNull(engine.getTaskService().createTaskQuery().taskId(task).singleResult());
    }

    @Test
    void fullHistoryPreservesResolveAndCompleteSnapshotsOnTheSameTask() throws Exception {
        open(true, "full", List.of());
        invoke("resolve", Map.of("intent", "resolve", "result", "reviewed"));
        JsonNode resolved = historic(task);
        complete("complete", Map.of("approval", true));
        JsonNode completed = historic(task);
        assertNotEquals(resolved.path("submissionId"), completed.path("submissionId"));
        var updates =
                engine.getHistoryService()
                        .createHistoricDetailQuery()
                        .taskId(task)
                        .variableUpdates()
                        .list();
        var snapshots = new ArrayList<JsonNode>();
        for (var detail : updates) {
            var update = (HistoricVariableUpdate) detail;
            if (update.getVariableName().equals(NAME))
                snapshots.add(JSON.readTree((String) update.getValue()));
        }
        assertTrue(snapshots.contains(resolved));
        assertTrue(snapshots.contains(completed));
    }

    @Test
    void parallelTasksRetainTheirOwnValuesEvenWhenTheProcessVariableIsOverwritten()
            throws Exception {
        open(true, "audit", List.of());
        engine.getRepositoryService()
                .createDeployment()
                .addString(
                        "parallel-audit.bpmn",
                        """
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:camunda="http://camunda.org/schema/1.0/bpmn" targetNamespace="test">
              <process id="parallelAudit" isExecutable="true" camunda:historyTimeToLive="1">
                <startEvent id="start"/><sequenceFlow id="toSplit" sourceRef="start" targetRef="split"/><parallelGateway id="split"/>
                <sequenceFlow id="toFirst" sourceRef="split" targetRef="first"/>
                <sequenceFlow id="toSecond" sourceRef="split" targetRef="second"/>
                <userTask id="first" camunda:formKey="embedded:app:webjars/forms/jsonforms.html?deployment=forms/Shared">
                  <extensionElements><camunda:properties><camunda:property name="jsonFormsValidator" value="${jsonFormsValidator}"/></camunda:properties></extensionElements>
                </userTask>
                <userTask id="second" camunda:formKey="embedded:app:webjars/forms/jsonforms.html?deployment=forms/Shared">
                  <extensionElements><camunda:properties><camunda:property name="jsonFormsValidator" value="${jsonFormsValidator}"/></camunda:properties></extensionElements>
                </userTask>
              </process>
            </definitions>
            """)
                .addString(
                        "forms/Shared.schema.json",
                        """
                {"type":"object","properties":{"decision":{"type":"string"}},"required":["decision"],"additionalProperties":false}
                """)
                .deploy();
        String parallel =
                engine.getRuntimeService().startProcessInstanceByKey("parallelAudit").getId();
        var tasks =
                engine.getTaskService()
                        .createTaskQuery()
                        .processInstanceId(parallel)
                        .orderByTaskId()
                        .asc()
                        .list();
        engine.getFormService()
                .submitTaskForm(tasks.get(0).getId(), Map.of("decision", "first-value"));
        assertEquals("first-value", engine.getRuntimeService().getVariable(parallel, "decision"));
        assertNull(engine.getTaskService().getVariable(tasks.get(1).getId(), NAME));
        engine.getTaskService().complete(tasks.get(1).getId(), Map.of("decision", "second-value"));
        assertEquals("first-value", historicValues(tasks.get(0).getId()).path("decision").asText());
        assertEquals(
                "second-value", historicValues(tasks.get(1).getId()).path("decision").asText());
    }

    @Test
    void tasksWithoutAValidatorRemainUnauditedAndUnauthorizedCommandsCreateNothing()
            throws Exception {
        open(true, "audit", List.of());
        engine.getProcessEngineConfiguration().setAuthorizationEnabled(true);
        engine.getIdentityService().setAuthenticatedUserId("unprivileged");
        try {
            assertThrows(
                    AuthorizationException.class,
                    () -> complete("complete", Map.of("approval", true)));
        } finally {
            engine.getIdentityService().clearAuthentication();
        }
        assertNull(engine.getTaskService().getVariableLocal(task, NAME));
        assertNull(historic(task));
        invoke("bpmnError", Map.of("intent", "error", "reason", "Valid reason"));
        String review =
                engine.getTaskService()
                        .createTaskQuery()
                        .processInstanceId(instance)
                        .singleResult()
                        .getId();
        engine.getTaskService().resolveTask(review, Map.of("unrestricted", true));
        assertNull(engine.getTaskService().getVariableLocal(review, NAME));
        assertNull(historic(review));
    }

    private void deployPermissiveAuditTask() {
        engine.getRepositoryService()
                .createDeployment()
                .addString(
                        "native-values.bpmn",
                        JsonFormsTaskActionsTest.BPMN.replace(
                                "</process>",
                                "<sequenceFlow id=\"afterWorkFlow\" sourceRef=\"work\" targetRef=\"afterWork\"/>"
                                        + "<userTask id=\"afterWork\"/></process>"))
                .addString(
                        "forms/Actions.schema.json",
                        "{\"type\":\"object\",\"properties\":{\"file\":{\"type\":\"string\",\"format\":\"binary\"}}}")
                .deploy();
        instance =
                engine.getRuntimeService()
                        .startProcessInstanceByKey("actions", Map.of("label", "initial"))
                        .getId();
        task =
                engine.getTaskService()
                        .createTaskQuery()
                        .processInstanceId(instance)
                        .singleResult()
                        .getId();
    }

    @Test
    void resolveThenSubmitUpdatesProcessVariablesAndKeepsEachNativeFileAndHistoricValue()
            throws Exception {
        open(true, "full", List.of());
        deployPermissiveAuditTask();
        var first =
                Map.<String, Object>of(
                        "label",
                        "first",
                        "file",
                        Variables.fileValue("first.txt")
                                .file(new byte[] {1, 2, 3})
                                .mimeType("text/plain")
                                .create());
        invoke("resolve", first);
        var previous = JSON.treeToValue(historic(task), JsonFormsSubmissionSnapshot.class);
        assertEquals("first", engine.getTaskService().getVariableLocal(task, "label"));
        assertEquals("first", engine.getRuntimeService().getVariable(instance, "label"));
        // A parallel branch can change the process value while this task keeps its local copy.
        engine.getRuntimeService().setVariable(instance, "label", "changed-by-another-task");
        engine.getFormService()
                .submitTaskForm(
                        task,
                        Map.of(
                                "label",
                                "final",
                                "file",
                                Variables.fileValue("final.txt")
                                        .file(new byte[] {4, 5, 6, 7})
                                        .mimeType("text/plain")
                                        .create()));
        assertEquals("final", engine.getRuntimeService().getVariable(instance, "label"));
        var latest = JSON.treeToValue(historic(task), JsonFormsSubmissionSnapshot.class);
        assertEquals(
                "final",
                engine.getHistoryService()
                        .createHistoricVariableInstanceQuery()
                        .variableId(latest.getVariableInstanceIds().get("label"))
                        .singleResult()
                        .getValue());
        assertNotEquals(
                previous.getVariableRevisions().get("label"),
                latest.getVariableRevisions().get("label"));
        assertEquals("first", historicUpdate(previous, "label").getValue());
        var previousFile = (FileValue) historicUpdate(previous, "file").getTypedValue();
        var latestFile =
                (FileValue)
                        engine.getHistoryService()
                                .createHistoricVariableInstanceQuery()
                                .variableId(latest.getVariableInstanceIds().get("file"))
                                .singleResult()
                                .getTypedValue();
        assertArrayEquals(new byte[] {1, 2, 3}, previousFile.getValue().readAllBytes());
        assertArrayEquals(new byte[] {4, 5, 6, 7}, latestFile.getValue().readAllBytes());
        assertArrayEquals(
                new byte[] {4, 5, 6, 7},
                ((FileValue) engine.getRuntimeService().getVariableTyped(instance, "file"))
                        .getValue()
                        .readAllBytes());
    }

    private HistoricVariableUpdate historicUpdate(
            JsonFormsSubmissionSnapshot metadata, String name) {
        return engine
                .getHistoryService()
                .createHistoricDetailQuery()
                .variableUpdates()
                .variableInstanceId(metadata.getVariableInstanceIds().get(name))
                .list()
                .stream()
                .map(HistoricVariableUpdate.class::cast)
                .filter(update -> update.getRevision() == metadata.getVariableRevisions().get(name))
                .findFirst()
                .orElseThrow();
    }

    @ParameterizedTest
    @ValueSource(strings = {"complete", "resolve", "bpmnError", "bpmnEscalation"})
    void everyNativeTaskActionStoresIndependentLocalAndProcessFileContent(String action)
            throws Exception {
        open(true, "audit", List.of());
        deployPermissiveAuditTask();
        invoke(
                action,
                Map.of(
                        "file",
                        Variables.fileValue("example.bin").file(new byte[] {9, 8, 7}).create()));
        var snapshot = JSON.treeToValue(historic(task), JsonFormsSubmissionSnapshot.class);
        var file =
                (FileValue)
                        engine.getHistoryService()
                                .createHistoricVariableInstanceQuery()
                                .variableId(snapshot.getVariableInstanceIds().get("file"))
                                .singleResult()
                                .getTypedValue();
        assertArrayEquals(new byte[] {9, 8, 7}, file.getValue().readAllBytes());
        assertArrayEquals(
                new byte[] {9, 8, 7},
                ((FileValue) engine.getRuntimeService().getVariableTyped(instance, "file"))
                        .getValue()
                        .readAllBytes());
    }

    @Test
    void exclusionsNullJsonAndNativeFilesAreCapturedWithoutEmbeddingValuesInJson()
            throws Exception {
        open(true, "audit", List.of("secret"));
        // This deployment deliberately permits arbitrary fields to exercise snapshot serialization.
        engine.getRepositoryService()
                .createDeployment()
                .addString("permissive.bpmn", JsonFormsTaskActionsTest.BPMN)
                .addString(
                        "forms/Actions.schema.json",
                        "{\"type\":\"object\",\"properties\":{\"file\":{\"type\":\"string\",\"format\":\"binary\"}}}")
                .deploy();
        instance = engine.getRuntimeService().startProcessInstanceByKey("actions").getId();
        task =
                engine.getTaskService()
                        .createTaskQuery()
                        .processInstanceId(instance)
                        .singleResult()
                        .getId();
        var stream = new ByteArrayInputStream(new byte[] {1, 2, 3});
        var payload = new HashMap<String, Object>();
        payload.put("secret", "do-not-log");
        payload.put("empty", null);
        payload.put("temporary", Variables.stringValue("temporary-secret", true));
        payload.put("json", SpinValues.jsonValue("{\"nested\":[1,true]}").create());
        payload.put(
                "object",
                Variables.serializedObjectValue("{\"label\":\"test\"}")
                        .serializationDataFormat("application/json")
                        .objectTypeName("java.util.LinkedHashMap")
                        .create());
        payload.put(
                "file",
                Variables.fileValue("example.txt").file(stream).mimeType("text/plain").create());
        assertThrows(
                JsonFormsValidatorException.class, () -> invoke("resolve", Map.of(NAME, "forged")));
        invoke("resolve", payload);
        JsonNode snapshot = historic(task);
        assertFalse(snapshot.has("variables"));
        assertFalse(snapshot.has("metadataOnlyVariables"));
        assertFalse(engine.getTaskService().getVariablesLocal(task).containsKey("secret"));
        assertFalse(engine.getTaskService().getVariablesLocal(task).containsKey("temporary"));
        assertTrue(snapshot.path("excludedVariables").toString().contains("secret"));
        assertTrue(snapshot.path("excludedVariables").toString().contains("temporary"));
        assertTrue(engine.getTaskService().getVariablesLocal(task).containsKey("empty"));
        assertNull(engine.getTaskService().getVariableLocal(task, "empty"));
        var jsonValue =
                (JsonValue) engine.getTaskService().getVariableLocalTyped(task, "json", false);
        assertEquals(
                JSON.readTree("{\"nested\":[1,true]}"),
                JSON.readTree(jsonValue.getValueSerialized()));
        var object =
                (ObjectValue) engine.getTaskService().getVariableLocalTyped(task, "object", false);
        assertEquals("test", JSON.readTree(object.getValueSerialized()).path("label").asText());
        var file = (FileValue) engine.getTaskService().getVariableLocalTyped(task, "file");
        assertEquals("example.txt", file.getFilename());
        assertEquals("text/plain", file.getMimeType());
        assertArrayEquals(new byte[] {1, 2, 3}, file.getValue().readAllBytes());
        assertEquals("do-not-log", engine.getRuntimeService().getVariable(instance, "secret"));
        assertFalse(snapshot.toString().contains("do-not-log"));
        assertArrayEquals(
                new byte[] {1, 2, 3},
                ((FileValue) engine.getRuntimeService().getVariableTyped(instance, "file"))
                        .getValue()
                        .readAllBytes());
        var historicFile =
                (FileValue)
                        engine.getHistoryService()
                                .createHistoricVariableInstanceQuery()
                                .taskIdIn(task)
                                .variableName("file")
                                .singleResult()
                                .getTypedValue();
        assertArrayEquals(new byte[] {1, 2, 3}, historicFile.getValue().readAllBytes());
    }

    @Test
    void auditCleanupKeepsUnrelatedLocalInstancesEvenWhenMetadataListsTheirNames()
            throws Exception {
        open(true, "audit", List.of());
        engine.getTaskService().setVariableLocal(task, "contextValue", "retain");
        var previous = new JsonFormsSubmissionSnapshot();
        previous.getVariableTypes().put("contextValue", "string");
        previous.getVariableInstanceIds().put("contextValue", "different-instance");
        engine.getTaskService().setVariableLocal(task, NAME, JSON.writeValueAsString(previous));
        complete("complete", Map.of("approval", true));
        assertEquals(
                "retain",
                engine.getHistoryService()
                        .createHistoricVariableInstanceQuery()
                        .taskIdIn(task)
                        .variableName("contextValue")
                        .singleResult()
                        .getValue());
    }

    @Test
    void corruptAuditMetadataReportsTheAdministratorRecoveryVariable() {
        open(true, "audit", List.of());
        for (String invalid :
                List.of(
                        "invalid metadata",
                        "null",
                        "{\"variableTypes\":null}",
                        "{\"version\":99}")) {
            engine.getTaskService().setVariableLocal(task, NAME, invalid);
            var failure =
                    assertThrows(
                            ProcessEngineException.class,
                            () -> complete("complete", Map.of("approval", true)));
            assertTrue(failure.getMessage().contains(NAME));
        }
        assertNotNull(engine.getTaskService().createTaskQuery().taskId(task).singleResult());
    }
}
