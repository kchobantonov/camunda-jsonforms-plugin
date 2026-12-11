package io.github.kchobantonov.camunda.jsonforms.demo.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.UUID;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.webapp.impl.security.auth.AuthenticationUtil;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Demo login uses Camunda's webapp session; credentials are never persisted in the browser. */
@RestController
@RequestMapping("/workflow/api")
public class WorkflowDemoSessionController {
    static final String TOKEN = "workflow-demo-csrf";

    /**
     * Credentials accepted by the demo login endpoint; never stored in the browser.
     *
     * @param username account name to authenticate
     * @param password password passed directly to the identity service
     */
    public record Credentials(String username, String password) {}

    /**
     * One workflow choice displayed by the demo launcher.
     *
     * @param key process definition key
     * @param name display name
     * @param secured whether login is required
     * @param startForm whether the process begins with a start form
     */
    public record ProcessInfo(String key, String name, boolean secured, boolean startForm) {}

    /**
     * Session state returned to the demo host application.
     *
     * @param userId authenticated account name, or null for a guest
     * @param csrfToken token required for demo session/REST writes
     * @param processes workflow choices available to the launcher
     */
    public record Session(String userId, String csrfToken, List<ProcessInfo> processes) {}

    private final ProcessEngine engine;

    /**
     * Creates the demo session endpoints for the supplied process engine.
     *
     * @param engine process engine providing the demo identity and resource services
     */
    public WorkflowDemoSessionController(ProcessEngine engine) {
        this.engine = engine;
    }

    static String currentUser(HttpSession session, String engineName) {
        if (session == null) return null;
        var authentications = AuthenticationUtil.getAuthsFromSession(session);
        var authentication =
                authentications == null
                        ? null
                        : authentications.getAuthenticationForProcessEngine(engineName);
        return authentication == null ? null : authentication.getName();
    }

    static boolean validToken(HttpServletRequest request) {
        var session = request.getSession(false);
        return session != null
                && session.getAttribute(TOKEN) instanceof String token
                && token.equals(request.getHeader("X-Workflow-CSRF"));
    }

    /**
     * Returns the current webapp identity, CSRF token and available workflow choices.
     *
     * @param request HTTP request carrying the current webapp session and CSRF header
     * @return current identity, CSRF token and workflow selection metadata
     */
    @GetMapping("/session")
    public Session session(HttpServletRequest request) {
        var session = request.getSession();
        if (!(session.getAttribute(TOKEN) instanceof String))
            session.setAttribute(TOKEN, UUID.randomUUID().toString());
        return new Session(
                currentUser(session, engine.getName()),
                (String) session.getAttribute(TOKEN),
                List.of(
                        new ProcessInfo(
                                WorkflowDemoAccess.PUBLIC_PROCESS,
                                "Public · start form",
                                false,
                                true),
                        new ProcessInfo(
                                WorkflowDemoAccess.PUBLIC_TASK_FIRST,
                                "Public · task first",
                                false,
                                false),
                        new ProcessInfo("parallel-review", "Secured · start form", true, true),
                        new ProcessInfo(
                                "parallel-review-task-first",
                                "Secured · task first",
                                true,
                                false)));
    }

    /**
     * Authenticates supplied credentials and rotates the protected demo session.
     *
     * @param credentials transient credentials supplied by the demo login form
     * @param request HTTP request carrying the current webapp session and CSRF header
     * @return updated session or an HTTP 401/403 rejection
     */
    @PostMapping(value = "/login", consumes = "application/json")
    public ResponseEntity<Session> login(
            @RequestBody Credentials credentials, HttpServletRequest request) {
        if (!validToken(request)) return ResponseEntity.status(403).build();
        if (credentials == null
                || credentials.username() == null
                || credentials.password() == null
                || !engine.getIdentityService()
                        .checkPassword(credentials.username(), credentials.password())) {
            return ResponseEntity.status(401).build();
        }
        var authentication =
                AuthenticationUtil.createAuthentication(engine, credentials.username());
        if (authentication == null) return ResponseEntity.status(401).build();
        AuthenticationUtil.revalidateSession(request, authentication);
        request.getSession().setAttribute(TOKEN, UUID.randomUUID().toString());
        return ResponseEntity.ok(session(request));
    }

    /**
     * Clears the webapp identity and returns a new guest session after CSRF validation.
     *
     * @param request HTTP request carrying the current webapp session and CSRF header
     * @return guest session or an HTTP 403 CSRF rejection
     */
    @PostMapping(value = "/logout", consumes = "application/json")
    public ResponseEntity<Session> logout(HttpServletRequest request) {
        if (!validToken(request)) return ResponseEntity.status(403).build();
        var session = request.getSession(false);
        if (session != null) {
            var authentications = AuthenticationUtil.getAuthsFromSession(session);
            if (authentications != null) {
                authentications.removeByEngineName(engine.getName());
                AuthenticationUtil.updateSession(session, authentications);
            }
            request.changeSessionId();
            session.setAttribute(TOKEN, UUID.randomUUID().toString());
        }
        return ResponseEntity.ok(session(request));
    }
}
