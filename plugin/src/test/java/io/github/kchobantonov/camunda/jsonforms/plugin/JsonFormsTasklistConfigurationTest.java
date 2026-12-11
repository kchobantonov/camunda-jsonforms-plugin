package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.kchobantonov.camunda.jsonforms.spring.JsonFormsCockpitProperties;
import io.github.kchobantonov.camunda.jsonforms.spring.JsonFormsPluginConfig;
import io.github.kchobantonov.camunda.jsonforms.spring.JsonFormsTasklistProperties;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class JsonFormsTasklistConfigurationTest {
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({
        JsonFormsTasklistProperties.class,
        JsonFormsCockpitProperties.class
    })
    static class Settings {}

    @Test
    void yamlSettingsKeepTasklistAndCockpitIndependentAndExposeOnlyFrontendConfig()
            throws Exception {
        try (var context = new AnnotationConfigApplicationContext()) {
            var yaml =
                    new ByteArrayResource(
                            """
                camunda:
                  jsonforms:
                    tasklist:
                      config:
                        trim: true
                        filterErrorKeywordsBeforeTouch: [required, minLength]
                        jsonformsExtended:
                          security:
                            allowScriptEvaluation: false
                    cockpit:
                      config:
                        trim: false
                application:
                  secret: never-expose
                """
                                    .getBytes(StandardCharsets.UTF_8));
            new YamlPropertySourceLoader()
                    .load("application", yaml)
                    .forEach(
                            source ->
                                    context.getEnvironment().getPropertySources().addLast(source));
            context.register(Settings.class);
            context.refresh();
            var properties = context.getBean(JsonFormsTasklistProperties.class);
            var response = new MockHttpServletResponse();
            new JsonFormsTasklistConfigServlet(properties::getConfig)
                    .doGet(new MockHttpServletRequest(), response);
            assertEquals("no-store", response.getHeader("Cache-Control"));
            var json = new ObjectMapper().readTree(response.getContentAsString());
            assertTrue(json.path("trim").booleanValue());
            assertTrue(json.path("filterErrorKeywordsBeforeTouch").isArray());
            assertEquals("minLength", json.path("filterErrorKeywordsBeforeTouch").get(1).asText());
            assertFalse(
                    json.path("jsonformsExtended")
                            .path("security")
                            .path("allowScriptEvaluation")
                            .booleanValue());
            assertEquals(
                    false,
                    context.getBean(JsonFormsCockpitProperties.class).getConfig().get("trim"));
            assertFalse(response.getContentAsString().contains("never-expose"));
            var registration =
                    new JsonFormsPluginConfig()
                            .jsonFormsTasklistConfiguration(properties, "/console/");
            assertTrue(
                    registration
                            .getUrlMappings()
                            .contains("/console/app/tasklist/scripts/jsonforms/config.json"));
        }
    }

    @Test
    void demoDocumentsTheSameTypedProfileForBothCamundaHosts() throws Exception {
        try (var context = new AnnotationConfigApplicationContext()) {
            var yaml = new FileSystemResource("../demo/src/main/resources/application.yaml");
            new YamlPropertySourceLoader()
                    .load("demo", yaml)
                    .forEach(
                            source ->
                                    context.getEnvironment().getPropertySources().addLast(source));
            context.register(Settings.class);
            context.refresh();
            var tasklist = context.getBean(JsonFormsTasklistProperties.class).getConfig();
            var cockpit = context.getBean(JsonFormsCockpitProperties.class).getConfig();
            assertEquals(tasklist, cockpit);
            assertEquals(true, tasklist.get("enableFilterErrorsBeforeTouch"));
            assertEquals(List.of("required"), tasklist.get("filterErrorKeywordsBeforeTouch"));
            var json = new ObjectMapper().valueToTree(tasklist);
            assertEquals(
                    16,
                    json.path("jsonformsExtended").path("layoutDefaults").path("gap").intValue());
            assertTrue(
                    json.path("jsonformsExtended")
                            .path("security")
                            .path("urlPolicy")
                            .path("allowedSchemes")
                            .isArray());
            assertEquals(
                    "basic",
                    json.path("jsonformsExtended")
                            .path("markup")
                            .path("markdown")
                            .path("profile")
                            .asText());
        }
    }
}
