package io.github.kchobantonov.camunda.jsonforms.plugin.validation;

import java.util.Map;
import org.camunda.bpm.engine.delegate.VariableScope;
import org.camunda.bpm.engine.impl.delegate.DelegateInvocation;

/**
 * Engine delegate invocation that preserves the submitted payload and optional task-action
 * discriminator.
 */
public class JsonFormsValidatorInvocation extends DelegateInvocation {

    protected JsonFormsValidator validator;
    protected Map<String, Object> submittedValues;
    protected VariableScope variableScope;
    private String action;

    /**
     * Creates a context-aware validator invocation for the supplied submission and action.
     *
     * @param validator resolved application validator
     * @param submittedValues variables supplied by this submission
     * @param variableScope current task or execution scope
     */
    public JsonFormsValidatorInvocation(
            JsonFormsValidator validator,
            final Map<String, Object> submittedValues,
            VariableScope variableScope) {
        super(null, null);
        this.validator = validator;
        this.submittedValues = submittedValues;
        this.variableScope = variableScope;
    }

    /**
     * Creates a context-aware validator invocation for the supplied submission and action.
     *
     * @param validator resolved application validator
     * @param values variables supplied by this submission
     * @param scope current task or execution scope
     * @param action task action discriminator used by the declared validator and audit metadata
     */
    public JsonFormsValidatorInvocation(
            JsonFormsValidator validator,
            Map<String, Object> values,
            VariableScope scope,
            String action) {
        this(validator, values, scope);
        this.action = action;
    }

    /**
     * Invokes submission or action validation and stores the Boolean delegate result.
     *
     * @throws Exception if the application validator fails
     */
    protected void invoke() throws Exception {
        invocationResult =
                action == null
                        ? validator.validate(submittedValues, variableScope)
                        : validator.validateAction(action, submittedValues, variableScope);
    }

    public Boolean getInvocationResult() {
        return (Boolean) super.getInvocationResult();
    }
}
