package io.github.kchobantonov.camunda.jsonforms.demo.quickstart;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Schema;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsErrorObject;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsPathResourceResolver;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsValidatorException;
import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;
import java.util.Collections;
import org.springframework.stereotype.Component;

/** Example loan-request validator adding business constraints after JSON Schema validation. */
@Component
public class LoadRequestValidator extends DefaultJsonFormsValidator {

    /**
     * Creates the demo business validator with the application resource resolver.
     *
     * @param resolver application resource reader used for path-based forms
     */
    public LoadRequestValidator(JsonFormsPathResourceResolver resolver) {
        super(resolver);
    }

    @Override
    protected void additionalValidations(Schema schema, ObjectNode object)
            throws JsonFormsValidatorException {

        if ("TestValidation".equals(object.path("firstName").asText())) {
            JsonFormsErrorObject error =
                    JsonFormsErrorObject.builder()
                            .message("Invalid First Name")
                            .instancePath("/firstName")
                            .schemaPath("#/properties/firstName")
                            .build();

            throw new JsonFormsValidatorException(Collections.singleton(error));
        }
    }
}
