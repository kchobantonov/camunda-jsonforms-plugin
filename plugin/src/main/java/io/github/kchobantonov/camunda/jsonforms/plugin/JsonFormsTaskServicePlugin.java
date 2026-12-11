package io.github.kchobantonov.camunda.jsonforms.plugin;

import org.camunda.bpm.engine.impl.cfg.AbstractProcessEnginePlugin;
import org.camunda.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;

/**
 * Installs {@link JsonFormsTaskService} with independently configured completion and
 * resolve/error/escalation validation. Tasks must declare a form validator.
 *
 * <p>The no-argument constructor preserves completion-only behavior. Spring's opt-in properties
 * select either guard without implicitly enabling the other. Applications installing the plugin
 * directly can use the two-argument constructor. The three-argument constructor adds submission
 * auditing and enables validation for both command families whenever auditing is enabled.
 */
public class JsonFormsTaskServicePlugin extends AbstractProcessEnginePlugin {
    private final boolean validateComplete;
    private final boolean validateActions;
    private final JsonFormsSubmissionAudit audit;

    /**
     * Creates the completion-validation integration with task-action guards and auditing disabled.
     */
    public JsonFormsTaskServicePlugin() {
        this(true, false);
    }

    /**
     * Creates a task-service plugin with independent completion/action guards and audit policy.
     *
     * @param validateComplete whether direct task completion validates the declared form schema
     * @param validateActions whether resolve/error/escalation validate the declared form schema
     */
    public JsonFormsTaskServicePlugin(boolean validateComplete, boolean validateActions) {
        this(validateComplete, validateActions, JsonFormsSubmissionAudit.DISABLED);
    }

    /**
     * Creates a task-service plugin with independent completion/action guards and audit policy.
     *
     * @param validateComplete whether direct task completion validates the declared form schema
     * @param validateActions whether resolve/error/escalation validate the declared form schema
     * @param audit task-local submission auditing policy
     */
    public JsonFormsTaskServicePlugin(
            boolean validateComplete, boolean validateActions, JsonFormsSubmissionAudit audit) {
        this.validateComplete = validateComplete;
        this.validateActions = validateActions;
        this.audit = audit;
    }

    @Override
    public void preInit(ProcessEngineConfigurationImpl processEngineConfiguration) {
        processEngineConfiguration.setTaskService(
                new JsonFormsTaskService(validateComplete, validateActions, audit));
    }
}
