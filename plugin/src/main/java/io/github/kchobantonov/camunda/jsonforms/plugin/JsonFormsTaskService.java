package io.github.kchobantonov.camunda.jsonforms.plugin;

import java.util.Map;
import org.camunda.bpm.engine.impl.TaskServiceImpl;
import org.camunda.bpm.engine.impl.cmd.CompleteTaskCmd;
import org.camunda.bpm.engine.impl.cmd.HandleTaskBpmnErrorCmd;
import org.camunda.bpm.engine.impl.cmd.HandleTaskEscalationCmd;
import org.camunda.bpm.engine.impl.cmd.ResolveTaskCmd;
import org.camunda.bpm.engine.impl.interceptor.CommandContext;
import org.camunda.bpm.engine.impl.persistence.entity.TaskEntity;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;

/**
 * Holds direct task completion and configured task actions to the JSON form's submission contract.
 *
 * <p>Camunda invokes form handlers on {@code FormService.submitTaskForm}, but its ordinary {@code
 * TaskService.complete} command does not. Without this opt-in service, a caller using {@code POST
 * /task/{id}/complete} bypasses the declared form validator, including readOnly, const and
 * additionalProperties restrictions.
 *
 * <p>The native {@link CompleteTaskCmd} still performs authorization, completion, history and
 * return-variable handling. Its task-work checks run first; validation then runs in the same
 * command context before submitted variables are stored. This preserves completion semantics rather
 * than rerouting through form submission.
 *
 * <p>Validation sees the submitted variables, not the already merged execution scope. A completion
 * listener cannot make that distinction and consequently cannot enforce the submission's
 * additionalProperties contract reliably. Optional resolve, BPMN error and escalation guards also
 * validate before their native commands write variables. Each retains native lifecycle/history
 * behavior and uses the same form schema. A payload discriminator can select ordinary conditional
 * rules. An optional submission audit records accepted values as native task-local variables and
 * typed JSON metadata in one reserved local variable before native lifecycle events. Auditing
 * enables validation for all covered task commands and joins their transaction, so later failures
 * roll it back. Tasks without a declared validator remain unchanged. Custom validators should be
 * free of external side effects because the engine transaction can roll back.
 *
 * @see JsonFormsTaskServicePlugin
 * @see JsonFormsFormHandler#validate
 */
public class JsonFormsTaskService extends TaskServiceImpl {
    private final boolean validateComplete;
    private final boolean validateActions;
    private final JsonFormsSubmissionAudit audit;

    /**
     * Creates the completion-validation integration with task-action guards and auditing disabled.
     */
    public JsonFormsTaskService() {
        this(true, false);
    }

    /**
     * Creates a task service with independent completion/action guards and submission auditing.
     *
     * @param validateComplete whether direct task completion validates the declared form schema
     * @param validateActions whether resolve/error/escalation validate the declared form schema
     */
    public JsonFormsTaskService(boolean validateComplete, boolean validateActions) {
        this(validateComplete, validateActions, JsonFormsSubmissionAudit.DISABLED);
    }

    /**
     * Creates a task service with independent completion/action guards and submission auditing.
     *
     * @param validateComplete whether direct task completion validates the declared form schema
     * @param validateActions whether resolve/error/escalation validate the declared form schema
     * @param audit task-local submission auditing policy
     */
    public JsonFormsTaskService(
            boolean validateComplete, boolean validateActions, JsonFormsSubmissionAudit audit) {
        // Audited submissions must pass the declared validator on every supported path.
        this.validateComplete = validateComplete || audit.isEnabled();
        this.validateActions = validateActions || audit.isEnabled();
        this.audit = audit;
    }

    public boolean isCompletionValidationEnabled() {
        return validateComplete;
    }

    public boolean isActionValidationEnabled() {
        return validateActions;
    }

    @Override
    public void complete(String taskId) {
        complete(taskId, null);
    }

    @Override
    public void complete(String taskId, Map<String, Object> variables) {
        if (validateComplete)
            commandExecutor.execute(validatedCommand(taskId, variables, false, false));
        else super.complete(taskId, variables);
    }

    @Override
    public VariableMap completeWithVariablesInReturn(
            String taskId, Map<String, Object> variables, boolean deserializeValues) {
        return validateComplete
                ? commandExecutor.execute(
                        validatedCommand(taskId, variables, true, deserializeValues))
                : super.completeWithVariablesInReturn(taskId, variables, deserializeValues);
    }

    private CompleteTaskCmd validatedCommand(
            String taskId,
            Map<String, Object> variables,
            boolean returnVariables,
            boolean deserializeValues) {
        return new CompleteTaskCmd(taskId, variables, returnVariables, deserializeValues) {
            @Override
            protected void checkCompleteTask(TaskEntity task, CommandContext context) {
                super.checkCompleteTask(task, context);
                checkAuditVariable(task, variables);
                validateSubmission(taskId, variables);
                this.variables = recordSubmission(task, "complete", variables);
            }
        };
    }

    @Override
    public void resolveTask(String taskId) {
        resolveTask(taskId, null);
    }

    @Override
    public void resolveTask(String taskId, Map<String, Object> variables) {
        if (!validateActions) {
            super.resolveTask(taskId, variables);
            return;
        }
        commandExecutor.execute(
                new ResolveTaskCmd(taskId, variables) {
                    @Override
                    protected void checkCompleteTask(TaskEntity task, CommandContext context) {
                        super.checkCompleteTask(task, context);
                        if (hasValidator(task)
                                && task.getDelegationState()
                                        != org.camunda.bpm.engine.task.DelegationState.PENDING) {
                            throw new org.camunda.bpm.engine.BadUserRequestException(
                                    "Only a pending delegated JSON Forms task can be resolved");
                        }
                        this.variables = validateActionSubmission(task, variables, "resolve");
                    }
                });
    }

    @Override
    public void handleBpmnError(String taskId, String errorCode) {
        handleBpmnError(taskId, errorCode, null, null);
    }

    @Override
    public void handleBpmnError(String taskId, String errorCode, String errorMessage) {
        handleBpmnError(taskId, errorCode, errorMessage, null);
    }

    @Override
    public void handleBpmnError(
            String taskId, String errorCode, String errorMessage, Map<String, Object> variables) {
        if (!validateActions) {
            super.handleBpmnError(taskId, errorCode, errorMessage, variables);
            return;
        }
        commandExecutor.execute(
                new HandleTaskBpmnErrorCmd(taskId, errorCode, errorMessage, variables) {
                    @Override
                    public Void execute(CommandContext context) {
                        validateInput();
                        this.variables =
                                checkAndValidateAction(context, taskId, variables, "bpmnError");
                        return super.execute(context);
                    }
                });
    }

    @Override
    public void handleEscalation(String taskId, String escalationCode) {
        handleEscalation(taskId, escalationCode, null);
    }

    @Override
    public void handleEscalation(
            String taskId, String escalationCode, Map<String, Object> variables) {
        if (!validateActions) {
            super.handleEscalation(taskId, escalationCode, variables);
            return;
        }
        commandExecutor.execute(
                new HandleTaskEscalationCmd(taskId, escalationCode, variables) {
                    @Override
                    public Void execute(CommandContext context) {
                        validateInput();
                        this.variables =
                                checkAndValidateAction(
                                        context, taskId, variables, "bpmnEscalation");
                        return super.execute(context);
                    }
                });
    }

    private Map<String, Object> checkAndValidateAction(
            CommandContext context, String taskId, Map<String, Object> variables, String action) {
        TaskEntity task = context.getTaskManager().findTaskById(taskId);
        if (task == null)
            return variables; // the native command supplies its normal not-found response
        for (var checker : context.getProcessEngineConfiguration().getCommandCheckers())
            checker.checkTaskWork(task);
        return validateActionSubmission(task, variables, action);
    }

    private Map<String, Object> validateActionSubmission(
            TaskEntity task, Map<String, Object> variables, String action) {
        if (task.getTaskDefinition() != null
                && task.getTaskDefinition().getTaskFormHandler()
                        instanceof JsonFormsFormHandler handler) {
            checkAuditVariable(task, variables);
            handler.validateAction(
                    action,
                    variables == null ? Variables.createVariables() : Variables.fromMap(variables),
                    task);
            return recordSubmission(task, action, variables);
        }
        return variables;
    }

    private void checkAuditVariable(TaskEntity task, Map<String, Object> variables) {
        if (hasValidator(task)) audit.checkReservedVariable(variables);
    }

    private Map<String, Object> recordSubmission(
            TaskEntity task, String action, Map<String, Object> variables) {
        if (!hasValidator(task) || !audit.isEnabled()) return variables;
        var prepared = audit.prepare(variables);
        audit.record(task, action, prepared.localVariables());
        return prepared.processVariables();
    }

    private boolean hasValidator(TaskEntity task) {
        return task.getTaskDefinition() != null
                && task.getTaskDefinition().getTaskFormHandler()
                        instanceof JsonFormsFormHandler handler
                && handler.hasValidator();
    }

    /**
     * Retained extension hook. Nested execution joins the completion's command context.
     *
     * @param taskId identifier of the task whose form is being accessed
     * @param variables variables supplied by this submission
     */
    protected void validateSubmission(String taskId, Map<String, Object> variables) {
        VariableMap submitted =
                variables == null ? Variables.createVariables() : Variables.fromMap(variables);
        commandExecutor.execute(
                context -> {
                    TaskEntity task = context.getTaskManager().findTaskById(taskId);
                    if (task != null
                            && task.getTaskDefinition() != null
                            && task.getTaskDefinition().getTaskFormHandler()
                                    instanceof JsonFormsFormHandler handler) {
                        handler.validate(submitted, task);
                    }
                    return null;
                });
    }
}
