package io.github.kchobantonov.camunda.jsonforms.demo.config;

import jakarta.servlet.http.HttpServletRequest;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.rest.security.auth.AuthenticationResult;
import org.camunda.bpm.engine.rest.security.auth.impl.HttpBasicAuthenticationProvider;

/**
 * Demo only: verified Basic credentials or a Camunda webapp session, otherwise a restricted guest.
 */
public class WorkflowAuthenticationProvider extends HttpBasicAuthenticationProvider {
    public static final String GUEST = "workflow-guest";

    @Override
    public AuthenticationResult extractAuthenticatedUser(
            HttpServletRequest request, ProcessEngine engine) {
        String header = request.getHeader("Authorization");
        if (header != null && !header.isBlank())
            return super.extractAuthenticatedUser(request, engine);
        String user =
                WorkflowDemoSessionController.currentUser(
                        request.getSession(false), engine.getName());
        if (user == null) return AuthenticationResult.successful(GUEST);
        if (!java.util.Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())
                && !WorkflowDemoSessionController.validToken(request))
            return AuthenticationResult.unsuccessful();
        return AuthenticationResult.successful(user);
    }
}
