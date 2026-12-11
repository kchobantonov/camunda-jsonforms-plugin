package io.github.kchobantonov.camunda.jsonforms.plugin;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.ExecutionContext;
import com.networknt.schema.OutputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaContext;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.dialect.Dialect;
import com.networknt.schema.dialect.Dialects;
import com.networknt.schema.keyword.AbstractKeywordValidator;
import com.networknt.schema.keyword.Keyword;
import com.networknt.schema.keyword.KeywordValidator;
import com.networknt.schema.keyword.NonValidationKeyword;
import com.networknt.schema.path.NodePath;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.camunda.bpm.engine.BadUserRequestException;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.camunda.bpm.engine.variable.impl.value.ObjectValueImpl;
import org.camunda.bpm.engine.variable.value.FileValue;
import org.camunda.bpm.engine.variable.value.ObjectValue;
import org.camunda.bpm.engine.variable.value.TypedValue;
import org.camunda.spin.Spin;
import org.camunda.spin.json.SpinJsonNode;
import org.camunda.spin.plugin.variable.value.JsonValue;
import org.camunda.spin.plugin.variable.value.impl.JsonValueImpl;

/** Creates redacted response values; never edits engine-owned values or their serialized data. */
final class JsonFormsReadFilter {
    private static final ObjectMapper MAPPER =
            new ObjectMapper()
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private static final SchemaRegistry REGISTRY =
            SchemaRegistry.withDialects(
                    List.of(
                            dialect(Dialects.getDraft7()),
                            dialect(Dialects.getDraft6()),
                            dialect(Dialects.getDraft4()),
                            dialect(Dialects.getDraft201909()),
                            dialect(Dialects.getDraft202012())));

    private static Dialect dialect(Dialect base) {
        return Dialect.builder(base)
                .keyword(new NonValidationKeyword("readOnly"))
                .keyword(
                        new Keyword() {
                            @Override
                            public String getValue() {
                                return "writeOnly";
                            }

                            @Override
                            public KeywordValidator newValidator(
                                    SchemaLocation location,
                                    JsonNode node,
                                    Schema parent,
                                    SchemaContext context) {
                                return new AbstractKeywordValidator(this, node, location) {
                                    @Override
                                    public void validate(
                                            ExecutionContext execution,
                                            JsonNode value,
                                            JsonNode root,
                                            NodePath path) {
                                        if (node.isBoolean() && node.booleanValue()) {
                                            putAnnotation(
                                                    execution,
                                                    annotation ->
                                                            annotation
                                                                    .instanceLocation(path)
                                                                    .value(true));
                                        }
                                    }
                                };
                            }
                        })
                .build();
    }

    static void filter(VariableMap variables, String schemaJson) {
        filter(variables, schemaJson, variables);
    }

    static void filter(VariableMap variables, String schemaJson, VariableMap contextVariables) {
        try {
            ObjectNode data = MAPPER.createObjectNode();
            for (String name : new ArrayList<>(contextVariables.keySet())) {
                TypedValue value = contextVariables.getValueTyped(name);
                if (value instanceof ObjectValue object
                        && !"application/json".equals(object.getSerializationDataFormat())) {
                    // Opaque serialized objects cannot be inspected safely for nested secrets.
                    variables.keySet().remove(name);
                } else {
                    data.set(name, json(value));
                }
            }
            Schema schema = REGISTRY.getSchema(schemaJson);
            // Keep annotations even from invalid data/alternative branches. A type error or
            // a second matching alternative must not turn a secret into a readable value.
            OutputFormat<Set<String>> paths =
                    (ignored, execution, context) -> {
                        Set<String> hidden = new HashSet<>();
                        execution
                                .getAnnotations()
                                .asMap()
                                .forEach(
                                        (path, annotations) -> {
                                            if (annotations.stream()
                                                    .anyMatch(
                                                            a ->
                                                                    "writeOnly"
                                                                            .equals(
                                                                                    a
                                                                                            .getKeyword()))) {
                                                hidden.add(path.toString());
                                            }
                                        });
                        return hidden;
                    };
            // Observe annotations without asserting read/write restrictions: assertions would
            // change which if/then/else or anyOf branches match. Evaluate against full data first.
            Set<String> hidden =
                    schema.validate(
                            data,
                            paths,
                            execution ->
                                    execution.executionConfig(
                                            config ->
                                                    config.annotationCollectionEnabled(true)
                                                            .annotationCollectionFilter(
                                                                    "writeOnly"::equals)
                                                            .failFast(false)));
            ObjectNode redacted = data.deepCopy();
            prune(redacted, "", hidden);
            for (String name : new ArrayList<>(variables.keySet())) {
                if (hidden.contains("") || !redacted.has(name)) {
                    variables.keySet().remove(name);
                } else if (!data.get(name).equals(redacted.get(name))) {
                    variables.putValueTyped(
                            name, copy(variables.getValueTyped(name), redacted.get(name)));
                }
            }
        } catch (IOException | IllegalArgumentException exception) {
            throw new BadUserRequestException(
                    "Cannot safely filter JSON form variables", exception);
        }
    }

    private static JsonNode json(TypedValue value) throws IOException {
        if (value instanceof JsonValue json) {
            if (json.getValueSerialized() != null)
                return MAPPER.readTree(json.getValueSerialized());
            return json.isDeserialized() && json.getValue() != null
                    ? MAPPER.readTree(json.getValue().toString())
                    : MAPPER.nullNode();
        }
        if (value instanceof ObjectValue object) {
            if (object.getValueSerialized() != null)
                return MAPPER.readTree(object.getValueSerialized());
            return object.isDeserialized()
                    ? MAPPER.valueToTree(object.getValue())
                    : MAPPER.nullNode();
        }
        if (value instanceof FileValue || value.getValue() instanceof byte[])
            return MAPPER.nullNode();
        if (value.getValue() instanceof SpinJsonNode spin) return MAPPER.readTree(spin.toString());
        return MAPPER.valueToTree(value.getValue());
    }

    private static TypedValue copy(TypedValue original, JsonNode filtered) {
        String serialized = filtered.toString();
        if (original instanceof JsonValue json) {
            return new JsonValueImpl(
                    json.isDeserialized() ? Spin.JSON(serialized) : null,
                    serialized,
                    json.getSerializationDataFormat(),
                    json.isDeserialized(),
                    json.isTransient());
        }
        if (original instanceof ObjectValue object) {
            // Expose JSON-shaped maps/lists instead of populating application classes, whose
            // serializers could recreate fields that have just been removed.
            ObjectValueImpl copy =
                    new ObjectValueImpl(
                            object.isDeserialized()
                                    ? MAPPER.convertValue(filtered, Object.class)
                                    : null,
                            serialized,
                            object.getSerializationDataFormat(),
                            object.getObjectTypeName(),
                            object.isDeserialized());
            copy.setTransient(object.isTransient());
            return copy;
        }
        return Variables.untypedValue(
                MAPPER.convertValue(filtered, Object.class), original.isTransient());
    }

    private static void prune(JsonNode value, String path, Set<String> hidden) {
        if (value instanceof ObjectNode object) {
            for (Iterator<Map.Entry<String, JsonNode>> entries = object.fields();
                    entries.hasNext(); ) {
                Map.Entry<String, JsonNode> entry = entries.next();
                String child = path + "/" + entry.getKey().replace("~", "~0").replace("/", "~1");
                if (hidden.contains(child)) entries.remove();
                else prune(entry.getValue(), child, hidden);
            }
        } else if (value instanceof ArrayNode array) {
            // Walk original indices before removing anything, so multiple hidden items cannot
            // shift another secret into an index that has already been visited.
            for (int index = array.size() - 1; index >= 0; index--) {
                String child = path + "/" + index;
                if (hidden.contains(child)) array.remove(index);
                else prune(array.get(index), child, hidden);
            }
        }
    }
}
