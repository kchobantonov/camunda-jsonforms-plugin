package io.github.kchobantonov.camunda.jsonforms.plugin;

import jakarta.annotation.Priority;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.camunda.bpm.engine.rest.dto.ExceptionDto;
import org.camunda.bpm.engine.rest.exception.ExceptionHandlerHelper;
import org.camunda.bpm.engine.rest.exception.ExceptionLogger;
import org.camunda.bpm.engine.rest.exception.RestException;

/** Maps engine REST exceptions containing validation failures to structured HTTP responses. */
@Provider
@Priority(1)
public class JsonFormsRestExceptionHandler implements ExceptionMapper<RestException> {
    protected static final ExceptionLogger LOGGER = ExceptionLogger.REST_LOGGER;

    @Override
    public Response toResponse(RestException exception) {
        JsonFormsValidatorException failure = findValidationFailure(exception);
        if (failure != null) return getResponse(failure);
        return ExceptionHandlerHelper.getInstance().getResponse(exception);
    }

    /**
     * Searches the cause chain for a structured JSON Forms validation failure.
     *
     * @param exception exception containing the validation failure
     * @return validation failure from the cause chain, or null if none is present
     */
    protected JsonFormsValidatorException findValidationFailure(Throwable exception) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        while (exception != null && visited.add(exception)) {
            if (exception instanceof JsonFormsValidatorException failure) return failure;
            exception = exception.getCause();
        }
        return null;
    }

    /**
     * Builds the HTTP 400 response containing the rejected submission details.
     *
     * @param throwable structured validation failure to serialize
     * @return HTTP 400 response with structured validation errors
     */
    protected Response getResponse(JsonFormsValidatorException throwable) {
        LOGGER.log(throwable);

        Response.Status responseStatus = Response.Status.BAD_REQUEST;
        ExceptionDto exceptionDto = JsonFormsValidatorExceptionDto.from(throwable);

        return Response.status(responseStatus)
                .entity(exceptionDto)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .build();
    }
}
