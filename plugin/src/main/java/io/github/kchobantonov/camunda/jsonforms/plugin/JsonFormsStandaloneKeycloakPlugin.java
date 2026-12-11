package io.github.kchobantonov.camunda.jsonforms.plugin;

import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.impl.cfg.AbstractProcessEnginePlugin;
import org.camunda.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.camunda.bpm.engine.impl.cfg.ProcessEnginePlugin;
import org.camunda.bpm.engine.impl.util.ReflectUtil;

/**
 * Optional Docker identity-provider adapter; credentials are read at runtime, never baked into XML.
 */
public class JsonFormsStandaloneKeycloakPlugin extends AbstractProcessEnginePlugin {
    private ProcessEnginePlugin delegate;

    @Override
    public void preInit(ProcessEngineConfigurationImpl configuration) {
        delegate =
                (ProcessEnginePlugin)
                        ReflectUtil.instantiate(
                                "org.camunda.bpm.extension.keycloak.plugin.KeycloakIdentityProviderPlugin");
        set("setKeycloakIssuerUrl", required("KEYCLOAK_ISSUER_URL"));
        set("setKeycloakAdminUrl", required("KEYCLOAK_ADMIN_URL"));
        set("setClientId", required("KEYCLOAK_CLIENT_ID"));
        set("setClientSecret", required("KEYCLOAK_CLIENT_SECRET"));
        set(
                "setAdministratorGroupName",
                System.getenv().getOrDefault("KEYCLOAK_ADMINISTRATOR_GROUP_NAME", "camunda-admin"));
        delegate.preInit(configuration);
    }

    private String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank())
            throw new IllegalArgumentException(name + " is required");
        return value;
    }

    private void set(String method, String value) {
        try {
            delegate.getClass().getMethod(method, String.class).invoke(delegate, value);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Cannot configure Keycloak: " + method, exception);
        }
    }

    @Override
    public void postInit(ProcessEngineConfigurationImpl configuration) {
        delegate.postInit(configuration);
    }

    @Override
    public void postProcessEngineBuild(ProcessEngine engine) {
        delegate.postProcessEngineBuild(engine);
    }
}
