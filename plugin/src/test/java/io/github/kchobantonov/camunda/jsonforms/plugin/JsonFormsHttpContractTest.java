package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;
import io.github.kchobantonov.camunda.jsonforms.spring.JsonFormsLocaleFilter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.camunda.bpm.engine.rest.impl.CamundaRestResources;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.servlet.ServletContainer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/** Real HTTP requests to the Camunda REST resources with the plugin and a real engine. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JsonFormsHttpContractTest {
    private ProcessEngine engine;
    private Tomcat server;
    private String url;
    private String definition;
    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeAll
    void start() throws Exception {
        var config = new StandaloneInMemProcessEngineConfiguration();
        config.setJdbcUrl("jdbc:h2:mem:http-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        config.setProcessEngineName("default");
        config.setJobExecutorActivate(false);
        config.setBeans(Map.of("jsonFormsValidator", new DefaultJsonFormsValidator(null)));
        var audit =
                new JsonFormsSubmissionAudit(
                        true, JsonFormsSubmissionAudit.DEFAULT_VARIABLE_NAME, List.of());
        config.setProcessEnginePlugins(
                List.of(
                        new JsonFormsParseListenerProcessEnginePlugin(audit),
                        new JsonFormsRuntimeServicePlugin(),
                        new JsonFormsTaskServicePlugin(true, true, audit)));
        engine = config.buildProcessEngine();
        engine.getRepositoryService()
                .createDeployment()
                .addString(
                        "http.bpmn",
                        """
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
              xmlns:camunda="http://camunda.org/schema/1.0/bpmn" targetNamespace="test">
              <process id="httpContract" isExecutable="true" camunda:historyTimeToLive="P1D">
                <startEvent id="start" camunda:formKey="embedded:app:webjars/forms/jsonforms.html?deployment=forms/Input">
                  <extensionElements><camunda:properties>
                    <camunda:property name="jsonFormsValidator" value="${jsonFormsValidator}"/>
                  </camunda:properties></extensionElements>
                </startEvent>
                <sequenceFlow id="flow" sourceRef="start" targetRef="review"/>
                <userTask id="review" camunda:formKey="embedded:app:webjars/forms/jsonforms.html?deployment=forms/Input">
                  <extensionElements><camunda:properties>
                    <camunda:property name="jsonFormsValidator" value="${jsonFormsValidator}"/>
                  </camunda:properties></extensionElements>
                </userTask>
              </process>
            </definitions>
            """)
                .addString(
                        "forms/Input.schema.json",
                        """
                {"type":"object","properties":{"label":{"type":"string","minLength":1}},
                 "required":["label"],"additionalProperties":false}
                """)
                .deploy();
        definition =
                engine.getRepositoryService().createProcessDefinitionQuery().singleResult().getId();
        server = new Tomcat();
        server.setBaseDir(Files.createTempDirectory("forms-http-").toString());
        server.setPort(0);
        server.getConnector().setProperty("address", "127.0.0.1");
        var context =
                server.addContext("", Files.createTempDirectory("forms-http-root-").toString());
        var resources = new ResourceConfig();
        resources.registerClasses(CamundaRestResources.getResourceClasses());
        resources.registerClasses(CamundaRestResources.getConfigurationClasses());
        resources.register(JsonFormsRestExceptionHandler.class);
        resources.register(JsonFormsValidatorExceptionHandler.class);
        resources.register(JsonFormsCockpitPluginResource.class);
        Tomcat.addServlet(context, "rest", new ServletContainer(resources)).setLoadOnStartup(1);
        context.addServletMappingDecoded("/engine-rest/*", "rest");
        var filter = new FilterDef();
        filter.setFilterName("locale");
        filter.setFilter(new JsonFormsLocaleFilter());
        context.addFilterDef(filter);
        var mapping = new FilterMap();
        mapping.setFilterName("locale");
        mapping.addURLPattern("/*");
        context.addFilterMap(mapping);
        server.start();
        url = "http://127.0.0.1:" + server.getConnector().getLocalPort() + "/engine-rest";
    }

    @AfterAll
    void stop() throws Exception {
        try {
            if (server != null) {
                server.stop();
                server.destroy();
            }
        } finally {
            if (engine != null) engine.close();
        }
    }

    private HttpResponse<String> post(String path, String variables, String language)
            throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create(url + path))
                        .header("Content-Type", "application/json")
                        .header("Accept-Language", language)
                        .POST(
                                HttpRequest.BodyPublishers.ofString(
                                        "{\"variables\":" + variables + "}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void sharedSchemaRejectsBadPayloadsAndAllowsNativeBoundaryEventsOverHttp() throws Exception {
        var deployment =
                engine.getRepositoryService()
                        .createDeployment()
                        .addString("actions-http.bpmn", JsonFormsTaskActionsTest.BPMN)
                        .addString("forms/Actions.schema.json", JsonFormsTaskActionsTest.SCHEMA)
                        .deploy();
        try {
            for (String action : List.of("resolve", "bpmnError", "bpmnEscalation")) {
                String instance =
                        engine.getRuntimeService()
                                .startProcessInstanceByKey(
                                        "actions", Map.of("requestId", "server-owned"))
                                .getId();
                String task =
                        engine.getTaskService()
                                .createTaskQuery()
                                .processInstanceId(instance)
                                .singleResult()
                                .getId();
                if (action.equals("resolve"))
                    engine.getTaskService().delegateTask(task, "reviewer");
                String metadata =
                        switch (action) {
                            case "bpmnError" ->
                                    "\"errorCode\":\"REJECT\",\"errorMessage\":\"Refused\",";
                            case "bpmnEscalation" -> "\"escalationCode\":\"REVIEW\",";
                            default -> "";
                        };
                String payload =
                        switch (action) {
                            case "resolve" ->
                                    "\"intent\":{\"value\":\"resolve\"},\"result\":{\"value\":\"reviewed\"}";
                            case "bpmnError" ->
                                    "\"intent\":{\"value\":\"error\"},\"reason\":{\"value\":\"Valid reason\"}";
                            default ->
                                    "\"intent\":{\"value\":\"escalate\"},\"severity\":{\"value\":\"manual\"}";
                        };
                for (boolean valid : List.of(false, true)) {
                    String body =
                            "{"
                                    + metadata
                                    + "\"variables\":{"
                                    + payload
                                    + (valid ? "" : ",\"injected\":{\"value\":null}")
                                    + "}}";
                    var response =
                            client.send(
                                    HttpRequest.newBuilder(
                                                    URI.create(
                                                            url + "/task/" + task + "/" + action))
                                            .header("Content-Type", "application/json")
                                            .POST(HttpRequest.BodyPublishers.ofString(body))
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());
                    assertEquals(valid ? 204 : 400, response.statusCode(), response.body());
                    if (!valid) {
                        assertTrue(
                                mapper.readTree(response.body()).path("validationErrors").size()
                                        > 0);
                        assertEquals(
                                Map.of("requestId", "server-owned"),
                                engine.getRuntimeService().getVariables(instance));
                        assertNotNull(
                                engine.getTaskService()
                                        .createTaskQuery()
                                        .taskId(task)
                                        .singleResult());
                    }
                }
                assertEquals(
                        "server-owned",
                        engine.getRuntimeService().getVariable(instance, "requestId"));
                if (action.equals("bpmnError"))
                    assertEquals(
                            "errorReview",
                            engine.getTaskService()
                                    .createTaskQuery()
                                    .processInstanceId(instance)
                                    .singleResult()
                                    .getTaskDefinitionKey());
                if (action.equals("bpmnEscalation"))
                    assertEquals(
                            2,
                            engine.getTaskService()
                                    .createTaskQuery()
                                    .processInstanceId(instance)
                                    .count());
                engine.getRuntimeService().deleteProcessInstance(instance, "test cleanup");
            }
        } finally {
            engine.getRepositoryService().deleteDeployment(deployment.getId(), true);
        }
    }

    @Test
    void cockpitConfigurationIsServedAsUncachedJson() throws Exception {
        var response =
                client.send(
                        HttpRequest.newBuilder(URI.create(url + "/plugin/jsonforms/config"))
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertTrue(mapper.readTree(response.body()).path("config").isObject());
    }

    @Test
    void invalidDirectStartAndSubmitFormReturnLocalizedFieldErrorsAndCreateNothing()
            throws Exception {
        long before = engine.getRuntimeService().createProcessInstanceQuery().count();
        for (String route : List.of("start", "submit-form")) {
            var response = post("/process-definition/key/httpContract/" + route, "{}", "bg");
            assertEquals(400, response.statusCode(), response.body());
            JsonNode body = mapper.readTree(response.body());
            assertEquals("JsonFormsValidatorException", body.path("type").asText());
            assertTrue(body.path("message").asText().contains("задължителното"));
            assertEquals(
                    "label",
                    body.path("validationErrors")
                            .get(0)
                            .path("params")
                            .path("missingProperty")
                            .asText());
            assertEquals(before, engine.getRuntimeService().createProcessInstanceQuery().count());
        }
    }

    @Test
    void completionAndSubmitFormRetainTaskAndExposeAllErrorsOnRejection() throws Exception {
        for (String route : List.of("complete", "submit-form")) {
            String instance =
                    engine.getRuntimeService()
                            .startProcessInstanceById(definition, Map.of("label", "ok"))
                            .getId();
            String task =
                    engine.getTaskService()
                            .createTaskQuery()
                            .processInstanceId(instance)
                            .singleResult()
                            .getId();
            var response =
                    post("/task/" + task + "/" + route, "{\"extra\":{\"value\":true}}", "en");
            assertEquals(400, response.statusCode(), response.body());
            assertEquals(2, mapper.readTree(response.body()).path("validationErrors").size());
            assertNotNull(engine.getTaskService().createTaskQuery().taskId(task).singleResult());
            assertFalse(engine.getRuntimeService().getVariables(instance).containsKey("extra"));
            engine.getRuntimeService().deleteProcessInstance(instance, "test cleanup");
        }
    }

    @Test
    void definitionOnlySuspensionDoesNotSuspendAnExistingInstance() throws Exception {
        String instance =
                engine.getRuntimeService()
                        .startProcessInstanceById(definition, Map.of("label", "ok"))
                        .getId();
        String task =
                engine.getTaskService()
                        .createTaskQuery()
                        .processInstanceId(instance)
                        .singleResult()
                        .getId();
        // Successful read followed by a state change before the write.
        var read =
                client.send(
                        HttpRequest.newBuilder(URI.create(url + "/task/" + task)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
        assertEquals(200, read.statusCode());
        engine.getRepositoryService().suspendProcessDefinitionById(definition);
        try {
            var response =
                    post(
                            "/task/" + task + "/complete",
                            "{\"label\":{\"value\":\"changed\"}}",
                            "en");
            assertEquals(204, response.statusCode(), response.body());
            assertNull(
                    engine.getRuntimeService()
                            .createProcessInstanceQuery()
                            .processInstanceId(instance)
                            .singleResult());
        } finally {
            engine.getRepositoryService().activateProcessDefinitionById(definition);
        }
    }

    @Test
    void suspensionKeepsEngineMappingAndDoesNotWrite() throws Exception {
        engine.getRepositoryService().suspendProcessDefinitionById(definition);
        try {
            for (String route : List.of("start", "submit-form")) {
                var response =
                        post(
                                "/process-definition/key/httpContract/" + route,
                                "{\"label\":{\"value\":\"ok\"}}",
                                "en");
                assertEquals(500, response.statusCode(), response.body());
                assertFalse(mapper.readTree(response.body()).has("validationErrors"));
                assertTrue(
                        mapper.readTree(response.body())
                                .path("message")
                                .asText()
                                .contains("suspended"));
            }
        } finally {
            engine.getRepositoryService().activateProcessDefinitionById(definition);
        }
        for (String route : List.of("complete", "submit-form")) {
            String instance =
                    engine.getRuntimeService()
                            .startProcessInstanceById(definition, Map.of("label", "ok"))
                            .getId();
            String task =
                    engine.getTaskService()
                            .createTaskQuery()
                            .processInstanceId(instance)
                            .singleResult()
                            .getId();
            engine.getRuntimeService().suspendProcessInstanceById(instance);
            var response =
                    post(
                            "/task/" + task + "/" + route,
                            "{\"label\":{\"value\":\"changed\"}}",
                            "en");
            assertEquals(500, response.statusCode(), response.body());
            assertFalse(mapper.readTree(response.body()).has("validationErrors"));
            assertEquals("ok", engine.getRuntimeService().getVariable(instance, "label"));
            engine.getRuntimeService().deleteProcessInstance(instance, "test cleanup");
        }
    }
}
