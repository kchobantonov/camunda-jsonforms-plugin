package io.github.kchobantonov.camunda.jsonforms.plugin.validation;

import java.util.Map;
import java.util.concurrent.Callable;
import org.camunda.bpm.application.InvocationContext;
import org.camunda.bpm.application.ProcessApplicationReference;
import org.camunda.bpm.engine.ProcessEngineException;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.Expression;
import org.camunda.bpm.engine.delegate.VariableScope;
import org.camunda.bpm.engine.impl.context.Context;
import org.camunda.bpm.engine.impl.context.ProcessApplicationContextUtil;
import org.camunda.bpm.engine.impl.persistence.entity.ExecutionEntity;
import org.camunda.bpm.engine.impl.persistence.entity.TaskEntity;
import org.camunda.bpm.engine.impl.util.ReflectUtil;

/** Resolves a validator class or expression and invokes it in the process-application context. */
public class DelegateJsonFormsValidator implements JsonFormsValidator {

    protected String clazz;
    protected Expression delegateExpression;

    /**
     * Creates a validator delegate resolved from a class name or expression.
     *
     * @param expression expression resolving the application validator
     */
    public DelegateJsonFormsValidator(Expression expression) {
        delegateExpression = expression;
    }

    /**
     * Creates a validator delegate resolved from a class name or expression.
     *
     * @param clazz fully qualified validator implementation class name
     */
    public DelegateJsonFormsValidator(String clazz) {
        this.clazz = clazz;
    }

    @Override
    public boolean validate(
            final Map<String, Object> submittedValues, final VariableScope variableScope) {

        return validateWithAction(submittedValues, variableScope, null);
    }

    @Override
    public boolean validateAction(String action, Map<String, Object> values, VariableScope scope) {
        return validateWithAction(values, scope, action);
    }

    private boolean validateWithAction(
            Map<String, Object> submittedValues, VariableScope variableScope, String action) {
        final DelegateExecution execution = getExecution(variableScope);

        if (shouldPerformPaContextSwitch(execution)) {
            ProcessApplicationReference processApplicationReference =
                    ProcessApplicationContextUtil.getTargetProcessApplication(
                            (ExecutionEntity) execution);

            return Context.executeWithinProcessApplication(
                    new Callable<Boolean>() {
                        public Boolean call() throws Exception {
                            return action == null
                                    ? doValidate(submittedValues, variableScope)
                                    : doValidate(submittedValues, variableScope, action);
                        }
                    },
                    processApplicationReference,
                    new InvocationContext(execution));

        } else {
            return action == null
                    ? doValidate(submittedValues, variableScope)
                    : doValidate(submittedValues, variableScope, action);
        }
    }

    /**
     * Obtains the execution associated with a task or execution variable scope.
     *
     * @param variableScope current task or execution scope
     * @return associated execution, or null when the scope has no execution
     */
    public DelegateExecution getExecution(VariableScope variableScope) {
        if (variableScope instanceof DelegateExecution) {
            return (DelegateExecution) variableScope;
        } else if (variableScope instanceof TaskEntity) {
            return ((TaskEntity) variableScope).getExecution();
        } else {
            return null;
        }
    }

    /**
     * Determines whether validator invocation must switch to its process-application context.
     *
     * @param execution execution whose process-application context is considered
     * @return true when the validator requires a different process-application context
     */
    protected boolean shouldPerformPaContextSwitch(DelegateExecution execution) {
        if (execution == null) {
            return false;
        } else {
            ProcessApplicationReference targetPa =
                    ProcessApplicationContextUtil.getTargetProcessApplication(
                            (ExecutionEntity) execution);
            return targetPa != null && !targetPa.equals(Context.getCurrentProcessApplication());
        }
    }

    /**
     * Invokes the resolved validator for a submission or a specific task action.
     *
     * @param submittedValues variables supplied by this submission
     * @param variableScope current task or execution scope
     * @return true when the validator accepts the payload
     */
    protected boolean doValidate(
            final Map<String, Object> submittedValues, final VariableScope variableScope) {
        return doValidate(submittedValues, variableScope, null);
    }

    /**
     * Invokes the resolved validator for a submission or a specific task action.
     *
     * @param submittedValues variables supplied by this submission
     * @param variableScope current task or execution scope
     * @param action task action discriminator used by the declared validator and audit metadata
     * @return true when the validator accepts the payload
     */
    protected boolean doValidate(
            Map<String, Object> submittedValues, VariableScope variableScope, String action) {
        JsonFormsValidator validator;

        if (clazz != null) {
            // resolve validator using Fully Qualified Classname
            Object validatorObject = ReflectUtil.instantiate(clazz);
            if (validatorObject instanceof JsonFormsValidator) {
                validator = (JsonFormsValidator) validatorObject;

            } else {
                throw new ProcessEngineException(
                        "Validator class '"
                                + clazz
                                + "' is not an instance of "
                                + JsonFormsValidator.class.getName());
            }
        } else {
            // resolve validator using expression
            Object validatorObject = delegateExpression.getValue(getExecution(variableScope));
            if (validatorObject instanceof JsonFormsValidator) {
                validator = (JsonFormsValidator) validatorObject;

            } else {
                throw new ProcessEngineException(
                        "Validator expression '"
                                + delegateExpression
                                + "' does not resolve to instance of "
                                + JsonFormsValidator.class.getName());
            }
        }

        JsonFormsValidatorInvocation invocation =
                new JsonFormsValidatorInvocation(validator, submittedValues, variableScope, action);
        try {
            Context.getProcessEngineConfiguration()
                    .getDelegateInterceptor()
                    .handleInvocation(invocation);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new ProcessEngineException(e);
        }

        return invocation.getInvocationResult();
    }
}
