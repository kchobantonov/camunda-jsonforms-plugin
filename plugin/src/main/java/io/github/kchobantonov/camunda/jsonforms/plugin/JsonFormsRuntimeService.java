package io.github.kchobantonov.camunda.jsonforms.plugin;

import org.camunda.bpm.engine.impl.ProcessInstantiationBuilderImpl;
import org.camunda.bpm.engine.impl.RuntimeServiceImpl;
import org.camunda.bpm.engine.impl.cfg.CommandChecker;
import org.camunda.bpm.engine.impl.cmd.GetDeployedProcessDefinitionCmd;
import org.camunda.bpm.engine.impl.cmd.StartProcessInstanceAtActivitiesCmd;
import org.camunda.bpm.engine.impl.cmd.StartProcessInstanceCmd;
import org.camunda.bpm.engine.impl.interceptor.Command;
import org.camunda.bpm.engine.impl.interceptor.CommandContext;
import org.camunda.bpm.engine.impl.interceptor.CommandExecutor;
import org.camunda.bpm.engine.impl.persistence.entity.ExecutionEntity;
import org.camunda.bpm.engine.impl.persistence.entity.ProcessDefinitionEntity;
import org.camunda.bpm.engine.runtime.ProcessInstantiationBuilder;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;

/**
 * Opt-in validation for ordinary direct starts. Guarded start forms require entry at the start
 * event.
 */
public class JsonFormsRuntimeService extends RuntimeServiceImpl {
    @Override
    public ProcessInstantiationBuilder createProcessInstanceById(String id) {
        return new ValidatingBuilder(id, null);
    }

    @Override
    public ProcessInstantiationBuilder createProcessInstanceByKey(String key) {
        return new ValidatingBuilder(null, key);
    }

    private class ValidatingBuilder extends ProcessInstantiationBuilderImpl {
        void pinDefinition(String id) {
            processDefinitionId = id;
            processDefinitionKey = null;
        }

        ValidatingBuilder(String id, String key) {
            super(JsonFormsRuntimeService.this.commandExecutor);
            processDefinitionId = id;
            processDefinitionKey = key;
            CommandExecutor engine = commandExecutor;
            commandExecutor =
                    new CommandExecutor() {
                        @Override
                        public <T> T execute(Command<T> command) {
                            if (!(command instanceof StartProcessInstanceCmd)
                                    && !(command instanceof StartProcessInstanceAtActivitiesCmd)) {
                                return engine.execute(command);
                            }
                            // One command context for definition resolution, validation and the
                            // start.
                            return engine.execute(
                                    context -> {
                                        String requestedId = processDefinitionId;
                                        String requestedKey = processDefinitionKey;
                                        try {
                                            validateStart(ValidatingBuilder.this, context);
                                            return command.execute(context);
                                        } finally {
                                            processDefinitionId = requestedId;
                                            processDefinitionKey = requestedKey;
                                        }
                                    });
                        }
                    };
        }
    }

    /**
     * Resolves and validates a native process-instantiation request before execution begins.
     *
     * @param builder native instantiation request, including submitted and activity-local variables
     * @param context current engine command context
     */
    protected void validateStart(ProcessInstantiationBuilderImpl builder, CommandContext context) {
        // Use the engine's resolver: an explicitly tenantless selection differs from no selection.
        // Resolution errors propagate; infrastructure failures must never switch validation off.
        ProcessDefinitionEntity definition =
                new GetDeployedProcessDefinitionCmd(builder, false).execute(context);
        for (CommandChecker checker :
                context.getProcessEngineConfiguration().getCommandCheckers()) {
            checker.checkCreateProcessInstance(definition);
        }
        if (!(definition.getStartFormHandler() instanceof JsonFormsFormHandler handler)
                || !handler.hasValidator()) return;

        if (!builder.getModificationBuilder().getModificationOperations().isEmpty()) {
            throw new JsonFormsValidatorException(
                    java.util.List.of(
                            new JsonFormsErrorObject(
                                    "startInstructions",
                                    "",
                                    null,
                                    "A validated start form requires entry at its start event")));
        }
        ExecutionEntity scope = new ExecutionEntity();
        scope.setProcessDefinition(definition);
        scope.setActivity(definition.getInitial());
        VariableMap base = Variables.createVariables();
        if (builder.getVariables() != null) base.putAll(builder.getVariables());
        handler.validate(base, scope);
        if (builder instanceof ValidatingBuilder owned) owned.pinDefinition(definition.getId());
    }

    @Override
    public org.camunda.bpm.engine.runtime.RestartProcessInstanceBuilder restartProcessInstances(
            String id) {
        CommandExecutor engine = commandExecutor;
        return new org.camunda.bpm.engine.impl.RestartProcessInstanceBuilderImpl(
                new CommandExecutor() {
                    @Override
                    public <T> T execute(Command<T> command) {
                        return engine.execute(
                                context -> {
                                    var definition =
                                            context.getProcessEngineConfiguration()
                                                    .getDeploymentCache()
                                                    .findDeployedProcessDefinitionById(id);
                                    if (definition.getStartFormHandler()
                                                    instanceof JsonFormsFormHandler handler
                                            && handler.hasValidator()) {
                                        for (CommandChecker checker :
                                                context.getProcessEngineConfiguration()
                                                        .getCommandCheckers()) {
                                            checker.checkCreateProcessInstance(definition);
                                        }
                                        throw new JsonFormsValidatorException(
                                                java.util.List.of(
                                                        new JsonFormsErrorObject(
                                                                "startInstructions",
                                                                "",
                                                                null,
                                                                "A process with a validated start form cannot be restarted at arbitrary activities")));
                                    }
                                    return command.execute(context);
                                });
                    }
                },
                id);
    }
}
