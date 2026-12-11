package io.github.kchobantonov.camunda.jsonforms.plugin.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaContext;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.dialect.Dialect;
import com.networknt.schema.dialect.Dialects;
import com.networknt.schema.i18n.ResourceBundleMessageSource;
import com.networknt.schema.keyword.Keyword;
import com.networknt.schema.keyword.KeywordType;
import com.networknt.schema.keyword.KeywordValidator;
import com.networknt.schema.keyword.NonValidationKeyword;
import com.networknt.schema.keyword.RequiredValidator;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

/** The dialects used by deployed forms, with Everit's read/write enforcement semantics. */
final class JsonFormsSchemaValidation {
    private static final SchemaRegistry REGISTRY =
            SchemaRegistry.withDialects(
                    List.of(
                            dialect(Dialects.getDraft7()),
                            dialect(Dialects.getDraft6()),
                            dialect(Dialects.getDraft4()),
                            dialect(Dialects.getDraft201909()),
                            dialect(Dialects.getDraft202012())),
                    builder ->
                            builder.schemaRegistryConfig(
                                    SchemaRegistryConfig.builder()
                                            .messageSource(
                                                    new ResourceBundleMessageSource(
                                                            "jsv-messages") {
                                                        @Override
                                                        protected ResourceBundle getResourceBundle(
                                                                String baseName, Locale locale) {
                                                            return ResourceBundle.getBundle(
                                                                    baseName,
                                                                    locale,
                                                                    ResourceBundle.Control
                                                                            .getNoFallbackControl(
                                                                                    ResourceBundle
                                                                                            .Control
                                                                                            .FORMAT_DEFAULT));
                                                        }
                                                    })
                                            .build()));

    private JsonFormsSchemaValidation() {}

    static SchemaRegistry registry() {
        return REGISTRY;
    }

    private static Dialect dialect(Dialect base) {
        return Dialect.builder(base)
                .keyword(accessKeyword(KeywordType.READ_ONLY))
                .keyword(accessKeyword(KeywordType.WRITE_ONLY))
                .keyword(
                        new Keyword() {
                            @Override
                            public String getValue() {
                                return "required";
                            }

                            @Override
                            public KeywordValidator newValidator(
                                    SchemaLocation location,
                                    JsonNode node,
                                    Schema parent,
                                    SchemaContext context) {
                                return new RequiredValidator(location, node, parent, context) {
                                    @Override
                                    protected JsonNode getFieldKeyword(
                                            String fieldName, String keyword) {
                                        // Everit enforces required independently of read/write
                                        // context.
                                        // Networknt otherwise exempts absent readOnly/writeOnly
                                        // fields.
                                        return null;
                                    }
                                };
                            }
                        })
                .build();
    }

    private static Keyword accessKeyword(KeywordType keyword) {
        return new Keyword() {
            @Override
            public String getValue() {
                return keyword.getValue();
            }

            @Override
            public KeywordValidator newValidator(
                    SchemaLocation location, JsonNode node, Schema parent, SchemaContext context)
                    throws Exception {
                // Networknt's assertion validators check context but do not check the schema's
                // boolean value. False must remain an annotation, including under refs/branches.
                Keyword effective =
                        node.isBoolean() && node.booleanValue()
                                ? keyword
                                : new NonValidationKeyword(keyword.getValue());
                return effective.newValidator(location, node, parent, context);
            }
        };
    }
}
