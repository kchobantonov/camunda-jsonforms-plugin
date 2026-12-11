package io.github.kchobantonov.camunda.jsonforms.spring;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** JSON Forms settings exposed only to the Cockpit host. */
@ConfigurationProperties(prefix = "camunda.jsonforms.cockpit")
public class JsonFormsCockpitProperties extends JsonFormsFrontendProperties {
    @Override
    protected String configurationPrefix() {
        return "camunda.jsonforms.cockpit";
    }
}
