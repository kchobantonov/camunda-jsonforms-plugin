package io.github.kchobantonov.camunda.jsonforms.demo.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsFormServicePlugin;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsParseListenerProcessEnginePlugin;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsRestExceptionHandler;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsRuntimeServicePlugin;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsSubmissionAudit;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsTaskServicePlugin;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsValidatorExceptionHandler;
import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.authorization.Authorization;
import org.camunda.bpm.engine.authorization.Permissions;
import org.camunda.bpm.engine.authorization.Resources;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.camunda.bpm.engine.rest.impl.CamundaRestResources;
import org.camunda.bpm.engine.rest.security.auth.ProcessEngineAuthenticationFilter;
import org.camunda.bpm.engine.task.Task;
import org.camunda.spin.plugin.impl.SpinProcessEnginePlugin;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.servlet.ServletContainer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Actual HTTP, native authentication/authorization, shipped BPMN/resources and real validators. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AnonymousWorkflowHttpTest {
    private ProcessEngine engine;
    private Tomcat server;
    private String base;
    private String publicDefinition;
    private String privateDefinition;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();
    private static final Path WORKFLOW = Path.of("src/main/resources/processes/workflow");
    private static final String PUBLIC = WorkflowDemoAccess.PUBLIC_PROCESS;

    @BeforeAll
    void start() throws Exception {
        var configuration = new StandaloneInMemProcessEngineConfiguration();
        configuration.setProcessEngineName("default");
        configuration.setJdbcUrl(
                "jdbc:h2:mem:anonymous-http-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        configuration.setAuthorizationEnabled(true);
        configuration.setDefaultUserPermissionNameForTask("TASK_WORK");
        configuration.setJobExecutorActivate(false);
        configuration.setBeans(
                Map.of("jsonFormsValidator", new DefaultJsonFormsValidator(path -> null, true)));
        var audit =
                new JsonFormsSubmissionAudit(
                        true, JsonFormsSubmissionAudit.DEFAULT_VARIABLE_NAME, List.of());
        configuration.setProcessEnginePlugins(
                List.of(
                        new SpinProcessEnginePlugin(),
                        new JsonFormsParseListenerProcessEnginePlugin(audit),
                        new JsonFormsFormServicePlugin(path -> null),
                        new JsonFormsRuntimeServicePlugin(),
                        new JsonFormsTaskServicePlugin(true, true, audit)));
        engine = configuration.buildProcessEngine();
        var deployment = engine.getRepositoryService().createDeployment();
        for (String key :
                List.of(
                        PUBLIC,
                        "parallel-review",
                        WorkflowDemoAccess.PUBLIC_TASK_FIRST,
                        "parallel-review-task-first")) {
            deployment.addString(key + ".bpmn", Files.readString(WORKFLOW.resolve(key + ".bpmn")));
        }
        try (var files = Files.list(WORKFLOW.resolve("forms"))) {
            for (var file : files.filter(file -> file.toString().endsWith(".json")).toList()) {
                deployment.addString(
                        "processes/workflow/forms/" + file.getFileName(), Files.readString(file));
            }
        }
        deployment.deploy();
        publicDefinition =
                engine.getRepositoryService()
                        .createProcessDefinitionQuery()
                        .processDefinitionKey(PUBLIC)
                        .singleResult()
                        .getId();
        privateDefinition =
                engine.getRepositoryService()
                        .createProcessDefinitionQuery()
                        .processDefinitionKey("parallel-review")
                        .singleResult()
                        .getId();
        // Simulate upgrading a demo database that used to grant UPDATE_TASK.
        var old =
                engine.getAuthorizationService()
                        .createNewAuthorization(Authorization.AUTH_TYPE_GRANT);
        old.setUserId(WorkflowAuthenticationProvider.GUEST);
        old.setResource(Resources.PROCESS_DEFINITION);
        old.setResourceId(PUBLIC);
        old.addPermission(Permissions.UPDATE_TASK);
        engine.getAuthorizationService().saveAuthorization(old);
        new WorkflowDemoAccess(engine).initialize();
        var user = engine.getIdentityService().newUser("operator");
        user.setPassword("secret");
        engine.getIdentityService().saveUser(user);
        for (var resource :
                List.of(Resources.PROCESS_DEFINITION, Resources.PROCESS_INSTANCE, Resources.TASK)) {
            var authorization =
                    engine.getAuthorizationService()
                            .createNewAuthorization(Authorization.AUTH_TYPE_GRANT);
            authorization.setUserId("operator");
            authorization.setResource(resource);
            authorization.setResourceId(Authorization.ANY);
            authorization.addPermission(Permissions.ALL);
            engine.getAuthorizationService().saveAuthorization(authorization);
        }

        server = new Tomcat();
        server.setBaseDir(Files.createTempDirectory("anonymous-workflow-").toString());
        server.setPort(0);
        server.getConnector().setProperty("address", "127.0.0.1");
        var context =
                server.addContext(
                        "", Files.createTempDirectory("anonymous-workflow-root-").toString());
        var resources = new ResourceConfig();
        resources.registerClasses(CamundaRestResources.getResourceClasses());
        resources.registerClasses(CamundaRestResources.getConfigurationClasses());
        resources.register(JsonFormsRestExceptionHandler.class);
        resources.register(JsonFormsValidatorExceptionHandler.class);
        Tomcat.addServlet(context, "rest", new ServletContainer(resources)).setLoadOnStartup(1);
        context.addServletMappingDecoded("/engine-rest/*", "rest");
        // This alias exists ONLY in the test server to demonstrate what permissions
        // alone allow.
        context.addServletMappingDecoded("/permissions-only/*", "rest");
        var authentication = new FilterDef();
        authentication.setFilterName("authentication");
        authentication.setFilter(new ProcessEngineAuthenticationFilter());
        authentication.addInitParameter(
                "authentication-provider", WorkflowAuthenticationProvider.class.getName());
        context.addFilterDef(authentication);
        var authenticationMapping = new FilterMap();
        authenticationMapping.setFilterName("authentication");
        authenticationMapping.addURLPattern("/*");
        context.addFilterMap(authenticationMapping);
        var surface = new FilterDef();
        surface.setFilterName("anonymous-surface");
        surface.setFilter(new AnonymousWorkflowRestFilter(engine));
        context.addFilterDef(surface);
        var surfaceMapping = new FilterMap();
        surfaceMapping.setFilterName("anonymous-surface");
        surfaceMapping.addURLPattern("/engine-rest/*");
        context.addFilterMap(surfaceMapping);
        server.start();
        base = "http://127.0.0.1:" + server.getConnector().getLocalPort();
    }

    @BeforeEach
    void removeInstances() {
        for (var instance : engine.getRuntimeService().createProcessInstanceQuery().list()) {
            engine.getRuntimeService().deleteProcessInstance(instance.getId(), "test cleanup");
        }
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

    private HttpResponse<String> request(String method, String path, Object body) throws Exception {
        return request(method, "/engine-rest", path, body, null);
    }

    private HttpResponse<String> request(
            String method, String surface, String path, Object body, String auth) throws Exception {
        var builder =
                HttpRequest.newBuilder(URI.create(base + surface + path))
                        .header("Content-Type", "application/json");
        if (auth != null) builder.header("Authorization", auth);
        builder.method(
                method,
                body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private Map<String, Object> values(Map<String, Object> values) {
        Map<String, Object> result = new LinkedHashMap<>();
        values.forEach((key, value) -> result.put(key, Collections.singletonMap("value", value)));
        return Map.of("variables", result);
    }

    private Map<String, Object> withNull(Map<String, Object> values, String key) {
        Map<String, Object> result = new LinkedHashMap<>(values);
        result.put(key, null);
        return result;
    }

    private String startPublic() throws Exception {
        var response =
                request(
                        "POST",
                        "/process-definition/key/" + PUBLIC + "/submit-form",
                        values(Map.of("requestName", "Public request")));
        assertEquals(200, response.statusCode(), response.body());
        return mapper.readTree(response.body()).path("id").asText();
    }

    private List<Task> parallelTasks(String instance) {
        var timer =
                engine.getManagementService()
                        .createJobQuery()
                        .processInstanceId(instance)
                        .singleResult();
        assertNotNull(timer);
        engine.getManagementService().executeJob(timer.getId());
        return engine.getTaskService()
                .createTaskQuery()
                .processInstanceId(instance)
                .orderByTaskPriority()
                .desc()
                .list();
    }

    @Test
    void actionGuardAlsoProtectsTheNativeRestSurface() throws Exception {
        String instance = startPublic();
        Task task = parallelTasks(instance).get(0);
        var raw =
                request(
                        "PUT",
                        "/permissions-only",
                        "/task/" + task.getId() + "/variables/injected",
                        Map.of("value", "bad"),
                        null);
        assertEquals(403, raw.statusCode(), raw.body());
        engine.getTaskService().delegateTask(task.getId(), "reviewer");
        var resolve =
                request(
                        "POST",
                        "/permissions-only",
                        "/task/" + task.getId() + "/resolve",
                        values(Map.of("injected", "bypass")),
                        null);
        assertEquals(400, resolve.statusCode(), resolve.body());
        assertFalse(mapper.readTree(resolve.body()).path("validationErrors").isEmpty());
        assertNull(engine.getRuntimeService().getVariable(instance, "injected"));
    }

    @Test
    void rawWritesAndOtherUnvalidatedCommandsAreDeniedWithoutChangingState() throws Exception {
        String instance = startPublic();
        Task task = parallelTasks(instance).get(0);
        engine.getRuntimeService().setVariable(instance, "requestId", "server-owned");
        engine.getRuntimeService().setVariable(instance, "internalOnly", "original");
        engine.getTaskService().setAssignee(task.getId(), WorkflowAuthenticationProvider.GUEST);
        Map<String, Object> before = engine.getRuntimeService().getVariables(instance);
        String taskPath = "/task/" + task.getId();
        String processPath = "/process-instance/" + instance;
        record Attempt(String method, String path, Object body) {}
        for (var attempt :
                List.of(
                        new Attempt(
                                "PUT", taskPath + "/variables/injected", Map.of("value", "bad")),
                        new Attempt(
                                "PUT",
                                taskPath + "/localVariables/injected",
                                Map.of("value", "bad")),
                        new Attempt(
                                "POST",
                                taskPath + "/variables",
                                Map.of(
                                        "modifications",
                                        Map.of("injected", Map.of("value", "bad")))),
                        new Attempt(
                                "POST",
                                taskPath + "/localVariables",
                                Map.of(
                                        "modifications",
                                        Map.of("injected", Map.of("value", "bad")))),
                        new Attempt("DELETE", taskPath + "/variables/requestId", null),
                        new Attempt("POST", taskPath + "/variables/injected/data", Map.of()),
                        new Attempt(
                                "PUT", processPath + "/variables/injected", Map.of("value", "bad")),
                        new Attempt(
                                "POST",
                                processPath + "/variables",
                                Map.of(
                                        "modifications",
                                        Map.of("injected", Map.of("value", "bad")))),
                        new Attempt("DELETE", processPath + "/variables/requestId", null),
                        new Attempt(
                                "PUT",
                                "/execution/" + task.getExecutionId() + "/localVariables/injected",
                                Map.of("value", "bad")),
                        new Attempt(
                                "POST", taskPath + "/resolve", values(Map.of("injected", "bad"))),
                        new Attempt(
                                "POST",
                                taskPath + "/bpmnError",
                                Map.of(
                                        "errorCode",
                                        "test",
                                        "variables",
                                        Map.of("injected", Map.of("value", "bad")))),
                        new Attempt(
                                "POST",
                                taskPath + "/bpmnEscalation",
                                Map.of(
                                        "escalationCode",
                                        "test",
                                        "variables",
                                        Map.of("injected", Map.of("value", "bad")))),
                        new Attempt(
                                "POST",
                                "/process-definition/key/" + PUBLIC + "/start",
                                values(Map.of("injected", "bad"))),
                        new Attempt(
                                "POST",
                                processPath + "/modification",
                                Map.of("instructions", List.of())),
                        new Attempt(
                                "POST",
                                "/message",
                                Map.of(
                                        "messageName",
                                        "test",
                                        "processVariables",
                                        Map.of("injected", Map.of("value", "bad")))),
                        new Attempt(
                                "POST",
                                "/engine/default" + taskPath + "/resolve",
                                values(Map.of("injected", "bad"))),
                        new Attempt("GET", taskPath + "/variables", null),
                        new Attempt(
                                "GET",
                                "/history/variable-instance?processInstanceId=" + instance,
                                null))) {
            var response = request(attempt.method(), attempt.path(), attempt.body());
            boolean guardedAction =
                    attempt.path().startsWith("/task/")
                            && attempt.path().matches(".*/(resolve|bpmnError|bpmnEscalation)");
            assertEquals(
                    guardedAction ? 400 : 403,
                    response.statusCode(),
                    attempt.method() + " " + attempt.path() + ": " + response.body());
            assertEquals(before, engine.getRuntimeService().getVariables(instance));
            assertTrue(engine.getTaskService().getVariablesLocal(task.getId()).isEmpty());
            assertEquals(
                    2,
                    engine.getTaskService().createTaskQuery().processInstanceId(instance).count());
        }
        // Assignment must not silently grant raw update access through auto-created
        // authorizations.
        var permissionsOnly =
                request(
                        "PUT",
                        "/permissions-only",
                        taskPath + "/variables/injected",
                        Map.of("value", "bad"),
                        null);
        assertEquals(403, permissionsOnly.statusCode(), permissionsOnly.body());
    }

    @Test
    void everyAllowedFormWriteRejectsUndeclaredReadOnlyAndInvalidValues() throws Exception {
        for (String target : List.of("key/" + PUBLIC, publicDefinition)) {
            for (var invalid :
                    List.<Map<String, Object>>of(
                            Map.of("requestName", "ok request", "injected", "bad"),
                            Map.of("requestName", "ok request", "requestId", "forged"),
                            Map.of("requestName", "x"),
                            withNull(Map.of("requestName", "ok request"), "injected"),
                            withNull(Map.of("requestName", "ok request"), "requestId"))) {
                var response =
                        request(
                                "POST",
                                "/process-definition/" + target + "/submit-form",
                                values(invalid));
                assertEquals(400, response.statusCode(), response.body());
                assertFalse(mapper.readTree(response.body()).path("validationErrors").isEmpty());
                assertEquals(0, engine.getRuntimeService().createProcessInstanceQuery().count());
            }
        }
        String instance = startPublic();
        Task task = parallelTasks(instance).get(0);
        engine.getRuntimeService().setVariable(instance, "requestId", "server-owned");
        Map<String, Object> before = engine.getRuntimeService().getVariables(instance);
        for (String action : List.of("submit-form", "complete", "resolve")) {
            if (action.equals("resolve"))
                engine.getTaskService().delegateTask(task.getId(), "reviewer");
            for (var invalid :
                    List.<Map<String, Object>>of(
                            Map.of("reviewNotes", "Valid notes", "injected", "bad"),
                            Map.of("reviewNotes", "Valid notes", "requestId", "forged"),
                            Map.of("reviewNotes", "Valid notes", "approvedBudget", 999),
                            Map.of("reviewNotes", "x"),
                            withNull(Map.of("reviewNotes", "Valid notes"), "injected"),
                            withNull(Map.of("reviewNotes", "Valid notes"), "requestId"))) {
                var response =
                        request("POST", "/task/" + task.getId() + "/" + action, values(invalid));
                assertEquals(400, response.statusCode(), response.body());
                assertFalse(mapper.readTree(response.body()).path("validationErrors").isEmpty());
                assertEquals(before, engine.getRuntimeService().getVariables(instance));
                assertEquals(
                        2,
                        engine.getTaskService()
                                .createTaskQuery()
                                .processInstanceId(instance)
                                .count());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void validAnonymousFormsCompleteParallelBranchesInEitherOrder(boolean reviewFirst)
            throws Exception {
        for (String suffix : List.of("", "/startForm", "/form-variables", "/deployed-start-form")) {
            var response = request("GET", "/process-definition/key/" + PUBLIC + suffix, null);
            assertEquals(200, response.statusCode(), response.body());
        }
        String instance = startPublic();
        var tasks = parallelTasks(instance);
        assertEquals("review", tasks.get(0).getTaskDefinitionKey());
        Task first =
                tasks.stream()
                        .filter(
                                task ->
                                        task.getTaskDefinitionKey()
                                                .equals(reviewFirst ? "review" : "budget"))
                        .findFirst()
                        .orElseThrow();
        for (String path :
                List.of(
                        "/process-instance/" + instance,
                        "/process-definition/" + publicDefinition,
                        "/task?processInstanceId=" + instance,
                        "/task/" + first.getId(),
                        "/task/" + first.getId() + "/form",
                        "/task/" + first.getId() + "/form-variables",
                        "/task/" + first.getId() + "/deployed-form")) {
            var response = request("GET", path, null);
            assertEquals(200, response.statusCode(), path + ": " + response.body());
        }
        engine.getTaskService().delegateTask(first.getId(), "reviewer");
        var resolved =
                request(
                        "POST",
                        "/task/" + first.getId() + "/resolve",
                        values(
                                first.getTaskDefinitionKey().equals("review")
                                        ? Map.of("reviewNotes", "Reviewed request")
                                        : Map.of("approvedBudget", 100)));
        assertEquals(204, resolved.statusCode(), resolved.body());
        for (Task task :
                List.of(
                        first,
                        tasks.stream()
                                .filter(item -> !item.getId().equals(first.getId()))
                                .findFirst()
                                .orElseThrow())) {
            Map<String, Object> input =
                    task.getTaskDefinitionKey().equals("review")
                            ? Map.of("reviewNotes", "Reviewed request")
                            : Map.of("approvedBudget", 100);
            var response = request("POST", "/task/" + task.getId() + "/submit-form", values(input));
            assertEquals(204, response.statusCode(), response.body());
        }
        Task last =
                engine.getTaskService()
                        .createTaskQuery()
                        .processInstanceId(instance)
                        .singleResult();
        assertEquals("confirm", last.getTaskDefinitionKey());
        var response =
                request(
                        "POST",
                        "/task/" + last.getId() + "/complete",
                        values(Map.of("confirmed", true)));
        assertEquals(204, response.statusCode(), response.body());
        assertNull(
                engine.getRuntimeService()
                        .createProcessInstanceQuery()
                        .processInstanceId(instance)
                        .singleResult());
        var history = request("GET", "/history/process-instance/" + instance, null);
        assertEquals(200, history.statusCode(), history.body());
        assertEquals("COMPLETED", mapper.readTree(history.body()).path("state").asText());
    }

    @Test
    void privateProcessRequiresAuthenticationAndTrustedOperatorsRetainNativeAccess()
            throws Exception {
        var denied =
                request(
                        "POST",
                        "/process-definition/" + privateDefinition + "/submit-form",
                        values(Map.of("requestName", "Private request")));
        assertEquals(403, denied.statusCode(), denied.body());
        String auth =
                "Basic "
                        + Base64.getEncoder()
                                .encodeToString("operator:secret".getBytes(StandardCharsets.UTF_8));
        var accepted =
                request(
                        "POST",
                        "/engine-rest",
                        "/process-definition/" + privateDefinition + "/submit-form",
                        values(Map.of("requestName", "Private request")),
                        auth);
        assertEquals(200, accepted.statusCode(), accepted.body());
        String instance = mapper.readTree(accepted.body()).path("id").asText();
        Task task = parallelTasks(instance).get(0);
        var update =
                request(
                        "PUT",
                        "/engine-rest",
                        "/task/" + task.getId() + "/variables/operatorValue",
                        Map.of("value", "trusted"),
                        auth);
        assertEquals(204, update.statusCode(), update.body());
        assertEquals("trusted", engine.getRuntimeService().getVariable(instance, "operatorValue"));
        var invalidAuth =
                request(
                        "POST",
                        "/engine-rest",
                        "/process-definition/key/" + PUBLIC + "/submit-form",
                        values(Map.of("requestName", "Request")),
                        "Basic d3Jvbmc6d3Jvbmc=");
        assertEquals(401, invalidAuth.statusCode(), invalidAuth.body());
    }

    @Test
    void surfaceStillProtectsGuestIfAnOverbroadGrantIsAccidentallyAdded() throws Exception {
        String instance = startPublic();
        Task task = parallelTasks(instance).get(0);
        var authorization =
                engine.getAuthorizationService()
                        .createNewAuthorization(Authorization.AUTH_TYPE_GRANT);
        authorization.setUserId(WorkflowAuthenticationProvider.GUEST);
        authorization.setResource(Resources.TASK);
        authorization.setResourceId(task.getId());
        authorization.addPermission(Permissions.ALL);
        engine.getAuthorizationService().saveAuthorization(authorization);
        try {
            var denied =
                    request(
                            "PUT",
                            "/task/" + task.getId() + "/variables/injected",
                            Map.of("value", "bad"));
            assertEquals(403, denied.statusCode(), denied.body());
            assertNull(engine.getRuntimeService().getVariable(instance, "injected"));
            var permittedByEngine =
                    request(
                            "PUT",
                            "/permissions-only",
                            "/task/" + task.getId() + "/variables/injected",
                            Map.of("value", "engine allows it"),
                            null);
            assertEquals(204, permittedByEngine.statusCode(), permittedByEngine.body());
        } finally {
            engine.getAuthorizationService().deleteAuthorization(authorization.getId());
        }
    }

    @Test
    void publicTaskFirstStartsWithoutAFormButSecuredAndFormStartsRemainProtected()
            throws Exception {
        String key = WorkflowDemoAccess.PUBLIC_TASK_FIRST;
        String definition =
                engine.getRepositoryService()
                        .createProcessDefinitionQuery()
                        .processDefinitionKey(key)
                        .singleResult()
                        .getId();
        var started = request("POST", "/process-definition/" + definition + "/start", Map.of());
        assertEquals(200, started.statusCode(), started.body());
        String instance = mapper.readTree(started.body()).path("id").asText();
        assertEquals(2, parallelTasks(instance).size());
        var keyed = request("POST", "/process-definition/key/" + key + "/start", Map.of());
        assertEquals(200, keyed.statusCode(), keyed.body());
        var secured =
                request(
                        "POST",
                        "/process-definition/key/parallel-review-task-first/start",
                        Map.of());
        assertEquals(403, secured.statusCode(), secured.body());
        var withForm =
                request("POST", "/process-definition/" + publicDefinition + "/start", Map.of());
        assertEquals(403, withForm.statusCode(), withForm.body());
    }

    @Test
    void brokenPublicFormDeploymentCannotAcceptVariables() throws Exception {
        var broken =
                engine.getRepositoryService()
                        .createDeployment()
                        .addString(
                                "public.bpmn", Files.readString(WORKFLOW.resolve(PUBLIC + ".bpmn")))
                        .deploy();
        try {
            var response =
                    request(
                            "POST",
                            "/process-definition/key/" + PUBLIC + "/submit-form",
                            values(Map.of("requestName", "Request", "injected", "bad")));
            assertEquals(500, response.statusCode(), response.body());
            assertEquals(0, engine.getRuntimeService().createProcessInstanceQuery().count());
        } finally {
            engine.getRepositoryService().deleteDeployment(broken.getId(), true);
        }
    }
}
