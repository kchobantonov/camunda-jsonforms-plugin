package io.github.kchobantonov.camunda.jsonforms.plugin;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.function.Supplier;

/** Serves an explicit JSON Forms Tasklist configuration, never the application environment. */
public class JsonFormsTasklistConfigServlet extends HttpServlet {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final transient Supplier<Map<String, Object>> configuration;

    /**
     * Creates a Tasklist configuration endpoint with the supplied configuration source.
     *
     * @param configuration configuration supplier evaluated when serving the host settings
     */
    public JsonFormsTasklistConfigServlet(Supplier<Map<String, Object>> configuration) {
        this.configuration = configuration;
    }

    /** Creates the Tasklist endpoint using runtime environment configuration. */
    public JsonFormsTasklistConfigServlet() {
        this(JsonFormsTasklistConfigServlet::environmentConfig);
    }

    private static Map<String, Object> environmentConfig() {
        String json = System.getenv("JSONFORMS_TASKLIST_CONFIG");
        if (json == null || json.isBlank()) return Map.of();
        try {
            return JSON.readValue(
                    json,
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        } catch (IOException exception) {
            throw new IllegalArgumentException(
                    "JSONFORMS_TASKLIST_CONFIG must be a JSON object", exception);
        }
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store");
        JSON.writeValue(response.getWriter(), configuration.get());
    }
}
