package com.github.kchobantonov.camunda.jsonforms.plugin;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import org.camunda.bpm.engine.rest.dto.ExceptionDto;
import org.camunda.bpm.engine.rest.exception.ExceptionHandlerHelper;
import org.camunda.bpm.engine.rest.exception.ExceptionLogger;
import org.camunda.bpm.engine.rest.exception.RestException;

import jakarta.annotation.Priority;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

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

  protected JsonFormsValidatorException findValidationFailure(Throwable exception) {
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    while (exception != null && visited.add(exception)) {
      if (exception instanceof JsonFormsValidatorException failure) return failure;
      exception = exception.getCause();
    }
    return null;
  }

  protected Response getResponse(JsonFormsValidatorException throwable) {
    LOGGER.log(throwable);

    Response.Status responseStatus = Response.Status.BAD_REQUEST;
    ExceptionDto exceptionDto = JsonFormsValidatorExceptionDto.from(throwable);

    return Response
        .status(responseStatus)
        .entity(exceptionDto)
        .type(MediaType.APPLICATION_JSON_TYPE)
        .build();
  }

}
