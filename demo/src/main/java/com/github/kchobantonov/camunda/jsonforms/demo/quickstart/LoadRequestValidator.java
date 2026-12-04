package com.github.kchobantonov.camunda.jsonforms.demo.quickstart;

import java.util.Collections;

import com.networknt.schema.Schema;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import com.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsErrorObject;
import com.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsValidatorException;
import com.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsPathResourceResolver;
import com.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;

@Component
public class LoadRequestValidator extends DefaultJsonFormsValidator {

  public LoadRequestValidator(JsonFormsPathResourceResolver resolver) {
    super(resolver);
  }

  @Override
  protected void additionalValidations(Schema schema, ObjectNode object)
      throws JsonFormsValidatorException {

    if ("TestValidation".equals(object.path("firstName").asText())) {
      JsonFormsErrorObject error = JsonFormsErrorObject.builder()
          .message("Invalid First Name")
          .instancePath("/firstName")
          .schemaPath("#/properties/firstName")
          .build();

      throw new JsonFormsValidatorException(Collections.singleton(error));
    }
  }

}
