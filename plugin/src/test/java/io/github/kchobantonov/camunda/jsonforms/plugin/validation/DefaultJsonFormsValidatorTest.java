package io.github.kchobantonov.camunda.jsonforms.plugin.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsErrorObject;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Checks the field errors returned for conditional form submissions. */
class DefaultJsonFormsValidatorTest {

    /** The shape of a form that asks for different things depending on the action taken. */
    private static final String CONDITIONAL_FORM =
            """
            {
              "$schema": "http://json-schema.org/draft-07/schema#",
              "type": "object",
              "properties": {
                "attestation": {
                  "type": "object",
                  "properties": {
                    "confirmed": { "type": "boolean" },
                    "phone": { "type": "string" }
                  }
                },
                "reason": { "type": "string" }
              },
              "patternProperties": {
                "taskActionName": { "type": "string", "enum": ["approve", "reject"] }
              },
              "allOf": [
                {
                  "if": { "required": ["taskActionName"],
                          "properties": { "taskActionName": { "const": "approve" } } },
                  "then": {
                    "required": ["attestation"],
                    "properties": {
                      "attestation": {
                        "required": ["confirmed", "phone"],
                        "properties": { "confirmed": { "const": true },
                                        "phone": { "pattern": "^[0-9]{10}$" } }
                      }
                    }
                  }
                },
                {
                  "if": { "required": ["taskActionName"],
                          "properties": { "taskActionName": { "const": "reject" } } },
                  "then": { "required": ["reason"] }
                }
              ],
              "additionalProperties": false
            }""";

    @Test
    void aMissingFieldIsReportedAgainstTheFieldAndNotAsACombinator() {
        List<JsonFormsErrorObject> errors =
                validate(
                        "{\"taskActionName\": \"approve\", \"attestation\": {\"confirmed\": true}}");

        JsonFormsErrorObject error = only(errors);
        assertEquals("required", error.getKeyword());
        assertEquals("/attestation", error.getInstancePath());
        assertTrue(error.getMessage().contains("phone"), error.getMessage());
    }

    /** A violation deeper still keeps its own path, so it lands on the control that caused it. */
    @Test
    void aFailedRuleIsReportedAgainstTheExactProperty() {
        List<JsonFormsErrorObject> errors =
                validate(
                        "{\"taskActionName\": \"approve\", \"attestation\":"
                                + " {\"confirmed\": true, \"phone\": \"555\"}}");

        JsonFormsErrorObject error = only(errors);
        assertEquals("pattern", error.getKeyword());
        assertEquals("/attestation/phone", error.getInstancePath());
    }

    /**
     * The path is what a JsonForms client matches its controls against, and it is AJV's {@code
     * instancePath} - no leading {@code #}, the document root as the empty string - so an error on
     * the whole object lands there rather than on a control called "#".
     */
    @Test
    void thePathIsTheOneAClientBindsTo() {
        List<JsonFormsErrorObject> errors = validate("{\"taskActionName\": \"reject\"}");

        JsonFormsErrorObject error = only(errors);
        assertEquals("required", error.getKeyword());
        assertEquals("", error.getInstancePath());
        assertTrue(error.getMessage().contains("reason"), error.getMessage());
    }

    @Test
    void aConstViolationHasAMessage() {
        List<JsonFormsErrorObject> errors =
                validate(
                        "{\"taskActionName\": \"approve\", \"attestation\":"
                                + " {\"confirmed\": false, \"phone\": \"5553304417\"}}");

        JsonFormsErrorObject error = only(errors);
        assertEquals("const", error.getKeyword());
        assertEquals("/attestation/confirmed", error.getInstancePath());
        assertFalse(
                error.getMessage() == null || error.getMessage().isBlank(),
                "a violation with no text of its own still has to say something");
    }

    /** A refusal always includes at least one actionable error. */
    @Test
    void aSimpleTypeViolationHasAnError() {
        List<JsonFormsErrorObject> errors = validate("{\"reason\": 7}");

        assertFalse(errors.isEmpty(), "a refusal must always carry at least one error");
        errors.forEach(error -> assertFalse(error.getKeyword() == null));
    }

    private static JsonFormsErrorObject only(List<JsonFormsErrorObject> errors) {
        assertEquals(1, errors.size(), "expected one error, got " + errors);
        return errors.get(0);
    }

    private static List<JsonFormsErrorObject> validate(String data) {
        Schema schema = JsonFormsSchemaValidation.registry().getSchema(CONDITIONAL_FORM);
        List<Error> errors =
                schema.validate(
                        data,
                        InputFormat.JSON,
                        context ->
                                context.executionConfig(
                                        config -> config.readOnly(true).writeOnly(false)));
        assertFalse(errors.isEmpty(), "expected " + data + " to be refused");
        return new DefaultJsonFormsValidator(null).toJsonFormsErrorObjects(errors);
    }
}
