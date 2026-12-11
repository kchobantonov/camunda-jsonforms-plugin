package io.github.kchobantonov.camunda.jsonforms.plugin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.kchobantonov.camunda.jsonforms.spring.JsonFormsCockpitProperties;
import jakarta.servlet.ServletContext;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.camunda.bpm.cockpit.plugin.resource.AbstractCockpitPluginRootResource;
import org.springframework.web.context.support.WebApplicationContextUtils;

/** Serves only the frontend files declared by the UI build. */
@Path("plugin/jsonforms")
public class JsonFormsCockpitPluginResource extends AbstractCockpitPluginRootResource {
    /** Creates the engine-scoped Cockpit resource using the JSON Forms plugin identifier. */
    public JsonFormsCockpitPluginResource() {
        super("jsonforms");
    }

    @Context protected ServletContext servletContext;

    /**
     * Only the explicitly configured frontend settings are exposed, never the application
     * environment.
     *
     * @return HTTP response containing the explicitly configured renderer settings
     */
    @GET
    @Path("config")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getConfiguration() {
        var context =
                servletContext == null
                        ? null
                        : WebApplicationContextUtils.getWebApplicationContext(servletContext);
        var properties =
                context == null
                        ? null
                        : context.getBeanProvider(JsonFormsCockpitProperties.class)
                                .getIfAvailable();
        return Response.ok(Map.of("config", properties == null ? Map.of() : properties.getConfig()))
                .header("Cache-Control", "no-store")
                .build();
    }

    @Override
    protected List<String> getAllowedAssets() {
        List<String> assets = new ArrayList<>(super.getAllowedAssets());
        assets.add("app/cockpit.js");
        try (var manifest =
                getClass()
                        .getClassLoader()
                        .getResourceAsStream(
                                "plugin-webapp/jsonforms/app/ui/asset-manifest.json")) {
            if (manifest != null) {
                List<String> files =
                        new ObjectMapper()
                                .readValue(manifest, new TypeReference<List<String>>() {});
                for (String file : files) {
                    if (!file.startsWith("/") && !file.contains("..") && !file.contains("\\")) {
                        assets.add("app/ui/" + file);
                    }
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Cannot read the JSON Forms UI asset manifest", exception);
        }
        return assets;
    }

    @Override
    protected String getContentType(String file) {
        if (file.endsWith(".json") || file.endsWith(".map")) return "application/json";
        if (file.endsWith(".woff2")) return "font/woff2";
        if (file.endsWith(".woff")) return "font/woff";
        if (file.endsWith(".ttf")) return "font/ttf";
        if (file.endsWith(".svg")) return "image/svg+xml";
        if (file.endsWith(".png")) return "image/png";
        if (file.endsWith(".wasm")) return "application/wasm";
        return super.getContentType(file);
    }
}
