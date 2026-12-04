package com.github.kchobantonov.camunda.jsonforms.plugin.validation;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.camunda.bpm.engine.delegate.VariableScope;
import org.camunda.bpm.engine.variable.Variables;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.value.TypedValue;
import org.camunda.bpm.engine.variable.value.ObjectValue;
import org.camunda.spin.plugin.variable.value.JsonValue;
import org.camunda.bpm.engine.impl.context.Context;
import org.camunda.bpm.engine.impl.form.validator.FormFieldConfigurationException;
import org.camunda.bpm.engine.impl.form.validator.FormFieldValidator;
import org.camunda.bpm.engine.impl.form.validator.FormFieldValidatorContext;
import org.camunda.bpm.engine.impl.persistence.entity.ExecutionEntity;
import org.camunda.bpm.engine.impl.persistence.entity.ResourceEntity;
import org.camunda.bpm.engine.impl.persistence.entity.TaskEntity;
import org.camunda.bpm.model.bpmn.instance.FlowElement;
import org.camunda.bpm.model.bpmn.instance.StartEvent;
import org.camunda.spin.json.SpinJsonNode;
import org.springframework.util.Assert;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsErrorObject;
import com.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsPathResourceResolver;
import com.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsValidatorException;
import com.github.kchobantonov.camunda.jsonforms.plugin.Utils;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

public class DefaultJsonFormsValidator implements JsonFormsValidator, FormFieldValidator {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private static final Logger LOG = LoggerFactory.getLogger(DefaultJsonFormsValidator.class);
    private JsonFormsPathResourceResolver resolver;

    public DefaultJsonFormsValidator(JsonFormsPathResourceResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public boolean validate(Object submittedValue, FormFieldValidatorContext validatorContext) {
        Map<String, Object> submittedValues = validatorContext.getSubmittedValues();
        return validate(submittedValues, validatorContext.getVariableScope());
    }

    @Override
    public boolean validate(Map<String, Object> submittedValues, VariableScope variableScope) {

        String formKey = getFormKey(variableScope);
        if (formKey != null && formKey.startsWith(Utils.CAMUNDA_JSONFORMS_URL)) {
            String deploymentId = getDeploymentId(variableScope);

            InputStream resource = getSchema(formKey, deploymentId);
            if (resource == null) {
                // Deliberately still a pass - refusing here would take down every form whose
                // schema has not been deployed yet, which is not this class's call to make. But
                // it is silent, and silence is the failure mode that matters: a schema resource
                // that was renamed, or left out of a deployment, disables every rule the form
                // declares - readOnly, const, additionalProperties, the lot - with nothing
                // anywhere to say so. One line is the difference between a misconfiguration
                // someone finds and one that holds until it is exploited.
                LOG.warn("no schema resource for form key {} in deployment {} - the submission "
                        + "was NOT validated", formKey, deploymentId);
            }
            if (resource != null) {
                try (resource) {
                    JsonNode jsonSchema = MAPPER.readTree(resource);
                    ObjectNode object = MAPPER.createObjectNode();
                    VariableMap variables = Variables.fromMap(submittedValues);
                    for (String name : variables.keySet()) {
                        TypedValue typed = variables.getValueTyped(name);
                        Object value = validationValue(typed, name);
                        if (value instanceof InputStream) {
                            JsonNode property = jsonSchema.path("properties").path(name);
                            if (property instanceof ObjectNode propertyObject
                                    && "string".equals(property.path("type").asText())
                                    && "binary".equals(property.path("format").asText())) {
                                propertyObject.remove("type");
                            }
                            object.put(name, value.toString());
                        } else if (value != null) {
                            // A submitted Java null remains absent, matching the existing contract.
                            object.set(name, (JsonNode) value);
                        }
                    }

                    Schema schema = JsonFormsSchemaValidation.registry().getSchema(jsonSchema);
                    // Networknt flags name the forbidden annotation: writes forbid readOnly.
                    List<Error> errors = schema.validate(object,
                            context -> context.executionConfig(config -> config.readOnly(true).writeOnly(false)));
                    if (!errors.isEmpty()) {
                        throw new JsonFormsValidatorException(toJsonFormsErrorObjects(errors));
                    }
                    additionalValidations(schema, object);
                    return true;
                } catch (IOException exception) {
                    throw new IllegalArgumentException("Invalid JSON form schema", exception);
                }
            }
        }

        return true;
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
                throw new JsonFormsValidatorException(List.of(new JsonFormsErrorObject(
                        "type", "/" + name.replace("~", "~0").replace("/", "~1"), null,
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
            if (value == null || value.isMissingNode()) throw new IllegalArgumentException("Empty JSON content");
            return value;
        } catch (IOException | IllegalArgumentException exception) {
            throw new JsonFormsValidatorException(List.of(new JsonFormsErrorObject(
                    "type", "/" + name.replace("~", "~0").replace("/", "~1"), null,
                    "Variable must contain serialized JSON")), "Invalid serialized JSON variable", exception);
        }
    }

    /** Networknt reports actionable errors with JSON Pointer instance locations. */
    protected List<JsonFormsErrorObject> toJsonFormsErrorObjects(List<Error> errors) {
        List<JsonFormsErrorObject> result = new ArrayList<>();
        for (Error error : errors) {
            String message = error.getMessage();
            if (message == null || message.isBlank()) {
                message = "does not satisfy \"" + error.getKeyword() + "\"";
            }
            result.add(new JsonFormsErrorObject(error.getKeyword(), error.getInstanceLocation().toString(),
                    error.getSchemaLocation().toString(), message));
        }
        return result;
    }

    protected void additionalValidations(Schema schema, ObjectNode object)
            throws JsonFormsValidatorException {

    }

    protected String getDeploymentId(VariableScope variableScope) {
        if (variableScope instanceof TaskEntity) {
            return ((TaskEntity) variableScope)
                    .getProcessDefinition()
                    .getDeploymentId();
        }

        if (variableScope instanceof ExecutionEntity) {
            return ((ExecutionEntity) variableScope)
                    .getProcessDefinition()
                    .getDeploymentId();
        }
        throw new FormFieldConfigurationException("Could not get deployment id");
    }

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

        throw new IllegalStateException(
                "Did not receive a expected variable scope.");
    }

    protected InputStream getSchema(String formKey, String deploymentId) {
        String deploymentLocation = Utils.getDeploymentLocation(formKey);
        if (deploymentLocation != null) {
            ResourceEntity schema = Context.getCommandContext()
                    .getDeploymentManager()
                    .findDeploymentById(deploymentId)
                    .getResource(deploymentLocation + Utils.RESOURCE_SCHEMA_SUFFIX);

            if (schema != null) {
                return new ByteArrayInputStream(schema.getBytes());
            }
        }

        String pathLocation = Utils.getPathLocation(formKey);
        if (pathLocation != null && pathLocation.startsWith("/")) {
            Assert.notNull(resolver, "Resolver not setup correctly");
            // the resolver takes a resource name, so the suffix has to be on it: asking for the
            // bare location finds nothing, and validate() then passes every submission
            return resolver.resolve(pathLocation + Utils.RESOURCE_SCHEMA_SUFFIX);
        }

        return null;
    }
}
