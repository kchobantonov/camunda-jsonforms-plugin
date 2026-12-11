package io.github.kchobantonov.camunda.jsonforms.plugin;

import java.util.Collection;
import org.camunda.bpm.engine.rest.dto.ExceptionDto;

/** REST error representation carrying structured JSON Forms validation failures. */
public class JsonFormsValidatorExceptionDto extends ExceptionDto {
    protected Collection<JsonFormsErrorObject> validationErrors;

    /**
     * Copies a validation exception into the REST response representation.
     *
     * @param exception exception containing the validation failure
     * @return REST representation including the validation errors
     */
    public static JsonFormsValidatorExceptionDto from(JsonFormsValidatorException exception) {
        JsonFormsValidatorExceptionDto dto = new JsonFormsValidatorExceptionDto();
        dto.message = exception.getMessage();
        dto.type = exception.getClass().getSimpleName();
        dto.validationErrors = exception.toJsonFormsErrors();

        return dto;
    }

    public Collection<JsonFormsErrorObject> getValidationErrors() {
        return validationErrors;
    }

    public void setValidationErrors(Collection<JsonFormsErrorObject> validationErrors) {
        this.validationErrors = validationErrors;
    }
}
