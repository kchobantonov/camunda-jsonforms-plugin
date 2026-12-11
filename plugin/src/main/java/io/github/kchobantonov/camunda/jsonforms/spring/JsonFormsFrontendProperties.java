package io.github.kchobantonov.camunda.jsonforms.spring;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.Environment;

/** Typed frontend settings shared by the Camunda webapp adapters. */
public abstract class JsonFormsFrontendProperties implements EnvironmentAware {
    /**
     * Identifies the configuration-property prefix used by this frontend host.
     *
     * @return Spring property prefix for this host
     */
    protected abstract String configurationPrefix();

    private Environment environment;
    private Map<String, Object> config = new LinkedHashMap<>();

    /**
     * Returns the merged renderer configuration from explicit settings and the Spring environment.
     *
     * @return merged renderer configuration for this frontend host
     */
    public Map<String, Object> getConfig() {
        Map<String, Object> result = new LinkedHashMap<>();
        config.forEach(
                (key, value) ->
                        result.put(
                                key, jsonValue(value, configurationPrefix() + ".config." + key)));
        return result;
    }

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    /** Spring's Object-valued map binder represents indexed YAML sequences as maps. */
    private Object jsonValue(Object value, String path) {
        if (value instanceof Map<?, ?> map) {
            boolean indexed = !map.isEmpty() && environment != null;
            for (int index = 0; indexed && index < map.size(); index++) {
                indexed = map.containsKey(Integer.toString(index));
            }
            if (indexed) indexed = isYamlSequence(path);
            if (indexed) {
                List<Object> list = new ArrayList<>();
                for (int index = 0; index < map.size(); index++) {
                    list.add(jsonValue(map.get(Integer.toString(index)), path + "[" + index + "]"));
                }
                return list;
            }
            Map<String, Object> object = new LinkedHashMap<>();
            map.forEach(
                    (key, entry) -> object.put(key.toString(), jsonValue(entry, path + "." + key)));
            return object;
        }
        if (value instanceof List<?> list) {
            List<Object> result = new ArrayList<>();
            for (int index = 0; index < list.size(); index++)
                result.add(jsonValue(list.get(index), path + "[" + index + "]"));
            return result;
        }
        return value;
    }

    private boolean isYamlSequence(String path) {
        if (!(environment instanceof ConfigurableEnvironment configurable)) return false;
        var name = ConfigurationPropertyName.adapt(path, '.');
        // Inspect original property names: relaxed binding treats '.0' and '[0]' alike,
        // but only an indexed YAML path denotes a sequence rather than a numeric object key.
        for (var source : configurable.getPropertySources()) {
            if (source instanceof EnumerablePropertySource<?> enumerable) {
                for (String property : enumerable.getPropertyNames()) {
                    for (int index = property.indexOf("[0]");
                            index >= 0;
                            index = property.indexOf("[0]", index + 3)) {
                        if (ConfigurationPropertyName.adapt(property.substring(0, index), '.')
                                .equals(name)) return true;
                    }
                }
            }
        }
        return false;
    }

    public void setConfig(Map<String, Object> config) {
        this.config = config == null ? new LinkedHashMap<>() : config;
    }
}
