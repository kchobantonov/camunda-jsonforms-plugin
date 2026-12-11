package io.github.kchobantonov.camunda.jsonforms.plugin;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.camunda.bpm.engine.ProcessEngineException;
import org.camunda.bpm.engine.impl.context.Context;
import org.camunda.bpm.engine.impl.persistence.entity.TaskEntity;
import org.camunda.bpm.engine.impl.persistence.entity.VariableInstanceEntity;
import org.camunda.bpm.engine.impl.util.ClockUtil;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.camunda.bpm.engine.variable.value.FileValue;
import org.camunda.bpm.engine.variable.value.TypedValue;

/**
 * Records typed submission metadata as JSON and values as native task-local variables. Recording
 * joins the native command transaction. Names intentionally shadow process variables while the task
 * lives; form submission clears managed copies before its native scope-based writes, then replaces
 * them before task lifecycle listeners run.
 */
public final class JsonFormsSubmissionAudit {
    public static final String DEFAULT_VARIABLE_NAME = "__jsonformsSubmission";
    public static final JsonFormsSubmissionAudit DISABLED =
            new JsonFormsSubmissionAudit(false, DEFAULT_VARIABLE_NAME, List.of());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final boolean enabled;
    private final String variableName;
    private final Set<String> excludedVariables;

    /**
     * Creates the task-local submission audit policy and reserved metadata-variable configuration.
     *
     * @param enabled whether accepted task submissions are recorded
     * @param variableName reserved task-local audit metadata name
     * @param excludedVariables variable names omitted from task-local snapshots
     */
    public JsonFormsSubmissionAudit(
            boolean enabled, String variableName, List<String> excludedVariables) {
        if (variableName == null || variableName.isBlank()) {
            throw new IllegalArgumentException("Submission audit variable-name must not be blank");
        }
        this.enabled = enabled;
        this.variableName = variableName;
        this.excludedVariables = Set.copyOf(excludedVariables);
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Caller input must never replace the server-generated audit envelope.
     *
     * @param submitted variables supplied by the accepted or pending submission
     */
    public void checkReservedVariable(Map<String, ?> submitted) {
        if (enabled && submitted != null && submitted.containsKey(variableName)) {
            throw new JsonFormsValidatorException(
                    List.of(
                            new JsonFormsErrorObject(
                                    "readOnly",
                                    "/" + variableName.replace("~", "~0").replace("/", "~1"),
                                    null,
                                    "The submission audit variable is reserved")));
        }
    }

    /** Separate streams so storing either copy cannot exhaust the other's file value. */
    public record PreparedSubmission(VariableMap processVariables, VariableMap localVariables) {}

    /**
     * Creates independent process/local variable maps, copying file streams before either is
     * consumed.
     *
     * @param submitted variables supplied by the accepted or pending submission
     * @return independent process and task-local variable maps
     */
    public PreparedSubmission prepare(Map<String, Object> submitted) {
        VariableMap process = Variables.fromMap(submitted == null ? Map.of() : submitted);
        VariableMap local = Variables.fromMap(submitted == null ? Map.of() : submitted);
        for (String name : process.keySet()) {
            TypedValue value = process.getValueTyped(name);
            if (value instanceof FileValue file
                    && file.getValue() != null
                    && !excluded(value, name)) {
                try {
                    byte[] content = file.getValue().readAllBytes();
                    process.putValueTyped(name, copyFile(file, content));
                    local.putValueTyped(name, copyFile(file, content));
                } catch (IOException exception) {
                    throw new ProcessEngineException(
                            "Cannot copy submitted file variable " + name, exception);
                }
            }
        }
        return new PreparedSubmission(process, local);
    }

    private FileValue copyFile(FileValue source, byte[] content) {
        return Variables.fileValue(source.getFilename())
                .file(content)
                .mimeType(source.getMimeType())
                .encoding(source.getEncoding())
                .create();
    }

    private boolean excluded(TypedValue value, String name) {
        return excludedVariables.contains(name) || value.isTransient();
    }

    /**
     * Remove only variables owned by the previous version-2 submission. Necessary before native
     * submit-form writes, which otherwise update the task-local copy instead of the corresponding
     * process variable. The command transaction restores these values if any later step fails.
     *
     * @param task task whose form or audit variables are being accessed
     */
    public void clearLocalVariables(TaskEntity task) {
        if (!enabled || !task.hasVariableLocal(variableName)) return;
        try {
            JsonFormsSubmissionSnapshot previous =
                    MAPPER.readValue(
                            (String) task.getVariableLocal(variableName),
                            JsonFormsSubmissionSnapshot.class);
            if (previous == null
                    || previous.getVariableTypes() == null
                    || previous.getVariableInstanceIds() == null
                    || previous.getVersion() < 1
                    || previous.getVersion() > 2) {
                throw new IllegalArgumentException(
                        "Invalid submission metadata structure or version");
            }
            if (previous.getVersion() == 2) {
                for (String name : previous.getVariableTypes().keySet()) {
                    if (!name.equals(variableName) && task.hasVariableLocal(name)) {
                        VariableInstanceEntity current =
                                (VariableInstanceEntity) task.getVariableInstanceLocal(name);
                        if (Objects.equals(
                                current.getId(), previous.getVariableInstanceIds().get(name))) {
                            task.removeVariableLocal(name);
                        }
                    }
                }
            }
        } catch (IOException | ClassCastException | IllegalArgumentException exception) {
            throw new ProcessEngineException(
                    "Cannot read previous submission audit metadata; an administrator must inspect and remove the task-local metadata variable "
                            + variableName,
                    exception);
        }
    }

    /**
     * Invoke only after authorization and validation, before native task lifecycle events.
     *
     * @param task task whose form or audit variables are being accessed
     * @param action task action discriminator used by the declared validator and audit metadata
     * @param submitted variables supplied by the accepted or pending submission
     */
    public void record(TaskEntity task, String action, Map<String, Object> submitted) {
        if (!enabled) return;
        checkReservedVariable(submitted);
        clearLocalVariables(task);
        JsonFormsSubmissionSnapshot snapshot = new JsonFormsSubmissionSnapshot();
        snapshot.setSubmissionId(UUID.randomUUID().toString());
        snapshot.setTaskId(task.getId());
        snapshot.setTaskDefinitionKey(task.getTaskDefinitionKey());
        snapshot.setProcessInstanceId(task.getProcessInstanceId());
        snapshot.setAction(action);
        snapshot.setTimestamp(ClockUtil.getCurrentTime().toInstant().toString());
        var authentication =
                Context.getCommandContext()
                        .getProcessEngineConfiguration()
                        .getIdentityService()
                        .getCurrentAuthentication();
        snapshot.setUserId(authentication == null ? null : authentication.getUserId());
        var variables = Variables.fromMap(submitted == null ? Map.of() : submitted);
        for (String name : variables.keySet()) {
            TypedValue value = variables.getValueTyped(name);
            if (excluded(value, name)) {
                snapshot.getExcludedVariables().add(name);
                continue;
            }
            task.setVariableLocal(name, value);
            snapshot.getVariableTypes()
                    .put(name, task.getVariableLocalTyped(name, false).getType().getName());
            VariableInstanceEntity stored =
                    (VariableInstanceEntity) task.getVariableInstanceLocal(name);
            snapshot.getVariableInstanceIds().put(name, stored.getId());
            snapshot.getVariableRevisions().put(name, stored.getRevision());
        }
        try {
            task.setVariableLocal(variableName, MAPPER.writeValueAsString(snapshot));
        } catch (IOException exception) {
            throw new ProcessEngineException(
                    "Cannot serialize submission audit metadata", exception);
        }
    }
}
