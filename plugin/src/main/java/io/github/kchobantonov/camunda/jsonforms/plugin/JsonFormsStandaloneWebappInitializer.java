package io.github.kchobantonov.camunda.jsonforms.plugin;

import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import org.camunda.bpm.engine.rest.impl.CamundaRestResources;

/** Installs structured validation errors for the web apps' authenticated /api/engine routes. */
public class JsonFormsStandaloneWebappInitializer implements ServletContextListener {
    @Override
    public void contextInitialized(ServletContextEvent event) {
        CamundaRestResources.getConfigurationClasses().add(JsonFormsRestExceptionHandler.class);
        CamundaRestResources.getConfigurationClasses()
                .add(JsonFormsValidatorExceptionHandler.class);
        var servlet =
                event.getServletContext()
                        .addServlet(
                                "jsonFormsTasklistConfiguration",
                                new JsonFormsTasklistConfigServlet());
        if (servlet != null) servlet.addMapping("/app/tasklist/scripts/jsonforms/config.json");
    }
}
