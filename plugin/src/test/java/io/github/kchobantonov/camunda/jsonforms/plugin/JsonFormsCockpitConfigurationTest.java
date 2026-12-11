package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.kchobantonov.camunda.jsonforms.spring.JsonFormsCockpitProperties;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

class JsonFormsCockpitConfigurationTest {
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(JsonFormsCockpitProperties.class)
    static class Settings {}

    @Test
    void applicationYamlConfigIsBoundAndServedWithItsJsonTypes() throws Exception {
        var servletContext = new MockServletContext();
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(servletContext);
            var yaml =
                    new ByteArrayResource(
                            """
          camunda:
            jsonforms:
              cockpit:
                config:
                  restrict: false
                  trim: true
                  jsonformsExtended:
                    security:
                      allowScriptEvaluation: false
                  customOptions:
                    limit: 12
                    labels: [First, Second]
                    numericObject:
                      "0": literal
                    items:
                      - name: One
                        flags: [true, false]
          application:
            secret: do-not-expose
          """
                                    .getBytes(StandardCharsets.UTF_8));
            new YamlPropertySourceLoader()
                    .load("application", yaml)
                    .forEach(
                            source ->
                                    context.getEnvironment().getPropertySources().addLast(source));
            context.register(Settings.class);
            context.refresh();
            servletContext.setAttribute(
                    WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, context);
            var resource = new JsonFormsCockpitPluginResource();
            resource.servletContext = servletContext;
            try (var response = resource.getConfiguration()) {
                assertEquals(200, response.getStatus());
                assertEquals("no-store", response.getHeaderString("Cache-Control"));
                var body = new ObjectMapper().valueToTree(response.getEntity());
                assertTrue(body.path("config").path("restrict").isBoolean());
                assertFalse(body.path("config").path("restrict").booleanValue());
                assertTrue(body.path("config").path("trim").booleanValue());
                assertFalse(
                        body.path("config")
                                .path("jsonformsExtended")
                                .path("security")
                                .path("allowScriptEvaluation")
                                .booleanValue());
                assertEquals(
                        12, body.path("config").path("customOptions").path("limit").intValue());
                assertTrue(
                        body.path("config").path("customOptions").path("labels").isArray(),
                        body.toPrettyString());
                assertEquals(
                        "Second",
                        body.path("config").path("customOptions").path("labels").get(1).asText());
                assertTrue(
                        body.path("config").path("customOptions").path("numericObject").isObject(),
                        body.toPrettyString());
                assertTrue(
                        body.path("config")
                                .path("customOptions")
                                .path("items")
                                .get(0)
                                .path("flags")
                                .get(0)
                                .booleanValue());
                assertFalse(body.toString().contains("do-not-expose"));
            }
        }
    }

    @Test
    void servesTheCockpitHostModule() {
        assertTrue(
                new JsonFormsCockpitPluginResource().getAllowedAssets().contains("app/cockpit.js"));
    }

    @Test
    void aHostWithoutSpringConfigurationKeepsTheExistingDefaults() {
        try (var response = new JsonFormsCockpitPluginResource().getConfiguration()) {
            assertEquals(Map.of("config", Map.of()), response.getEntity());
        }
    }
}
