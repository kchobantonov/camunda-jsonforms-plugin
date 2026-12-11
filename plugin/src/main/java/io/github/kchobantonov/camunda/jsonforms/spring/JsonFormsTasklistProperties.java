package io.github.kchobantonov.camunda.jsonforms.spring;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** JSON Forms settings exposed only to the Tasklist host. */
@ConfigurationProperties(prefix = "camunda.jsonforms.tasklist")
public class JsonFormsTasklistProperties extends JsonFormsFrontendProperties {
    @Override
    protected String configurationPrefix() {
        return "camunda.jsonforms.tasklist";
    }
}
