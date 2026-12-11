package io.github.kchobantonov.camunda.jsonforms.plugin;

import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DelegateJsonFormsValidator;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.camunda.bpm.engine.delegate.Expression;
import org.camunda.bpm.engine.delegate.VariableScope;
import org.camunda.bpm.engine.form.StartFormData;
import org.camunda.bpm.engine.form.TaskFormData;
import org.camunda.bpm.engine.impl.bpmn.parser.BpmnParse;
import org.camunda.bpm.engine.impl.context.Context;
import org.camunda.bpm.engine.impl.el.ExpressionManager;
import org.camunda.bpm.engine.impl.form.FormDataImpl;
import org.camunda.bpm.engine.impl.form.handler.StartFormHandler;
import org.camunda.bpm.engine.impl.form.handler.TaskFormHandler;
import org.camunda.bpm.engine.impl.interceptor.CommandContext;
import org.camunda.bpm.engine.impl.persistence.entity.DeploymentEntity;
import org.camunda.bpm.engine.impl.persistence.entity.ProcessDefinitionEntity;
import org.camunda.bpm.engine.impl.persistence.entity.TaskEntity;
import org.camunda.bpm.engine.impl.util.StringUtil;
import org.camunda.bpm.engine.impl.util.xml.Element;
import org.camunda.bpm.engine.variable.VariableMap;

/**
 * Decorates native form submission with whole-payload validation and optional task-local auditing.
 */
public class JsonFormsFormHandler implements TaskFormHandler, StartFormHandler {
    public static final String JSON_FORMS_VALIDATOR_EXTENSION_PROPERTY = "jsonFormsValidator";

    private StartFormHandler startFormHandler;
    private TaskFormHandler taskFormHandler;

    /** Whole-submission validator declared by the jsonFormsValidator extension property. */
    private DelegateJsonFormsValidator validator;

    private JsonFormsSubmissionAudit submissionAudit = JsonFormsSubmissionAudit.DISABLED;

    public void setSubmissionAudit(JsonFormsSubmissionAudit audit) {
        this.submissionAudit = audit;
    }

    /**
     * Wraps the native start or task form handler while retaining its engine behavior.
     *
     * @param startFormHandler native start-form handler being decorated
     */
    public JsonFormsFormHandler(StartFormHandler startFormHandler) {
        this.startFormHandler = startFormHandler;
    }

    /**
     * Wraps the native start or task form handler while retaining its engine behavior.
     *
     * @param taskFormHandler native task-form handler being decorated
     */
    public JsonFormsFormHandler(TaskFormHandler taskFormHandler) {
        this.taskFormHandler = taskFormHandler;
    }

    @Override
    public void parseConfiguration(
            Element activityElement,
            DeploymentEntity deployment,
            ProcessDefinitionEntity processDefinition,
            BpmnParse bpmnParse) {
        // no-op, not directly invoked
    }

    /**
     * Resolves the validator declared in the BPMN element extension properties.
     *
     * @param element BPMN start event or user task declaring the validator
     */
    public void setElement(Element element) {
        String jsonFormsValidator = getJsonFormsValidator(element);
        validator = jsonFormsValidator == null ? null : toValidator(jsonFormsValidator);
    }

    private DelegateJsonFormsValidator toValidator(String configuration) {
        if (StringUtil.isExpression(configuration)) {
            // expression
            ExpressionManager expressionManager =
                    Context.getProcessEngineConfiguration().getExpressionManager();
            Expression validatorExpression = expressionManager.createExpression(configuration);
            return new DelegateJsonFormsValidator(validatorExpression);
        }
        // expecting fully qualified class name
        return new DelegateJsonFormsValidator(configuration);
    }

    @Override
    public void submitFormVariables(VariableMap properties, VariableScope variableScope) {
        boolean auditTask =
                hasValidator()
                        && variableScope instanceof TaskEntity
                        && submissionAudit.isEnabled();
        if (auditTask) submissionAudit.checkReservedVariable(properties);
        validate(properties, variableScope);
        var prepared = auditTask ? submissionAudit.prepare(properties) : null;
        VariableMap nativeProperties = prepared == null ? properties : prepared.processVariables();
        if (auditTask) submissionAudit.clearLocalVariables((TaskEntity) variableScope);
        if (startFormHandler != null) {
            startFormHandler.submitFormVariables(nativeProperties, variableScope);
        } else {
            taskFormHandler.submitFormVariables(nativeProperties, variableScope);
        }
        if (auditTask)
            submissionAudit.record(
                    (TaskEntity) variableScope, "submit-form", prepared.localVariables());
    }

    /**
     * Runs this form's validator against a submission, without submitting it.
     *
     * <p>Split out of {@link #submitFormVariables} so a completion that does not go through the
     * form service can still be held to the form's schema. {@code TaskService.complete} runs no
     * form handler at all - that is Camunda's design, not an oversight - so every schema in the
     * application was enforced only on the {@code FormService.submitTaskForm} path, and any caller
     * reaching for the more obvious {@code complete} silently skipped all of it. {@link
     * JsonFormsTaskService} closes that by calling this first.
     *
     * <p>A no-op when the task declares no {@code jsonFormsValidator} extension property, so a
     * process that never opted into JsonForms validation is unaffected.
     *
     * @param properties variables supplied by this submission, not accumulated process state
     * @param variableScope current task or execution scope
     */
    public void validate(VariableMap properties, VariableScope variableScope) {
        if (validator != null) {
            if (!validator.validate(properties, variableScope)) throw rejectedSubmission();
        }
    }

    /**
     * Applies the declared validator to a resolve/error/escalation payload.
     *
     * @param action task action discriminator used by the declared validator and audit metadata
     * @param properties variables supplied by this submission, not accumulated process state
     * @param scope current task or execution scope
     */
    public void validateAction(String action, VariableMap properties, VariableScope scope) {
        if (validator != null && !validator.validateAction(action, properties, scope))
            throw rejectedSubmission();
    }

    private JsonFormsValidatorException rejectedSubmission() {
        return new JsonFormsValidatorException(
                java.util.List.of(
                        new JsonFormsErrorObject(
                                "validation",
                                "",
                                null,
                                "The form validator rejected the submitted variables")));
    }

    /**
     * Whether this form has anything to validate against - see {@link #validate}.
     *
     * @return true when a whole-submission validator was declared
     */
    public boolean hasValidator() {
        return validator != null;
    }

    @Override
    public StartFormData createStartFormData(ProcessDefinitionEntity processDefinition) {
        StartFormData data = startFormHandler.createStartFormData(processDefinition);
        String formKey = data.getFormKey();
        if (formKey != null
                && formKey.startsWith(Utils.CAMUNDA_JSONFORMS_URL + "?")
                && data instanceof FormDataImpl) {

            formKey =
                    transformFormKey(formKey, deploymentName(processDefinition.getDeploymentId()));

            ((FormDataImpl) data).setFormKey(formKey);
        }
        return data;
    }

    @Override
    public TaskFormData createTaskForm(TaskEntity task) {
        TaskFormData data = taskFormHandler.createTaskForm(task);
        String formKey = data.getFormKey();
        if (formKey != null
                && formKey.startsWith(Utils.CAMUNDA_JSONFORMS_URL + "?")
                && data instanceof FormDataImpl) {
            formKey =
                    transformFormKey(
                            formKey, deploymentName(task.getProcessDefinition().getDeploymentId()));
            ((FormDataImpl) data).setFormKey(formKey);
        }
        return data;
    }

    /**
     * Rewrites a {@code ?deployment=} key to the {@code ?path=} one that serves the same form off
     * disk, when {@link Utils#CAMUNDA_JSONFORMS_LOAD_RESOURCES_FROM_PATH} says to.
     *
     * <p>The two parameters are alternatives, never both: the rewritten key carries {@code path}
     * alone, so everything downstream reads the form from the path and nothing falls back to a
     * deployment the developer is deliberately bypassing.
     *
     * <p>A key that already names a {@code path} is left as it is - authored that way in the BPMN,
     * it always resolves from the path - and so is one this cannot build a unique path for; see
     * {@link Utils#toPathLocation}.
     *
     * @param deploymentName the deployment holding the form, for a mount that asks for it with
     *     {@link Utils#CAMUNDA_FORM_KEY_PATH_DEPLOYMENT_PLACEHOLDER}
     * @param formKey JSON Forms embedded form key and its resource selector
     * @return original form key or its configured path-based equivalent
     */
    protected String transformFormKey(String formKey, String deploymentName) {
        String mount = System.getProperty(Utils.CAMUNDA_JSONFORMS_LOAD_RESOURCES_FROM_PATH);

        if (mount != null && mount.startsWith("/")) {

            int queryStart = formKey.indexOf("?");
            if (queryStart == -1 && queryStart < formKey.length() - 1) {
                return formKey;
            }

            Map<String, List<String>> parameters =
                    Utils.parseQueryString(formKey.substring(queryStart + 1));
            List<String> deployment = parameters.get(Utils.CAMUNDA_FORM_KEY_QUERY_PARAM_DEPLOYMENT);
            if (deployment == null || deployment.isEmpty()) {
                return formKey;
            }

            String fullPath = Utils.toPathLocation(mount, deploymentName, deployment.get(0));
            if (fullPath != null) {
                parameters.remove(Utils.CAMUNDA_FORM_KEY_QUERY_PARAM_DEPLOYMENT);
                parameters.put(
                        Utils.CAMUNDA_FORM_KEY_QUERY_PARAM_PATH,
                        Collections.singletonList(fullPath));

                formKey = formKey.substring(0, queryStart) + "?" + Utils.toQueryString(parameters);
            }
        }

        if (debugLogEnabled()) {
            formKey = formKey + "&debug=true";
        }

        return formKey;
    }

    /**
     * The name of a deployment - which for a process application is the process archive's name.
     * Null when it cannot be read, which leaves the form key alone rather than building a path that
     * could address another archive's form.
     *
     * @param deploymentId identifier of the deployment containing the form resources
     * @return deployment name, or null when no deployment can be resolved
     */
    protected String deploymentName(String deploymentId) {
        if (deploymentId == null) {
            return null;
        }

        CommandContext commandContext = Context.getCommandContext();
        if (commandContext == null) {
            return null;
        }

        DeploymentEntity deployment =
                commandContext.getDeploymentManager().findDeploymentById(deploymentId);
        return deployment == null ? null : deployment.getName();
    }

    /**
     * Reports whether the explicit JSON Forms console-logging system property is enabled.
     *
     * @return true when explicit console logging is enabled
     */
    protected boolean debugLogEnabled() {
        return Boolean.valueOf(
                System.getProperty(Utils.CAMUNDA_JSONFORMS_ENABLE_JS_CONSOLE_LOG, "false"));
    }

    /**
     * Reads the whole-submission validator expression or class name from the BPMN element.
     *
     * @param startEventEl BPMN element whose validator extension property is read
     * @return validator expression/class name, or null when no validator is declared
     */
    protected String getJsonFormsValidator(Element startEventEl) {
        // <bpmn2:extensionElements>
        Element extensionElements = startEventEl.element("extensionElements");
        if (extensionElements == null) {
            return null;
        }

        // <camunda:properties> in Camunda extensions namespace
        Element camundaProperties =
                extensionElements.elementNS(BpmnParse.CAMUNDA_BPMN_EXTENSIONS_NS, "properties");
        if (camundaProperties == null) {
            return null;
        }

        // Loop through <camunda:property>
        for (Element propertyEl :
                camundaProperties.elementsNS(BpmnParse.CAMUNDA_BPMN_EXTENSIONS_NS, "property")) {
            String nameAttr = propertyEl.attribute("name");
            if (JSON_FORMS_VALIDATOR_EXTENSION_PROPERTY.equals(nameAttr)) {
                return propertyEl.attribute("value");
            }
        }
        return null;
    }
}
