package com.github.kchobantonov.camunda.jsonforms.plugin;

import org.camunda.bpm.engine.impl.cfg.AbstractProcessEnginePlugin;
import org.camunda.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;

/** Installs the optional direct-start form validation service. */
public class JsonFormsRuntimeServicePlugin extends AbstractProcessEnginePlugin {
    @Override
    public void preInit(ProcessEngineConfigurationImpl configuration) {
        configuration.setRuntimeService(new JsonFormsRuntimeService());
    }
}
