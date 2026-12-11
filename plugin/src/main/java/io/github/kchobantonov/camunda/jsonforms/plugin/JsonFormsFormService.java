package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.camunda.bpm.engine.impl.util.EnsureUtil.ensureNotNull;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.util.RawValue;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import org.camunda.bpm.engine.BadUserRequestException;
import org.camunda.bpm.engine.ProcessEngineException;
import org.camunda.bpm.engine.exception.DeploymentResourceNotFoundException;
import org.camunda.bpm.engine.exception.NotFoundException;
import org.camunda.bpm.engine.form.FormData;
import org.camunda.bpm.engine.form.StartFormData;
import org.camunda.bpm.engine.impl.GetDeployedTaskFormCmd;
import org.camunda.bpm.engine.impl.cfg.CommandChecker;
import org.camunda.bpm.engine.impl.cmd.GetDeployedStartFormCmd;
import org.camunda.bpm.engine.impl.cmd.GetDeploymentResourceCmd;
import org.camunda.bpm.engine.impl.cmd.GetStartFormCmd;
import org.camunda.bpm.engine.impl.cmd.GetStartFormVariablesCmd;
import org.camunda.bpm.engine.impl.cmd.GetTaskFormVariablesCmd;
import org.camunda.bpm.engine.impl.context.Context;
import org.camunda.bpm.engine.impl.interceptor.CommandContext;
import org.camunda.bpm.engine.impl.persistence.entity.DeploymentEntity;
import org.camunda.bpm.engine.impl.persistence.entity.ResourceEntity;
import org.camunda.bpm.engine.impl.persistence.entity.TaskEntity;
import org.camunda.bpm.engine.variable.VariableMap;
import org.springframework.util.Assert;

/**
 * JsonFormFormService restricts the access to process variables based on the attached json forms
 * schema.
 */
public class JsonFormsFormService extends org.camunda.bpm.engine.impl.FormServiceImpl {
    private static final ObjectMapper MAPPER =
            new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final JsonFormsPathResourceResolver resolver;

    /**
     * Creates the form service with the application-supplied path resource reader.
     *
     * @param resolver application resource reader used for path-based forms
     */
    public JsonFormsFormService(JsonFormsPathResourceResolver resolver) {
        Assert.notNull(resolver, "Path resolver shouldn't be null");
        this.resolver = resolver;
    }

    // TODO: other variable methods
    /*
     * @Override
     * public VariableResource getLocalVariables() {
     * return super.getLocalVariables();
     * }
     *
     * @Override
     * public VariableResource getVariables() {
     * return super.getVariables();
     * }
     *
     */

    @Override
    public VariableMap getTaskFormVariables(
            String taskId, Collection<String> formVariables, boolean deserializeObjectValues) {
        return commandExecutor.execute(
                new JsonFormsGetTaskFormVariablesCmd(
                        taskId, formVariables, deserializeObjectValues));
    }

    @Override
    public InputStream getDeployedStartForm(String processDefinitionId) {
        return commandExecutor.execute(new JsonFormsGetDeployedStartFormCmd(processDefinitionId));
    }

    @Override
    public InputStream getDeployedTaskForm(String taskId) {
        return commandExecutor.execute(new JsonFromsGetDeployedTaskFormCmd(taskId));
    }

    @Override
    public VariableMap getStartFormVariables(
            String processDefinitionId, Collection<String> names, boolean deserializeObjectValues) {
        return commandExecutor.execute(
                new GetStartFormVariablesCmd(processDefinitionId, names, deserializeObjectValues) {
                    @Override
                    public VariableMap execute(CommandContext context) {
                        VariableMap result =
                                super.execute(context); // retain the engine's read checks
                        StartFormData form =
                                context.runWithoutAuthorization(
                                        new GetStartFormCmd(processDefinitionId));
                        if (isJsonForm(form.getFormKey())) {
                            VariableMap selectors =
                                    names == null || names.isEmpty()
                                            ? result
                                            : new GetStartFormVariablesCmd(
                                                            processDefinitionId, null, false)
                                                    .execute(context);
                            scopeToSchema(
                                    result,
                                    getSchema(form.getFormKey(), form.getDeploymentId()),
                                    selectors);
                        }
                        return result;
                    }
                });
    }

    private static boolean isJsonForm(String key) {
        return key != null && key.startsWith(Utils.CAMUNDA_JSONFORMS_URL);
    }

    protected class JsonFormsGetTaskFormVariablesCmd extends GetTaskFormVariablesCmd {
        /**
         * Creates a task-variable read command with schema filtering and write-only redaction.
         *
         * @param taskId identifier of the task whose form is being accessed
         * @param variableNames requested variable names, or null to request all permitted variables
         * @param deserializeObjectValues whether native object values should be deserialized
         */
        public JsonFormsGetTaskFormVariablesCmd(
                String taskId, Collection<String> variableNames, boolean deserializeObjectValues) {
            super(taskId, variableNames, deserializeObjectValues);
        }

        @Override
        public VariableMap execute(CommandContext context) {
            VariableMap result = super.execute(context);
            TaskEntity task = context.getTaskManager().findTaskById(resourceId);
            task.initializeFormKey();
            if (isJsonForm(task.getFormKey())) {
                DeploymentEntity deployment =
                        context.getDeploymentManager()
                                .findDeploymentById(task.getProcessDefinition().getDeploymentId());
                VariableMap selectors = result;
                if (formVariableNames != null && !formVariableNames.isEmpty()) {
                    selectors =
                            new GetTaskFormVariablesCmd(resourceId, null, false).execute(context);
                    for (String name : result.keySet()) {
                        selectors.putValueTyped(name, result.getValueTyped(name));
                    }
                }
                scopeToSchema(
                        result, deployment == null ? null : getSchema(task, deployment), selectors);
            }
            return result;
        }
    }

    /**
     * A declared form never receives unfiltered variables when its schema is unavailable.
     *
     * @param result variable map to filter and redact in place
     * @param resource schema stream used to determine readable variables
     * @param selectors original variable values used when evaluating schema branches
     */
    protected void scopeToSchema(VariableMap result, InputStream resource, VariableMap selectors) {
        if (resource == null) {
            throw new BadUserRequestException(
                    "Cannot read the JSON form schema to filter variables");
        }
        try (resource) {
            JsonNode schema = MAPPER.readTree(resource);
            if (schema == null || !(schema.isObject() || schema.isBoolean())) {
                throw new BadUserRequestException(
                        "The JSON form schema must be an object or boolean");
            }
            JsonFormsReadFilter.filter(result, schema.toString(), selectors);
            JsonNode properties = schema.path("properties");
            // Iterate names only: an undeserialized ObjectValue must never be unwrapped here.
            result.keySet()
                    .removeIf(
                            name ->
                                    !properties.has(name)
                                            || properties
                                                    .path(name)
                                                    .path("writeOnly")
                                                    .asBoolean(false));
        } catch (IOException exception) {
            throw new BadUserRequestException(
                    "Cannot read the JSON form schema to filter variables", exception);
        }
    }

    protected class JsonFormsGetDeployedStartFormCmd extends GetDeployedStartFormCmd {
        /**
         * Creates a command resolving the JSON Forms bundle for a process definition.
         *
         * @param processDefinitionId identifier of the process definition whose start form is
         *     requested
         */
        public JsonFormsGetDeployedStartFormCmd(String processDefinitionId) {
            super(processDefinitionId);
        }

        @Override
        protected InputStream getResourceForFormKey(FormData formData, String formKey) {
            if (formKey.startsWith(Utils.CAMUNDA_JSONFORMS_URL)) {
                return getJsonFormsResource(formKey, formData.getDeploymentId(), commandContext);
            }
            return super.getResourceForFormKey(formData, formKey);
        }
    }

    protected class JsonFormsGetDeploymentResourceCmd extends GetDeploymentResourceCmd {
        /**
         * Creates a command reading a named resource from a deployment.
         *
         * @param deploymentId identifier of the deployment containing the form resources
         * @param resourceName resource name relative to its deployment or configured folder
         */
        public JsonFormsGetDeploymentResourceCmd(String deploymentId, String resourceName) {
            super(deploymentId, resourceName);
        }

        @Override
        public InputStream execute(CommandContext commandContext) {
            ensureNotNull("deploymentId", deploymentId);
            ensureNotNull("resourceName", resourceName);

            for (CommandChecker checker :
                    commandContext.getProcessEngineConfiguration().getCommandCheckers()) {
                checker.checkReadDeployment(deploymentId);
            }

            if (JsonFormsResources.isDefinition(resourceName)) {
                return bundle(
                        resourceName,
                        name -> {
                            ResourceEntity resource =
                                    commandContext
                                            .getResourceManager()
                                            .findResourceByDeploymentIdAndResourceName(
                                                    deploymentId, name);
                            return resource == null
                                    ? null
                                    : new ByteArrayInputStream(resource.getBytes());
                        },
                        "deployment '" + deploymentId + "'");
            }

            List<ResourceEntity> resources =
                    commandContext
                            .getResourceManager()
                            .findResourceByDeploymentIdAndResourceNames(
                                    deploymentId,
                                    resourceName + Utils.RESOURCE_SCHEMA_SUFFIX,
                                    resourceName + Utils.RESOURCE_UISCHEMA_SUFFIX,
                                    resourceName + Utils.RESOURCE_I18N_SUFFIX,
                                    resourceName + Utils.RESOURCE_UISCHEMAS_SUFFIX,
                                    resourceName + Utils.RESOURCE_UIDATA_SUFFIX);

            return bundle(
                    resourceName,
                    name ->
                            resources.stream()
                                    .filter(entity -> entity.getName().equals(name))
                                    .findFirst()
                                    .map(
                                            entity ->
                                                    (InputStream)
                                                            new ByteArrayInputStream(
                                                                    entity.getBytes()))
                                    .orElse(null),
                    "deployment '" + deploymentId + "'");
        }
    }

    protected class JsonFromsGetDeployedTaskFormCmd extends GetDeployedTaskFormCmd {
        /**
         * Creates a command resolving the JSON Forms bundle for a task.
         *
         * @param taskId identifier of the task whose form is being accessed
         */
        public JsonFromsGetDeployedTaskFormCmd(String taskId) {
            super(taskId);
        }

        @Override
        protected InputStream getResourceForFormKey(FormData formData, String formKey) {
            if (formKey.startsWith(Utils.CAMUNDA_JSONFORMS_URL)) {
                return getJsonFormsResource(formKey, formData.getDeploymentId(), commandContext);
            }

            return super.getResourceForFormKey(formData, formKey);
        }
    }

    /**
     * The form the key names, as the bundle of sibling resources the renderer expects, read from
     * wherever the key says.
     *
     * <p>{@code path} and {@code deployment} are alternatives rather than a preference order: a key
     * carries one or the other, and which one it carries is the whole statement of where the form
     * lives. A {@code path} key is either authored that way in the BPMN or was rewritten from a
     * {@code deployment} one by {@link JsonFormsFormHandler#transformFormKey} because the forms are
     * being served off disk - and in both cases the deployment is deliberately not the source, so
     * it is not consulted.
     *
     * <p>That second case is why this has to handle {@code path} at all: the rewrite happens in the
     * form data this command reads its key from, so a service that only understood {@code
     * deployment} refused the very key the plugin had just produced.
     *
     * @param formKey JSON Forms embedded form key and its resource selector
     * @param deploymentId identifier of the deployment containing the form resources
     * @param commandContext current engine command context
     * @return resolved form bundle stream
     * @throws BadUserRequestException if the form key has no valid resource selector
     */
    protected InputStream getJsonFormsResource(
            String formKey, String deploymentId, CommandContext commandContext) {
        String pathLocation = Utils.getPathLocation(formKey);
        if (pathLocation != null && pathLocation.startsWith("/")) {
            return getJsonFormsPathResource(pathLocation);
        }

        String location = Utils.getDeploymentLocation(formKey);
        if (location == null) {
            throw new BadUserRequestException(
                    "The form key '"
                            + formKey
                            + "' is missing deployment or path query parameter.");
        }
        return getJsonFormsDeploymentResource(deploymentId, location, commandContext);
    }

    /**
     * Reads a deployment resource within an already-authorized form command.
     *
     * @param deploymentId identifier of the deployment containing the form resources
     * @param resourceName resource name relative to its deployment or configured folder
     * @param commandContext current engine command context
     * @return resolved deployment form bundle stream
     * @throws NotFoundException if a required deployment resource is absent
     */
    protected InputStream getJsonFormsDeploymentResource(
            String deploymentId, String resourceName, CommandContext commandContext) {
        JsonFormsGetDeploymentResourceCmd getDeploymentResourceCmd =
                new JsonFormsGetDeploymentResourceCmd(deploymentId, resourceName);
        try {
            return commandContext.runWithoutAuthorization(getDeploymentResourceCmd);
        } catch (DeploymentResourceNotFoundException e) {
            throw new NotFoundException(
                    "The form with the resource name '"
                            + resourceName
                            + "' cannot be found in deployment with id "
                            + deploymentId,
                    e);
        }
    }

    /**
     * The same bundle, assembled from the resources the path resolver hands back.
     *
     * @param pathLocation absolute path selected by the form key
     * @return resolved path-based form bundle stream
     * @throws NotFoundException if a required path resource is absent
     */
    protected InputStream getJsonFormsPathResource(String pathLocation) {
        Assert.notNull(resolver, "Resolver not setup correctly");
        try {
            return bundle(pathLocation, resolver::resolve, "path '" + pathLocation + "'");
        } catch (DeploymentResourceNotFoundException e) {
            throw new NotFoundException(
                    "The form with the path '" + pathLocation + "' cannot be found", e);
        }
    }

    /**
     * The sibling resources of one form as a single JSON object keyed by resource name - what
     * {@code loadResourcesFromDeployedForm} in {@code @chobantonov/camunda-jsonforms} reads.
     *
     * <p>The schema and the layout are required, because nothing can be rendered without them;
     * {@code i18n}, {@code uischemas} and {@code uidata} are optional and simply left out when
     * absent.
     *
     * @param location the form's location, which the resource names are suffixes of
     * @param lookup opens one resource by name, returning null when it does not exist
     * @param source where the resources are being read from, for the not-found message
     * @return resolved JSON Forms model stream
     */
    protected InputStream bundle(
            String location, Function<String, InputStream> lookup, String source) {
        if (JsonFormsResources.isDefinition(location)) {
            return new ByteArrayInputStream(
                    JsonFormsResources.resolve(location, lookup)
                            .toString()
                            .getBytes(StandardCharsets.UTF_8));
        }
        String schemaResourcePath = location + Utils.RESOURCE_SCHEMA_SUFFIX;
        String uischemaResourcePath = location + Utils.RESOURCE_UISCHEMA_SUFFIX;
        String i18nResourcePath = location + Utils.RESOURCE_I18N_SUFFIX;
        String uischemasResourcePath = location + Utils.RESOURCE_UISCHEMAS_SUFFIX;
        String uidataResourcePath = location + Utils.RESOURCE_UIDATA_SUFFIX;

        String schema = read(lookup, schemaResourcePath);
        String uischema = read(lookup, uischemaResourcePath);

        ensureNotNull(
                DeploymentResourceNotFoundException.class,
                "no resource found with name '" + schemaResourcePath + "' in " + source,
                "resource",
                schema);
        ensureNotNull(
                DeploymentResourceNotFoundException.class,
                "no resource found with name '" + uischemaResourcePath + "' in " + source,
                "resource",
                uischema);

        ObjectNode result = MAPPER.createObjectNode();
        result.putRawValue(schemaResourcePath, new RawValue(schema));

        appendIfPresent(result, uischemaResourcePath, uischema);
        appendIfPresent(result, i18nResourcePath, read(lookup, i18nResourcePath));
        appendIfPresent(result, uischemasResourcePath, read(lookup, uischemasResourcePath));
        appendIfPresent(result, uidataResourcePath, read(lookup, uidataResourcePath));

        return new ByteArrayInputStream(result.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void appendIfPresent(ObjectNode result, String resourcePath, String content) {
        if (content != null) {
            result.putRawValue(resourcePath, new RawValue(content));
        }
    }

    /**
     * One valid JSON resource, null only when absent; an unreadable or invalid part fails the
     * bundle.
     */
    private static String read(Function<String, InputStream> lookup, String resourceName) {
        try (InputStream resource = lookup.apply(resourceName)) {
            if (resource == null) return null;
            String text = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
            if (text.startsWith("\uFEFF")) text = text.substring(1);
            JsonNode document = MAPPER.readTree(text);
            if (document == null || document.isMissingNode()) {
                throw new ProcessEngineException("Empty JSON form resource: " + resourceName);
            }
            return text;
        } catch (IOException e) {
            throw new ProcessEngineException("Cannot read JSON form resource: " + resourceName, e);
        }
    }

    /**
     * Resolves the submission schema from the form key and its deployment or path source.
     *
     * @param task task whose form or audit variables are being accessed
     * @param deploymentEntity deployment containing the task form resources
     * @return schema stream, or null when the selected schema is unavailable
     */
    protected InputStream getSchema(TaskEntity task, DeploymentEntity deploymentEntity) {
        return getSchema(task.getFormKey(), deploymentEntity.getId());
    }

    /**
     * Resolves the submission schema from the form key and its deployment or path source.
     *
     * @param formKey JSON Forms embedded form key and its resource selector
     * @param deploymentId identifier of the deployment containing the form resources
     * @return schema stream, or null when the selected schema is unavailable
     */
    protected InputStream getSchema(String formKey, String deploymentId) {
        String path = Utils.getPathLocation(formKey);
        String location = path != null ? path : Utils.getDeploymentLocation(formKey);
        if (location == null) return null;
        Function<String, InputStream> open =
                path != null
                        ? resolver::resolve
                        : name -> {
                            ResourceEntity resource =
                                    Context.getCommandContext()
                                            .getResourceManager()
                                            .findResourceByDeploymentIdAndResourceName(
                                                    deploymentId, name);
                            return resource == null
                                    ? null
                                    : new ByteArrayInputStream(resource.getBytes());
                        };
        if (JsonFormsResources.isDefinition(location)) {
            JsonNode schema = JsonFormsResources.resolve(location, open).get("schema");
            return schema == null
                    ? null
                    : new ByteArrayInputStream(schema.toString().getBytes(StandardCharsets.UTF_8));
        }
        return open.apply(location + Utils.RESOURCE_SCHEMA_SUFFIX);
    }
}
