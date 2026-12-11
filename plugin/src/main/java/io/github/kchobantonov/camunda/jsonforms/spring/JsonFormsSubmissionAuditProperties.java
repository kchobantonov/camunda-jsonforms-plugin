package io.github.kchobantonov.camunda.jsonforms.spring;

import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsSubmissionAudit;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Optional per-task snapshots of accepted submissions. */
@ConfigurationProperties(prefix = "camunda.jsonforms.submission-audit")
public class JsonFormsSubmissionAuditProperties {
    private boolean enabled;
    private String variableName = JsonFormsSubmissionAudit.DEFAULT_VARIABLE_NAME;
    private List<String> excludedVariables = new ArrayList<>();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getVariableName() {
        return variableName;
    }

    public void setVariableName(String variableName) {
        this.variableName = variableName;
    }

    public List<String> getExcludedVariables() {
        return excludedVariables;
    }

    public void setExcludedVariables(List<String> excludedVariables) {
        this.excludedVariables = excludedVariables;
    }

    /**
     * Builds the engine audit policy from the bound Spring properties.
     *
     * @return submission-audit policy built from these properties
     */
    public JsonFormsSubmissionAudit createAudit() {
        return new JsonFormsSubmissionAudit(enabled, variableName, excludedVariables);
    }
}
