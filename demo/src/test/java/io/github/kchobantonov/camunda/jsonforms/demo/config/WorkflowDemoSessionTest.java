package io.github.kchobantonov.camunda.jsonforms.demo.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class WorkflowDemoSessionTest {
    @Test
    void loginSharesCamundaSessionAndRequiresCsrfForSessionWrites() {
        var engine =
                new StandaloneInMemProcessEngineConfiguration()
                        .setProcessEngineName("session-test")
                        .setJdbcUrl(
                                "jdbc:h2:mem:session-test-"
                                        + System.nanoTime()
                                        + ";DB_CLOSE_DELAY=-1")
                        .setDatabaseSchemaUpdate("true")
                        .setJobExecutorActivate(false)
                        .buildProcessEngine();
        try {
            var user = engine.getIdentityService().newUser("reviewer");
            user.setPassword("secret");
            engine.getIdentityService().saveUser(user);
            var controller = new WorkflowDemoSessionController(engine);
            var request = new MockHttpServletRequest();
            var initial = controller.session(request);
            assertNull(initial.userId());
            assertEquals(4, initial.processes().size());
            assertEquals(
                    403,
                    controller
                            .login(
                                    new WorkflowDemoSessionController.Credentials(
                                            "reviewer", "secret"),
                                    request)
                            .getStatusCode()
                            .value());
            request.addHeader("X-Workflow-CSRF", initial.csrfToken());
            assertEquals(
                    401,
                    controller
                            .login(
                                    new WorkflowDemoSessionController.Credentials(
                                            "missing-user", "wrong"),
                                    request)
                            .getStatusCode()
                            .value());
            var login =
                    controller.login(
                            new WorkflowDemoSessionController.Credentials("reviewer", "secret"),
                            request);
            assertEquals(200, login.getStatusCode().value());
            assertEquals("reviewer", login.getBody().userId());
            assertNotEquals(initial.csrfToken(), login.getBody().csrfToken());
            assertEquals(
                    "reviewer",
                    WorkflowDemoSessionController.currentUser(
                            request.getSession(), engine.getName()));
            var provider = new WorkflowAuthenticationProvider();
            request.setMethod("GET");
            assertEquals(
                    "reviewer",
                    provider.extractAuthenticatedUser(request, engine).getAuthenticatedUser());
            request.setMethod("POST");
            assertFalse(provider.extractAuthenticatedUser(request, engine).isAuthenticated());
            request.removeHeader("X-Workflow-CSRF");
            request.addHeader("X-Workflow-CSRF", login.getBody().csrfToken());
            assertTrue(provider.extractAuthenticatedUser(request, engine).isAuthenticated());
            assertEquals(200, controller.logout(request).getStatusCode().value());
            assertNull(controller.session(request).userId());
            assertEquals(
                    WorkflowAuthenticationProvider.GUEST,
                    provider.extractAuthenticatedUser(request, engine).getAuthenticatedUser());
        } finally {
            engine.close();
        }
    }
}
