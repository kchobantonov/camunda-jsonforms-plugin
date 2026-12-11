package io.github.kchobantonov.camunda.jsonforms.plugin;

import org.camunda.bpm.engine.rest.impl.CamundaRestResources;
import org.camunda.bpm.spring.boot.starter.rest.CamundaJerseyResourceConfig;

/**
 * Registers JSON Forms validation exception handlers alongside the native Camunda REST resources.
 */
public class JsonFormsCamundaJerseyResourceConfig extends CamundaJerseyResourceConfig {

    static {
        CamundaRestResources.getConfigurationClasses().add(JsonFormsRestExceptionHandler.class);
        CamundaRestResources.getConfigurationClasses()
                .add(JsonFormsValidatorExceptionHandler.class);
    }

    @Override
    protected void registerAdditionalResources() {
        super.registerAdditionalResources();
        this.register(JsonFormsRestExceptionHandler.class);
        this.register(JsonFormsValidatorExceptionHandler.class);
    }
}
