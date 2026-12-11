package io.github.kchobantonov.camunda.jsonforms.plugin;

import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.camunda.bpm.engine.impl.cfg.AbstractProcessEnginePlugin;
import org.camunda.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;

/** Shared-engine integration for the official Camunda Tomcat distribution, without Spring Boot. */
public class JsonFormsStandalonePlugin extends AbstractProcessEnginePlugin {
    @Override
    public void preInit(ProcessEngineConfigurationImpl configuration) {
        var audit =
                new JsonFormsSubmissionAudit(
                        setting("JSONFORMS_SUBMISSION_AUDIT_ENABLED", false),
                        System.getenv()
                                .getOrDefault(
                                        "JSONFORMS_SUBMISSION_AUDIT_VARIABLE_NAME",
                                        JsonFormsSubmissionAudit.DEFAULT_VARIABLE_NAME),
                        List.of(
                                        System.getenv()
                                                .getOrDefault(
                                                        "JSONFORMS_SUBMISSION_AUDIT_EXCLUDED_VARIABLES",
                                                        "")
                                                .split(","))
                                .stream()
                                .map(String::trim)
                                .filter(name -> !name.isEmpty())
                                .toList());
        Map<Object, Object> beans = new HashMap<>();
        if (configuration.getBeans() != null) beans.putAll(configuration.getBeans());
        beans.putIfAbsent(
                "jsonFormsValidator",
                new DefaultJsonFormsValidator(
                        path -> null, setting("JSONFORMS_REQUIRE_SCHEMA", true)));
        configuration.setBeans(beans);
        new JsonFormsParseListenerProcessEnginePlugin(audit).preInit(configuration);
        new JsonFormsFormServicePlugin(path -> null).preInit(configuration);
        boolean complete = setting("JSONFORMS_VALIDATE_ON_COMPLETE", true);
        boolean actions = setting("JSONFORMS_VALIDATE_ON_TASK_ACTIONS", true);
        if (complete || actions || audit.isEnabled())
            new JsonFormsTaskServicePlugin(complete, actions, audit).preInit(configuration);
        if (setting("JSONFORMS_VALIDATE_ON_START", true))
            new JsonFormsRuntimeServicePlugin().preInit(configuration);
    }

    private boolean setting(String name, boolean defaultValue) {
        String value = System.getenv(name);
        if (value == null) return defaultValue;
        if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false"))
            throw new IllegalArgumentException(name + " must be true or false");
        return Boolean.parseBoolean(value);
    }
}
