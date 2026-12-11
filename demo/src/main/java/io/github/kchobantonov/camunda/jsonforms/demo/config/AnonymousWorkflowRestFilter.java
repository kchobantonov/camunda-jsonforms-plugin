package io.github.kchobantonov.camunda.jsonforms.demo.config;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;
import org.camunda.bpm.engine.ProcessEngine;

/**
 * Demo's public REST surface. TASK_WORK also permits resolve/error/escalation commands, which need
 * explicit form-action guards. Anonymous callers get only form reads and validated writes; guarded
 * actions are exposed only while their service guard is enabled. Authenticated users retain the
 * native engine authorization policy.
 */
public class AnonymousWorkflowRestFilter implements Filter {
    private static final String DEFINITION =
            "/process-definition/(?:key/[^/]+(?:/tenant-id/[^/]+)?|[^/]+)";
    private static final Pattern READ =
            Pattern.compile(
                    "(?:"
                            + DEFINITION
                            + "(?:/(?:startForm|deployed-start-form|form-variables))?"
                            + "|/task(?:/[^/]+(?:/(?:form|deployed-form|form-variables))?)?"
                            + "|/process-instance/[^/]+|/history/process-instance/[^/]+)");
    private static final Pattern WRITE =
            Pattern.compile("(?:" + DEFINITION + "/submit-form|/task/[^/]+/submit-form)");
    private static final Pattern START =
            Pattern.compile("/process-definition/(?:key/([^/]+)|([^/]+))/start");
    private static final Pattern COMPLETE = Pattern.compile("/task/[^/]+/complete");
    private static final Pattern ACTION =
            Pattern.compile("/task/[^/]+/(?:resolve|bpmnError|bpmnEscalation)");
    private final ProcessEngine engine;

    /**
     * Creates the demo REST allowlist filter using the engine resource/authorization services.
     *
     * @param engine process engine providing the demo identity and resource services
     */
    public AnonymousWorkflowRestFilter(ProcessEngine engine) {
        this.engine = engine;
    }

    private boolean publicTaskFirstStart(String path) {
        var match = START.matcher(path);
        if (!match.matches()) return false;
        if (match.group(1) != null)
            return WorkflowDemoAccess.PUBLIC_TASK_FIRST.equals(match.group(1));
        var definition =
                engine.getRepositoryService()
                        .createProcessDefinitionQuery()
                        .processDefinitionId(match.group(2))
                        .singleResult();
        return definition != null
                && WorkflowDemoAccess.PUBLIC_TASK_FIRST.equals(definition.getKey());
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var authentication = engine.getIdentityService().getCurrentAuthentication();
        if (authentication != null
                && !WorkflowAuthenticationProvider.GUEST.equals(authentication.getUserId())) {
            chain.doFilter(request, response);
            return;
        }
        var http = (HttpServletRequest) request;
        String path = http.getPathInfo();
        boolean safePath =
                path != null && !path.contains(";") && !path.contains("\\") && !path.contains("\0");
        var guarded =
                engine.getTaskService()
                                instanceof
                                io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsTaskService
                                                service
                        ? service
                        : null;
        boolean allowed =
                safePath
                        && (("GET".equals(http.getMethod()) && READ.matcher(path).matches())
                                || ("POST".equals(http.getMethod())
                                        && ((WRITE.matcher(path).matches()
                                                        || publicTaskFirstStart(path))
                                                || (guarded != null
                                                        && guarded.isCompletionValidationEnabled()
                                                        && COMPLETE.matcher(path).matches())
                                                || (guarded != null
                                                        && guarded.isActionValidationEnabled()
                                                        && ACTION.matcher(path).matches()))));
        if (!allowed) {
            var output = (HttpServletResponse) response;
            output.setStatus(HttpServletResponse.SC_FORBIDDEN);
            output.setContentType("application/json");
            output.getWriter()
                    .write(
                            "{\"type\":\"AnonymousWorkflowAccessDenied\",\"message\":\"Anonymous access is limited to workflow forms\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
