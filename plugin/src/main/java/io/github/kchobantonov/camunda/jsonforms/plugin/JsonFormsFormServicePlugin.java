package io.github.kchobantonov.camunda.jsonforms.plugin;

import org.camunda.bpm.engine.impl.cfg.AbstractProcessEnginePlugin;
import org.camunda.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.springframework.util.Assert;

/** Installs form-resource resolution and schema-filtered form-variable reads in the engine. */
public class JsonFormsFormServicePlugin extends AbstractProcessEnginePlugin {
    private final JsonFormsPathResourceResolver resolver;

    /**
     * Creates the form-service plugin with the application-supplied path resolver.
     *
     * @param resolver application resource reader used for path-based forms
     */
    public JsonFormsFormServicePlugin(JsonFormsPathResourceResolver resolver) {
        Assert.notNull(resolver, "Path resolver shouldn't be null");
        this.resolver = resolver;
    }

    @Override
    public void preInit(ProcessEngineConfigurationImpl processEngineConfiguration) {
        processEngineConfiguration.setFormService(new JsonFormsFormService(resolver));
    }
}
