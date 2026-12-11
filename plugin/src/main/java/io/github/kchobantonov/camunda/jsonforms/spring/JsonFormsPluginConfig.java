package io.github.kchobantonov.camunda.jsonforms.spring;

import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsCamundaJerseyResourceConfig;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsFormServicePlugin;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsParseListenerProcessEnginePlugin;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsPathResourceResolver;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsRuntimeServicePlugin;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsSubmissionAudit;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsTaskServicePlugin;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsTasklistConfigServlet;
import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;
import io.github.kchobantonov.camunda.jsonforms.plugin.validation.JsonFormsValidator;
import org.camunda.bpm.spring.boot.starter.rest.CamundaJerseyResourceConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Spring configuration importing JSON Forms services, validation policies and webapp configuration
 * endpoints.
 */
@EnableConfigurationProperties({
    JsonFormsCockpitProperties.class,
    JsonFormsTasklistProperties.class,
    JsonFormsSubmissionAuditProperties.class
})
@Configuration(proxyBeanMethods = false)
public class JsonFormsPluginConfig {

    @Bean
    @ConditionalOnMissingBean(name = "jsonFormsTasklistConfiguration")
    public ServletRegistrationBean<JsonFormsTasklistConfigServlet> jsonFormsTasklistConfiguration(
            JsonFormsTasklistProperties properties,
            @Value("${camunda.bpm.webapp.application-path:/camunda}") String webappPath) {
        return new ServletRegistrationBean<>(
                new JsonFormsTasklistConfigServlet(properties::getConfig),
                webappPath.replaceAll("/+$", "") + "/app/tasklist/scripts/jsonforms/config.json");
    }

    /** Servlet-wide so custom Jersey application paths receive the same request locale. */
    @Bean
    @ConditionalOnMissingBean(name = "jsonFormsLocaleFilter")
    public FilterRegistrationBean<JsonFormsLocaleFilter> jsonFormsLocaleFilter() {
        var registration = new FilterRegistrationBean<>(new JsonFormsLocaleFilter());
        // Run after Spring's general request-context filters, so their fallback locale
        // cannot overwrite the explicit English default for a headerless request.
        registration.setOrder(Ordered.LOWEST_PRECEDENCE - 100);
        return registration;
    }

    // enable JS logs for all forms by using JVM option
    // -DCAMUNDA_JSONFORMS_ENABLE_JS_CONSOLE_LOG=true
    // enable loading forms from application path instead from deployment using JVM
    // option (make sure that the form resources are available from that path
    // location)
    //
    // -DCAMUNDA_JSONFORMS_LOAD_RESOURCES_FROM_PATH=/somepath

    @Bean
    @ConditionalOnMissingBean(JsonFormsSubmissionAudit.class)
    public JsonFormsSubmissionAudit jsonFormsSubmissionAudit(
            JsonFormsSubmissionAuditProperties properties) {
        return properties.createAudit();
    }

    /** Registers the Camunda JSON Forms parse listener plugin. */
    @Bean
    @ConditionalOnMissingBean(JsonFormsParseListenerProcessEnginePlugin.class)
    public JsonFormsParseListenerProcessEnginePlugin jsonFormsParseListenerProcessEnginePlugin(
            JsonFormsSubmissionAudit audit) {
        return new JsonFormsParseListenerProcessEnginePlugin(audit);
    }

    /**
     * Registers the JSON Forms form service plugin. Ensures only variables defined in the JSON
     * schema are returned.
     */
    @Bean
    @ConditionalOnMissingBean(JsonFormsFormServicePlugin.class)
    public JsonFormsFormServicePlugin jsonFormsFormServicePlugin(
            JsonFormsPathResourceResolver resolver) {
        return new JsonFormsFormServicePlugin(resolver);
    }

    /**
     * Registers guards for native task commands on tasks declaring a form validator. Completion and
     * resolve/error/escalation are independently opt-in through {@code
     * camunda.jsonforms.validate-on-complete} and {@code
     * camunda.jsonforms.validate-on-task-actions}; both default to false. Rendering a form does not
     * implicitly change existing engine command behavior. Submission auditing also installs both
     * guards so captured task payloads pass the declared validator before their snapshot is stored.
     */
    @Bean
    @ConditionalOnExpression(
            "${camunda.jsonforms.validate-on-complete:false} or ${camunda.jsonforms.validate-on-task-actions:false} or ${camunda.jsonforms.submission-audit.enabled:false}")
    @ConditionalOnMissingBean(JsonFormsTaskServicePlugin.class)
    public JsonFormsTaskServicePlugin jsonFormsTaskServicePlugin(
            @Value("${camunda.jsonforms.validate-on-complete:false}") boolean complete,
            @Value("${camunda.jsonforms.validate-on-task-actions:false}") boolean actions,
            JsonFormsSubmissionAudit audit) {
        return new JsonFormsTaskServicePlugin(complete, actions, audit);
    }

    @Bean
    @ConditionalOnProperty(name = "camunda.jsonforms.validate-on-start", havingValue = "true")
    @ConditionalOnMissingBean(JsonFormsRuntimeServicePlugin.class)
    public JsonFormsRuntimeServicePlugin jsonFormsRuntimeServicePlugin() {
        return new JsonFormsRuntimeServicePlugin();
    }

    /** Registers the JSON Forms validator unless one is already defined. */
    @Bean(name = "jsonFormsValidator")
    @ConditionalOnMissingBean(name = "jsonFormsValidator")
    public JsonFormsValidator jsonFormsValidator(
            JsonFormsPathResourceResolver resolver,
            @Value("${camunda.jsonforms.require-schema:false}") boolean requireSchema) {
        return new DefaultJsonFormsValidator(resolver, requireSchema);
    }

    /** Registers the Camunda Jersey REST resource config for JSON Forms. */
    @Bean
    @ConditionalOnMissingBean(CamundaJerseyResourceConfig.class)
    public CamundaJerseyResourceConfig jsonFormsCamundaJerseyResourceConfig() {
        return new JsonFormsCamundaJerseyResourceConfig();
    }
}
