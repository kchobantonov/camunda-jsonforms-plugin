package io.github.kchobantonov.camunda.jsonforms.plugin;

import java.util.Collection;
import java.util.stream.Collectors;
import org.camunda.bpm.engine.impl.form.FormException;

/**
 * A schema violation carrying per-field errors for JSON Forms clients. Extends Camunda
 * FormException so engine and REST callers retain the message, cause and structured validation
 * errors.
 */
public class JsonFormsValidatorException extends FormException {
    private final Collection<JsonFormsErrorObject> errors;

    /**
     * Creates a rejected-submission exception carrying structured validation failures.
     *
     * @param errors structured validation failures to expose to the caller
     */
    public JsonFormsValidatorException(Collection<JsonFormsErrorObject> errors) {
        this(
                errors,
                errors != null && !errors.isEmpty()
                        ? errors.stream()
                                .map(
                                        error ->
                                                "#"
                                                        + error.getInstancePath()
                                                        + ": "
                                                        + error.getMessage())
                                .collect(Collectors.joining("; "))
                        : "Validation Error",
                null);
    }

    /**
     * Creates a rejected-submission exception carrying structured validation failures.
     *
     * @param errors structured validation failures to expose to the caller
     * @param message readable explanation of the rejected submission
     * @param cause underlying validation or resource failure
     */
    public JsonFormsValidatorException(
            Collection<JsonFormsErrorObject> errors, String message, Throwable cause) {
        super(message, cause);
        this.errors = errors;
    }

    /**
     * Returns the structured validation failures associated with this rejection.
     *
     * @return structured validation failures carried by this exception
     */
    public Collection<JsonFormsErrorObject> toJsonFormsErrors() {
        return this.errors;
    }
}
