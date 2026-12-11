package io.github.kchobantonov.camunda.jsonforms.demo.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import jakarta.servlet.ServletException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import org.camunda.bpm.engine.AuthorizationException;
import org.camunda.bpm.engine.authorization.Authorization;
import org.camunda.bpm.engine.authorization.Permissions;
import org.camunda.bpm.engine.authorization.Resources;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.camunda.bpm.engine.rest.security.auth.ProcessEngineAuthenticationFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class WorkflowAccessTest {
    @Test
    void anonymousCanCompletePublicParallelWorkflowButCannotStartProtectedWorkflow()
            throws Exception {
        var config = new StandaloneInMemProcessEngineConfiguration();
        config.setProcessEngineName("default");
        config.setJdbcUrl("jdbc:h2:mem:demo-access-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        config.setAuthorizationEnabled(true);
        config.setJobExecutorActivate(false);
        var engine = config.buildProcessEngine();
        var filter = new ProcessEngineAuthenticationFilter();
        try {
            for (String process : new String[] {"parallel-review", "public-parallel-review"}) {
                try (var input =
                        Files.newInputStream(
                                Path.of(
                                        "src/main/resources/processes/workflow/"
                                                + process
                                                + ".bpmn"))) {
                    engine.getRepositoryService()
                            .createDeployment()
                            .addInputStream(process + ".bpmn", input)
                            .deploy();
                }
            }
            var user = engine.getIdentityService().newUser("reviewer");
            user.setPassword("secret");
            engine.getIdentityService().saveUser(user);
            for (var resource :
                    new Resources[] {Resources.PROCESS_DEFINITION, Resources.PROCESS_INSTANCE}) {
                var authorization =
                        engine.getAuthorizationService()
                                .createNewAuthorization(Authorization.AUTH_TYPE_GRANT);
                authorization.setUserId("reviewer");
                authorization.setResource(resource);
                authorization.setResourceId(
                        resource == Resources.PROCESS_DEFINITION ? "parallel-review" : "*");
                authorization.addPermission(Permissions.ALL);
                engine.getAuthorizationService().saveAuthorization(authorization);
            }
            var access = new WorkflowDemoAccess(engine);
            access.initialize();
            access.initialize(); // setup is idempotent
            var filterConfig = new MockFilterConfig();
            filterConfig.addInitParameter(
                    "authentication-provider", WorkflowAuthenticationProvider.class.getName());
            filter.init(filterConfig);
            var request =
                    new MockHttpServletRequest(
                            "POST",
                            "/engine-rest/process-definition/key/public-parallel-review/submit-form");
            request.setServletPath("/engine-rest");
            String[] instance = new String[1];
            filter.doFilter(
                    request,
                    new MockHttpServletResponse(),
                    (req, res) -> {
                        assertEquals(
                                WorkflowAuthenticationProvider.GUEST,
                                engine.getIdentityService().getCurrentAuthentication().getUserId());
                        assertThrows(
                                AuthorizationException.class,
                                () ->
                                        engine.getRuntimeService()
                                                .startProcessInstanceByKey("parallel-review"));
                        instance[0] =
                                engine.getRuntimeService()
                                        .startProcessInstanceByKey(
                                                WorkflowDemoAccess.PUBLIC_PROCESS,
                                                Map.of("requestName", "Public request"))
                                        .getId();
                    });
            assertNull(engine.getIdentityService().getCurrentAuthentication());
            var timer =
                    engine.getManagementService()
                            .createJobQuery()
                            .processInstanceId(instance[0])
                            .singleResult();
            engine.getManagementService().executeJob(timer.getId());
            filter.doFilter(
                    request,
                    new MockHttpServletResponse(),
                    (req, res) -> {
                        var tasks =
                                engine.getTaskService()
                                        .createTaskQuery()
                                        .processInstanceId(instance[0])
                                        .orderByTaskPriority()
                                        .desc()
                                        .list();
                        assertEquals(2, tasks.size());
                        assertEquals("review", tasks.get(0).getTaskDefinitionKey());
                        for (var task : tasks) engine.getTaskService().complete(task.getId());
                        var finalTask =
                                engine.getTaskService()
                                        .createTaskQuery()
                                        .processInstanceId(instance[0])
                                        .singleResult();
                        assertEquals("confirm", finalTask.getTaskDefinitionKey());
                        engine.getTaskService().complete(finalTask.getId());
                        assertNotNull(
                                engine.getHistoryService()
                                        .createHistoricProcessInstanceQuery()
                                        .processInstanceId(instance[0])
                                        .finished()
                                        .singleResult());
                    });
            assertNull(engine.getIdentityService().getCurrentAuthentication());
            request.addHeader(
                    "Authorization",
                    "Basic "
                            + Base64.getEncoder()
                                    .encodeToString(
                                            "reviewer:secret".getBytes(StandardCharsets.UTF_8)));
            filter.doFilter(
                    request,
                    new MockHttpServletResponse(),
                    (req, res) -> {
                        assertEquals(
                                "reviewer",
                                engine.getIdentityService().getCurrentAuthentication().getUserId());
                        assertNotNull(
                                engine.getRuntimeService()
                                        .startProcessInstanceByKey("parallel-review"));
                    });
            assertNull(engine.getIdentityService().getCurrentAuthentication());
            request.removeHeader("Authorization");
            assertThrows(
                    ServletException.class,
                    () ->
                            filter.doFilter(
                                    request,
                                    new MockHttpServletResponse(),
                                    (req, res) -> {
                                        throw new ServletException("request failed");
                                    }));
            assertNull(engine.getIdentityService().getCurrentAuthentication());
            request.addHeader("Authorization", "Basic d3Jvbmc6d3Jvbmc=");
            var response = new MockHttpServletResponse();
            filter.doFilter(
                    request,
                    response,
                    (req, res) -> fail("Invalid credentials must not fall back to guest"));
            assertEquals(401, response.getStatus());
            assertNull(engine.getIdentityService().getCurrentAuthentication());
        } finally {
            filter.destroy();
            engine.close();
        }
    }
}
