package io.github.kchobantonov.camunda.jsonforms.demo.config;

import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.authorization.Authorization;
import org.camunda.bpm.engine.authorization.Permissions;
import org.camunda.bpm.engine.authorization.Resource;
import org.camunda.bpm.engine.authorization.Resources;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Grants the synthetic guest access only to the public demo process, never every definition. */
@Component
public class WorkflowDemoAccess {
    public static final String PUBLIC_PROCESS = "public-parallel-review";
    public static final String PUBLIC_TASK_FIRST = "public-parallel-review-task-first";
    private final ProcessEngine engine;

    /**
     * Creates the public-workflow authorization bootstrap for the supplied engine.
     *
     * @param engine process engine providing the demo identity and resource services
     */
    public WorkflowDemoAccess(ProcessEngine engine) {
        this.engine = engine;
    }

    /**
     * Grants the guest identity the native permissions needed by the two public workflow
     * definitions.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void initialize() {
        grant(Resources.PROCESS_INSTANCE, Authorization.ANY, Permissions.CREATE);
        for (String key : new String[] {PUBLIC_PROCESS, PUBLIC_TASK_FIRST}) {
            grant(
                    Resources.PROCESS_DEFINITION,
                    key,
                    Permissions.READ,
                    Permissions.CREATE_INSTANCE,
                    Permissions.READ_INSTANCE,
                    Permissions.READ_TASK,
                    Permissions.TASK_WORK,
                    Permissions.READ_HISTORY);
        }
    }

    private void grant(Resource resource, String resourceId, Permissions... permissions) {
        var service = engine.getAuthorizationService();
        var existing =
                service.createAuthorizationQuery()
                        .userIdIn(WorkflowAuthenticationProvider.GUEST)
                        .resourceType(resource.resourceType())
                        .resourceId(resourceId)
                        .list();
        Authorization authorization =
                existing.stream()
                        .filter(
                                item ->
                                        item.getAuthorizationType()
                                                == Authorization.AUTH_TYPE_GRANT)
                        .findFirst()
                        .orElseGet(
                                () ->
                                        service.createNewAuthorization(
                                                Authorization.AUTH_TYPE_GRANT));
        authorization.setUserId(WorkflowAuthenticationProvider.GUEST);
        authorization.setResource(resource);
        authorization.setResourceId(resourceId);
        // This synthetic identity's managed grant is exact, so upgrading the demo also
        // removes its previous UPDATE_TASK permission rather than accumulating permissions.
        authorization.setPermissions(permissions);
        service.saveAuthorization(authorization);
    }
}
