package com.github.kchobantonov.camunda.jsonforms.plugin;

import java.util.HashSet;
import java.util.Set;
import jakarta.ws.rs.core.Application;
import org.camunda.bpm.engine.rest.impl.CamundaRestResources;

/**
 * Registers native engine REST resources and JSON Forms exception mappers in
 * standalone Tomcat.
 */
public class JsonFormsStandaloneRestApplication extends Application {
    @Override
    public Set<Class<?>> getClasses() {
        Set<Class<?>> classes = new HashSet<>(CamundaRestResources.getResourceClasses());
        classes.addAll(CamundaRestResources.getConfigurationClasses());
        classes.add(JsonFormsRestExceptionHandler.class);
        classes.add(JsonFormsValidatorExceptionHandler.class);
        return classes;
    }
}
