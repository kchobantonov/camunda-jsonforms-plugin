package io.github.kchobantonov.camunda.jsonforms.plugin.validation;

import java.util.Map;
import org.camunda.bpm.engine.delegate.VariableScope;

/** Application extension point for whole-submission and task-action validation. */
public interface JsonFormsValidator {
    /**
     * Validates the submitted form data against the JSON schema.
     *
     * @param submittedValues the submitted form data
     * @param variableScope the variable scope
     * @return true if the form data is valid, false otherwise
     */
    public boolean validate(Map<String, Object> submittedValues, VariableScope variableScope);

    /**
     * Task-action payloads use the ordinary form validation policy by default.
     *
     * @param action task action discriminator used by the declared validator and audit metadata
     * @param submittedValues variables supplied by this submission
     * @param variableScope current task or execution scope
     * @return true when the action payload is accepted
     */
    default boolean validateAction(
            String action, Map<String, Object> submittedValues, VariableScope variableScope) {
        return validate(submittedValues, variableScope);
    }
}
