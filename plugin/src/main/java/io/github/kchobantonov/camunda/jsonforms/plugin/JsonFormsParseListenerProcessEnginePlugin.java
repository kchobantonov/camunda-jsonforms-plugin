package io.github.kchobantonov.camunda.jsonforms.plugin;

import java.util.ArrayList;
import org.camunda.bpm.engine.impl.cfg.AbstractProcessEnginePlugin;
import org.camunda.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;

/** Installs the JSON Forms BPMN parse listener before process definitions are parsed. */
public class JsonFormsParseListenerProcessEnginePlugin extends AbstractProcessEnginePlugin {
    private final JsonFormsSubmissionAudit audit;

    /** Creates the BPMN parse integration with submission auditing disabled. */
    public JsonFormsParseListenerProcessEnginePlugin() {
        this(JsonFormsSubmissionAudit.DISABLED);
    }

    /**
     * Creates the parse-listener plugin with the supplied submission-audit policy.
     *
     * @param audit task-local submission auditing policy
     */
    public JsonFormsParseListenerProcessEnginePlugin(JsonFormsSubmissionAudit audit) {
        this.audit = audit;
    }

    @Override
    public void preInit(ProcessEngineConfigurationImpl processEngineConfiguration) {
        if (processEngineConfiguration.getCustomPreBPMNParseListeners() == null) {
            processEngineConfiguration.setCustomPreBPMNParseListeners(new ArrayList<>());
        }
        processEngineConfiguration
                .getCustomPreBPMNParseListeners()
                .add(new JsonFormsParseListener(audit));
    }
}
