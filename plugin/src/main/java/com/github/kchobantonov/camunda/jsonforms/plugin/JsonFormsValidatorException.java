package com.github.kchobantonov.camunda.jsonforms.plugin;

import java.util.Collection;
import java.util.stream.Collectors;

import org.camunda.bpm.engine.impl.form.FormException;

/**
 * A schema violation carrying per-field errors for JSON Forms clients.
 * Extends Camunda FormException so engine and REST callers retain the message,
 * cause and structured validation errors.
 */
public class JsonFormsValidatorException extends FormException {
  private final Collection<JsonFormsErrorObject> errors;

  public JsonFormsValidatorException(Collection<JsonFormsErrorObject> errors) {
    this(errors, errors != null && !errors.isEmpty() ? errors.stream()
        .map(error -> "#" + error.getInstancePath() + ": " + error.getMessage())
        .collect(Collectors.joining("; ")) : "Validation Error",
        null);
  }

  public JsonFormsValidatorException(Collection<JsonFormsErrorObject> errors, String message, Throwable cause) {
    super(message, cause);
    this.errors = errors;
  }

  public Collection<JsonFormsErrorObject> toJsonFormsErrors() {
    return this.errors;
  }

}
