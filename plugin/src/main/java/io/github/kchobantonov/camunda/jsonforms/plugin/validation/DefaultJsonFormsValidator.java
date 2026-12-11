package io.github.kchobantonov.camunda.jsonforms.plugin.validation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsErrorObject;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsPathResourceResolver;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsResources;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsValidatorException;
import io.github.kchobantonov.camunda.jsonforms.plugin.Utils;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.camunda.bpm.engine.ProcessEngineException;
import org.camunda.bpm.engine.delegate.VariableScope;
import org.camunda.bpm.engine.impl.context.Context;
import org.camunda.bpm.engine.impl.persistence.entity.ExecutionEntity;
import org.camunda.bpm.engine.impl.persistence.entity.ResourceEntity;
import org.camunda.bpm.engine.impl.persistence.entity.TaskEntity;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.camunda.bpm.engine.variable.value.ObjectValue;
import org.camunda.bpm.engine.variable.value.TypedValue;
import org.camunda.bpm.model.bpmn.instance.FlowElement;
import org.camunda.bpm.model.bpmn.instance.StartEvent;
import org.camunda.spin.json.SpinJsonNode;
import org.camunda.spin.plugin.variable.value.JsonValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.util.Assert;

/**
 * Validates submission variables against the selected JSON Schema using write-context access rules.
 */
public class DefaultJsonFormsValidator implements JsonFormsValidator {
    private static final ObjectMapper MAPPER =
            new ObjectMapper()
                    .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private static final Logger LOG = LoggerFactory.getLogger(DefaultJsonFormsValidator.class);
    private final JsonFormsPathResourceResolver resolver;
    private final boolean requireSchema;

    private final Map<String, LoadedSchema> schemaCache =
            Collections.synchronizedMap(
                    new LinkedHashMap<String, LoadedSchema>(16, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(
                                Map.Entry<String, LoadedSchema> eldest) {
                            return size() > 512;
                        }
                    });

    private record LoadedSchema(JsonNode json, Schema schema) {}

    /**
     * Return null for custom schema sources that can change without a deployment.
     *
     * @param formKey JSON Forms embedded form key and its resource selector
     * @param deploymentId identifier of the deployment containing the form resources
     * @return deployment-scoped cache key, or null for uncached path resources
     */
    protected String schemaCacheKey(String formKey, String deploymentId) {
        String location = Utils.getDeploymentLocation(formKey);
        return location == null || deploymentId == null ? null : deploymentId + '\n' + location;
    }

    private LoadedSchema loadSchema(String formKey, String deploymentId) {
        String key = schemaCacheKey(formKey, deploymentId);
        LoadedSchema cached = key == null ? null : schemaCache.get(key);
        if (cached != null) return cached;
        InputStream resource = getSchema(formKey, deploymentId);
        if (resource == null) return null;
        try (resource) {
            JsonNode json = MAPPER.readTree(resource);
            if (json == null || json.isMissingNode()) {
                throw new IllegalArgumentException("Empty JSON form schema");
            }
            Schema schema = JsonFormsSchemaValidation.registry().getSchema(json);
            schema.initializeValidators();
            LoadedSchema loaded = new LoadedSchema(json, schema);
            if (key != null) schemaCache.put(key, loaded);
            return loaded;
        } catch (IOException exception) {
            throw new IllegalArgumentException("Invalid JSON form schema", exception);
        }
    }

    /**
     * Creates a schema validator using the path resolver and missing-schema policy.
     *
     * @param resolver application resource reader used for path-based forms
     */
    public DefaultJsonFormsValidator(JsonFormsPathResourceResolver resolver) {
        this(resolver, false);
    }

    /**
     * Creates a schema validator using the path resolver and missing-schema policy.
     *
     * @param resolver application resource reader used for path-based forms
     * @param requireSchema whether a missing submission schema is a server configuration error
     */
    public DefaultJsonFormsValidator(
            JsonFormsPathResourceResolver resolver, boolean requireSchema) {
        this.resolver = resolver;
        this.requireSchema = requireSchema;
    }

    @Override
    public boolean validate(Map<String, Object> submittedValues, VariableScope variableScope) {
        String formKey = getFormKey(variableScope);
        if (formKey != null && formKey.startsWith(Utils.CAMUNDA_JSONFORMS_URL)) {
            String deploymentId = getDeploymentId(variableScope);

            LoadedSchema loaded = loadSchema(formKey, deploymentId);
            if (loaded == null) {
                if (requireSchema)
                    throw new org.camunda.bpm.engine.ProcessEngineException(
                            "Missing required schema for JSON form " + formKey);
                // Deliberately still a pass - refusing here would take down every form whose
                // schema has not been deployed yet, which is not this class's call to make. But
                // it is silent, and silence is the failure mode that matters: a schema resource
                // that was renamed, or left out of a deployment, disables every rule the form
                // declares - readOnly, const, additionalProperties, the lot - with nothing
                // anywhere to say so. One line is the difference between a misconfiguration
                // someone finds and one that holds until it is exploited.
                LOG.warn(
                        "no schema resource for form key {} in deployment {} - the submission "
                                + "was NOT validated",
                        formKey,
                        deploymentId);
            }
            if (loaded != null) {
                Set<String> cleared = new HashSet<>();
                ObjectNode object = MAPPER.createObjectNode();
                VariableMap variables = Variables.fromMap(submittedValues);
                for (String name : variables.keySet()) {
                    Object value = validationValue(variables.getValueTyped(name), name);
                    JsonNode property = loaded.json.path("properties").path(name);
                    if (value instanceof InputStream) {
                        if (!declares(property, loaded.json, "format", "binary", new HashSet<>())) {
                            throw new JsonFormsValidatorException(
                                    List.of(
                                            new JsonFormsErrorObject(
                                                    "type",
                                                    "/"
                                                            + name.replace("~", "~0")
                                                                    .replace("/", "~1"),
                                                    null,
                                                    "File variables require a binary schema")));
                        }
                        // Validate presence and schema structure without consuming the stored
                        // stream.
                        // This placeholder does not validate the file's content or size.
                        object.put(name, "");
                    } else if (value != null) {
                        object.set(name, (JsonNode) value);
                    } else if (declares(property, loaded.json, "type", "null", new HashSet<>())
                            || declares(property, loaded.json, "enum", null, new HashSet<>())
                            || declares(property, loaded.json, "const", null, new HashSet<>())) {
                        object.putNull(name);
                    } else {
                        cleared.add(name);
                    }
                }

                // Networknt flags name the forbidden annotation: writes forbid readOnly.
                List<Error> errors =
                        new ArrayList<>(
                                loaded.schema.validate(
                                        object,
                                        context ->
                                                context.executionConfig(
                                                        config ->
                                                                config.readOnly(true)
                                                                        .writeOnly(false)
                                                                        .locale(locale()))));
                if (!cleared.isEmpty()) {
                    // Clearing an optional editable field retains the legacy absence semantics,
                    // but an explicitly submitted key must still pass access/name restrictions.
                    ObjectNode explicit = object.deepCopy();
                    cleared.forEach(explicit::putNull);
                    loaded
                            .schema
                            .validate(
                                    explicit,
                                    context ->
                                            context.executionConfig(
                                                    config ->
                                                            config.readOnly(true)
                                                                    .writeOnly(false)
                                                                    .locale(locale())))
                            .stream()
                            .filter(
                                    error ->
                                            Set.of(
                                                            "readOnly",
                                                            "additionalProperties",
                                                            "unevaluatedProperties",
                                                            "propertyNames")
                                                    .contains(error.getKeyword()))
                            .forEach(errors::add);
                }
                if (!errors.isEmpty()) {
                    throw new JsonFormsValidatorException(
                            toJsonFormsErrorObjects(errors).stream().distinct().toList());
                }
                additionalValidations(loaded.schema, object);
            }
        }

        return true;
    }

    /**
     * Selects the request locale, defaulting to English when no locale context is available.
     *
     * @return request locale or the English fallback
     */
    protected Locale locale() {
        var context = LocaleContextHolder.getLocaleContext();
        return context == null || context.getLocale() == null
                ? Locale.ENGLISH
                : context.getLocale();
    }

    /** Detect explicit declarations; full validation still enforces intersecting constraints. */
    private boolean declares(
            JsonNode node, JsonNode root, String keyword, String value, Set<String> refs) {
        JsonNode declaration = node.path(keyword);
        if (matches(declaration, value)) return true;
        if (declaration.isArray()) {
            for (JsonNode entry : declaration) {
                if (matches(entry, value)) return true;
            }
        }
        String ref = node.path("$ref").asText("");
        if (ref.startsWith("#/") && refs.add(ref)) {
            try {
                if (declares(
                        root.at(java.net.URI.create(ref).getFragment()),
                        root,
                        keyword,
                        value,
                        refs)) return true;
            } finally {
                refs.remove(ref);
            }
        }
        for (String combinator : List.of("oneOf", "anyOf", "allOf")) {
            for (JsonNode branch : node.path(combinator)) {
                if (declares(branch, root, keyword, value, refs)) return true;
            }
        }
        return false;
    }

    private boolean matches(JsonNode node, String value) {
        return value == null ? node.isNull() : node.isTextual() && value.equals(node.textValue());
    }

    /** Validate serialized JSON without loading application classes from the engine. */
    private Object validationValue(TypedValue typed, String name) {
        if (typed instanceof ObjectValue) {
            ObjectValue object = (ObjectValue) typed;
            if ("application/json".equals(object.getSerializationDataFormat())) {
                String serialized = object.getValueSerialized();
                if (serialized != null) return parseSerializedJson(serialized, name);
                if (!object.isDeserialized()) return null;
            } else if (!object.isDeserialized()) {
                throw new JsonFormsValidatorException(
                        List.of(
                                new JsonFormsErrorObject(
                                        "type",
                                        "/" + name.replace("~", "~0").replace("/", "~1"),
                                        null,
                                        "Object variables must use application/json serialization")));
            }
        }
        if (typed instanceof JsonValue) {
            String serialized = ((JsonValue) typed).getValueSerialized();
            return serialized == null ? null : parseSerializedJson(serialized, name);
        }
        Object value = typed.getValue();
        if (value instanceof SpinJsonNode) return parseSerializedJson(value.toString(), name);
        return value == null || value instanceof InputStream ? value : MAPPER.valueToTree(value);
    }

    private Object parseSerializedJson(String serialized, String name) {
        try {
            JsonNode value = MAPPER.readTree(serialized);
            if (value == null || value.isMissingNode())
                throw new IllegalArgumentException("Empty JSON content");
            return value;
        } catch (IOException | IllegalArgumentException exception) {
            throw new JsonFormsValidatorException(
                    List.of(
                            new JsonFormsErrorObject(
                                    "type",
                                    "/" + name.replace("~", "~0").replace("/", "~1"),
                                    null,
                                    "Variable must contain serialized JSON")),
                    "Invalid serialized JSON variable",
                    exception);
        }
    }

    /**
     * Networknt reports actionable errors with JSON Pointer instance locations.
     *
     * @param errors structured validation failures to expose to the caller
     * @return renderer-compatible validation failures
     */
    protected List<JsonFormsErrorObject> toJsonFormsErrorObjects(List<Error> errors) {
        List<JsonFormsErrorObject> result = new ArrayList<>();
        for (Error error : errors) {
            String message = error.getMessage();
            if (message == null || message.isBlank()) {
                message = "does not satisfy \"" + error.getKeyword() + "\"";
            }
            JsonFormsErrorObject converted =
                    new JsonFormsErrorObject(
                            error.getKeyword(),
                            error.getInstanceLocation() == null
                                    ? ""
                                    : error.getInstanceLocation().toString(),
                            error.getSchemaLocation() == null
                                    ? null
                                    : error.getSchemaLocation().getFragment() == null
                                            ? error.getSchemaLocation().toString()
                                            : "#" + error.getSchemaLocation().getFragment(),
                            message);
            Map<String, Object> params = new LinkedHashMap<>();
            if (error.getProperty() != null) {
                if ("required".equals(error.getKeyword()))
                    params.put("missingProperty", error.getProperty());
                if ("additionalProperties".equals(error.getKeyword())) {
                    params.put("additionalProperty", error.getProperty());
                }
            }
            converted.setParams(params);
            result.add(converted);
        }
        return result;
    }

    /**
     * The compiled schema may be cached and must not be modified by the hook.
     *
     * @param schema compiled schema for the resolved form
     * @param object submitted variables converted to a JSON object
     */
    protected void additionalValidations(Schema schema, ObjectNode object)
            throws JsonFormsValidatorException {}

    /**
     * Resolves the deployment associated with the current task or execution.
     *
     * @param variableScope current task or execution scope
     * @return deployment identifier for the current task or execution
     * @throws ProcessEngineException if the scope is not a supported task or execution
     */
    protected String getDeploymentId(VariableScope variableScope) {
        if (variableScope instanceof TaskEntity) {
            return ((TaskEntity) variableScope).getProcessDefinition().getDeploymentId();
        }

        if (variableScope instanceof ExecutionEntity) {
            return ((ExecutionEntity) variableScope).getProcessDefinition().getDeploymentId();
        }
        throw new ProcessEngineException("Could not get deployment id");
    }

    /**
     * Obtains the configured start/task form key from the current variable scope.
     *
     * @param variableScope current task or execution scope
     * @return start/task form key associated with the scope
     * @throws IllegalStateException if the scope is neither a task nor a start-event execution
     */
    protected String getFormKey(VariableScope variableScope) {
        if (variableScope instanceof TaskEntity) {
            ((TaskEntity) variableScope).initializeFormKey();
            return ((TaskEntity) variableScope).getFormKey();
        }

        if (variableScope instanceof ExecutionEntity) {
            FlowElement element = ((ExecutionEntity) variableScope).getBpmnModelElementInstance();
            if (element instanceof StartEvent) {
                return ((StartEvent) element).getCamundaFormKey();
            }
        }

        throw new IllegalStateException("Did not receive a expected variable scope.");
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
        java.util.function.Function<String, InputStream> open =
                path != null
                        ? name -> {
                            Assert.notNull(resolver, "Resolver not setup correctly");
                            return resolver.resolve(name);
                        }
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
