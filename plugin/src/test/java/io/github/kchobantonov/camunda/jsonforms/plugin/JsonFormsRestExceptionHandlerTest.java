package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.ws.rs.core.Response;
import java.util.List;
import org.camunda.bpm.engine.rest.exception.RestException;
import org.junit.jupiter.api.Test;

class JsonFormsRestExceptionHandlerTest {
    private final JsonFormsRestExceptionHandler handler = new JsonFormsRestExceptionHandler();

    private JsonFormsValidatorException invalid() {
        return new JsonFormsValidatorException(
                List.of(
                        new JsonFormsErrorObject("required", "", "#/required", "label is required"),
                        new JsonFormsErrorObject(
                                "minimum",
                                "/count",
                                "#/properties/count/minimum",
                                "count is too small")));
    }

    @Test
    void directAndNestedCausesKeepAllFieldErrors() {
        var failure = invalid();
        for (Exception cause :
                List.of(failure, new IllegalStateException(new RuntimeException(failure)))) {
            try (Response response =
                    handler.toResponse(
                            new RestException(Response.Status.INTERNAL_SERVER_ERROR, cause))) {
                assertEquals(400, response.getStatus());
                assertEquals("application/json", response.getMediaType().toString());
                var dto = (JsonFormsValidatorExceptionDto) response.getEntity();
                assertEquals(2, dto.getValidationErrors().size());
                assertTrue(dto.getMessage().contains("#/count: count is too small"));
                assertTrue(dto.getMessage().contains("#: label is required"));
            }
        }
    }

    @Test
    void unrelatedFailureRetainsEngineStatus() {
        try (Response response =
                handler.toResponse(new RestException(Response.Status.FORBIDDEN, "forbidden"))) {
            assertEquals(403, response.getStatus());
        }
    }

    @Test
    void cyclesTerminateAndTheFirstValidationFailureWins() {
        var a = new RuntimeException();
        var b = new RuntimeException(a);
        a.initCause(b);
        assertNull(handler.findValidationFailure(a));
        var inner = invalid();
        var outer = new JsonFormsValidatorException(List.of(), "outer", inner);
        assertSame(outer, handler.findValidationFailure(new RuntimeException(outer)));
        assertNull(handler.findValidationFailure(null));
    }
}
