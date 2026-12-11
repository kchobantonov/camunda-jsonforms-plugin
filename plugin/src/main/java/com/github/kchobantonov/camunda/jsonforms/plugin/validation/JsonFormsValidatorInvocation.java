package com.github.kchobantonov.camunda.jsonforms.plugin.validation;

import java.util.Map;

import org.camunda.bpm.engine.delegate.VariableScope;
import org.camunda.bpm.engine.impl.delegate.DelegateInvocation;

public class JsonFormsValidatorInvocation extends DelegateInvocation {

  protected JsonFormsValidator validator;
  protected Map<String, Object> submittedValues;
  protected VariableScope variableScope;
  private String action;

  public JsonFormsValidatorInvocation(JsonFormsValidator validator, final Map<String, Object> submittedValues,
      VariableScope variableScope) {
    super(null, null);
    this.validator = validator;
    this.submittedValues = submittedValues;
    this.variableScope = variableScope;
  }

  public JsonFormsValidatorInvocation(JsonFormsValidator validator, Map<String, Object> values,
      VariableScope scope, String action) {
    this(validator, values, scope);
    this.action = action;
  }

  protected void invoke() throws Exception {
    invocationResult = action == null ? validator.validate(submittedValues, variableScope)
        : validator.validateAction(action, submittedValues, variableScope);
  }

  public Boolean getInvocationResult() {
    return (Boolean) super.getInvocationResult();
  }

}
