package io.github.kchobantonov.camunda.jsonforms.plugin;

import jakarta.annotation.Priority;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/**
 * Resolve/error/escalation REST resources can propagate validation failures without a REST wrapper.
 */
@Provider
@Priority(1)
public class JsonFormsValidatorExceptionHandler
        implements ExceptionMapper<JsonFormsValidatorException> {
    @Override
    public Response toResponse(JsonFormsValidatorException exception) {
        return new JsonFormsRestExceptionHandler().getResponse(exception);
    }
}
