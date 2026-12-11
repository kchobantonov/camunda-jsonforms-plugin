package io.github.kchobantonov.camunda.jsonforms.plugin;

import org.camunda.bpm.engine.impl.bpmn.behavior.UserTaskActivityBehavior;
import org.camunda.bpm.engine.impl.bpmn.parser.AbstractBpmnParseListener;
import org.camunda.bpm.engine.impl.form.handler.StartFormHandler;
import org.camunda.bpm.engine.impl.form.handler.TaskFormHandler;
import org.camunda.bpm.engine.impl.persistence.entity.ProcessDefinitionEntity;
import org.camunda.bpm.engine.impl.pvm.process.ActivityImpl;
import org.camunda.bpm.engine.impl.pvm.process.ScopeImpl;
import org.camunda.bpm.engine.impl.task.TaskDefinition;
import org.camunda.bpm.engine.impl.util.xml.Element;

/** Decorates start/task form handlers with the declared validator and submission-audit policy. */
public class JsonFormsParseListener extends AbstractBpmnParseListener {

    private final JsonFormsSubmissionAudit audit;

    /** Creates the BPMN parse integration with submission auditing disabled. */
    public JsonFormsParseListener() {
        this(JsonFormsSubmissionAudit.DISABLED);
    }

    /**
     * Creates a parse listener with the supplied submission-audit policy.
     *
     * @param audit task-local submission auditing policy
     */
    public JsonFormsParseListener(JsonFormsSubmissionAudit audit) {
        this.audit = audit;
    }

    @Override
    public void parseUserTask(Element userTaskElement, ScopeImpl scope, ActivityImpl activity) {
        TaskDefinition taskDefinition =
                ((UserTaskActivityBehavior) activity.getActivityBehavior()).getTaskDefinition();
        TaskFormHandler handler = taskDefinition.getTaskFormHandler();
        if (handler != null) {
            JsonFormsFormHandler jsonFormsHandler = new JsonFormsFormHandler(handler);
            jsonFormsHandler.setSubmissionAudit(audit);
            jsonFormsHandler.setElement(userTaskElement);
            taskDefinition.setTaskFormHandler(jsonFormsHandler);
        }
    }

    @Override
    public void parseStartEvent(
            Element startEventElement, ScopeImpl scope, ActivityImpl startEventActivity) {
        if (scope instanceof ProcessDefinitionEntity) {
            ProcessDefinitionEntity processDefinition = (ProcessDefinitionEntity) scope;
            StartFormHandler handler = processDefinition.getStartFormHandler();
            if (handler != null) {
                JsonFormsFormHandler jsonFormsHandler = new JsonFormsFormHandler(handler);
                jsonFormsHandler.setSubmissionAudit(audit);
                jsonFormsHandler.setElement(startEventElement);
                processDefinition.setStartFormHandler(jsonFormsHandler);
            }
        }
    }
}
