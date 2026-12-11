package io.github.kchobantonov.camunda.jsonforms.plugin;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.camunda.bpm.engine.ProcessEngineException;

/**
 * Resolves an explicitly selected editor-compatible .form.json model. Other form locations retain
 * the sibling-resource convention; no sidecar is discovered implicitly.
 */
public final class JsonFormsResources {
    public static final String FORM_SUFFIX = ".form.json";
    private static final Set<String> PARTS =
            Set.of("schema", "uischema", "data", "uischemas", "config", "i18n", "uidata");
    private static final ObjectMapper MAPPER =
            new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private JsonFormsResources() {}

    /**
     * Tests whether a resource name selects an explicit form definition.
     *
     * @param location selected form resource name or definition filename
     * @return true when the resource selects a form definition
     */
    public static boolean isDefinition(String location) {
        return location != null && location.endsWith(FORM_SUFFIX);
    }

    /**
     * Reads exactly one JSON document; absent resources return null, broken resources fail.
     *
     * @param name resource filename relative to its selected source
     * @param open reader scoped to the selected form source
     * @return parsed JSON document, or null when the resource is absent
     */
    public static JsonNode read(String name, Function<String, InputStream> open) {
        try (InputStream input = open.apply(name)) {
            if (input == null) return null;
            JsonNode value = MAPPER.readTree(input);
            if (value == null || value.isMissingNode())
                throw new ProcessEngineException("Empty form resource: " + name);
            return value;
        } catch (IOException exception) {
            throw new ProcessEngineException("Cannot read form resource: " + name, exception);
        }
    }

    /**
     * Relative JSON filenames stay within the definition's directory, as in the editor.
     *
     * @param definition form definition filename within its deployment or mount
     * @param reference relative JSON resource reference from the definition
     * @return normalized resource name within the definition directory
     */
    public static String reference(String definition, String reference) {
        if (reference == null
                || reference.isBlank()
                || reference.startsWith("/")
                || reference.contains("\\")
                || reference.contains(":")
                || !reference.endsWith(".json")
                || Arrays.asList(reference.split("/", -1)).contains("..")) {
            throw new ProcessEngineException(
                    "Form resource must be a relative JSON path within its directory");
        }
        String folder = definition.substring(0, definition.lastIndexOf('/') + 1);
        String relative =
                Arrays.stream(reference.split("/"))
                        .filter(part -> !part.isEmpty() && !part.equals("."))
                        .collect(Collectors.joining("/"));
        return folder + relative;
    }

    /**
     * Returns a resolved model, preserving unknown inline model fields. A deployed definition
     * cannot reference a missing file: a broken runtime model must not fall back to another schema.
     * uidata is a Camunda extension; the six portable resource parts follow the editor contract.
     *
     * @param definition form definition filename within its deployment or mount
     * @param open reader scoped to the selected form source
     * @return resolved form model including inline and referenced resource parts
     */
    public static ObjectNode resolve(String definition, Function<String, InputStream> open) {
        JsonNode document = read(definition, open);
        if (document == null || !document.isObject())
            throw new ProcessEngineException("Missing or invalid form definition: " + definition);
        ObjectNode model = ((ObjectNode) document).deepCopy();
        if (model.has("translations"))
            throw new ProcessEngineException("Use i18n in .form.json definitions");
        JsonNode resources = model.remove("resources");
        if (resources != null) {
            if (!resources.isObject())
                throw new ProcessEngineException("Form resources must be an object");
            Set<String> assigned = new HashSet<>();
            assigned.add(definition);
            resources
                    .fields()
                    .forEachRemaining(
                            entry -> {
                                String part = entry.getKey();
                                if (!PARTS.contains(part))
                                    throw new ProcessEngineException(
                                            "Unknown form resource: " + part);
                                if (model.has(part))
                                    throw new ProcessEngineException(
                                            part + " cannot be both inline and referenced");
                                if (!entry.getValue().isTextual())
                                    throw new ProcessEngineException(
                                            "Form resource paths must be strings");
                                String name = reference(definition, entry.getValue().textValue());
                                if (!assigned.add(name))
                                    throw new ProcessEngineException(
                                            "Each form part must use a different file");
                                JsonNode value = read(name, open);
                                if (value == null)
                                    throw new ProcessEngineException(
                                            "Missing referenced form resource: " + name);
                                model.set(part, value);
                            });
        }
        if (model.has("schema")
                && !(model.get("schema").isObject() || model.get("schema").isBoolean()))
            throw new ProcessEngineException("Form schema must be an object or boolean");
        for (String part : Set.of("config", "i18n")) {
            if (model.has(part) && !model.get(part).isObject())
                throw new ProcessEngineException(part + " must be an object");
        }
        if (model.has("uischemas") && !model.get("uischemas").isArray())
            throw new ProcessEngineException("uischemas must be an array");
        return model;
    }
}
