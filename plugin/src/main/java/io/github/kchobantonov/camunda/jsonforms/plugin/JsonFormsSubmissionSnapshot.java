package io.github.kchobantonov.camunda.jsonforms.plugin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Metadata envelope stored as JSON in the task's submission audit variable. Submitted values live
 * in native task-local variables under their original names; variableTypes identifies the values
 * belonging to this submission.
 */
@Data
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class JsonFormsSubmissionSnapshot {
    private int version = 2;
    private String submissionId;
    private String taskId;
    private String taskDefinitionKey;
    private String processInstanceId;
    private String action;

    /** ISO-8601 UTC timestamp, independent of the host ObjectMapper's date configuration. */
    private String timestamp;

    private String userId;
    private Map<String, String> variableTypes = new LinkedHashMap<>();

    /** Identifies native values without relying on potentially ambiguous name-only queries. */
    private Map<String, String> variableInstanceIds = new LinkedHashMap<>();

    /**
     * Matches HistoricVariableUpdate revisions when retrieving older submissions at FULL history.
     */
    private Map<String, Integer> variableRevisions = new LinkedHashMap<>();

    private List<String> excludedVariables = new ArrayList<>();
}
