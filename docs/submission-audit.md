# Task submission snapshots

Enable auditing in `application.yaml`:

```yaml
camunda:
  jsonforms:
    submission-audit:
      enabled: true
      variable-name: __jsonformsSubmission
      excluded-variables:
        - password
        - accessToken
  bpm:
    history-level: audit
```

Auditing defaults to disabled. The default metadata variable name is
`__jsonformsSubmission`; the exclusion list defaults to empty. The demo enables it
with the two exclusions above. Choose exclusions for your own forms; schema
`writeOnly` does not automatically exclude a value from submission auditing.

## Metadata and native values

A user task declaring a JSON Forms validator records two things:

- A JSON metadata envelope in the reserved task-local `__jsonformsSubmission`
  variable, represented by the typed `JsonFormsSubmissionSnapshot` Java class.
- The submitted values as native task-local variables under their **original
  names**, preserving Camunda value types and serialization metadata. Files retain
  their content and filename/MIME/encoding metadata.

Normal process-variable handling remains in place. Values are excluded from the
JSON envelope, so files and other native values never need JSON conversion for
auditing. Null-valued submitted keys remain actual local variables. Serialized
Object/JSON values retain their native representation; recording does not require
loading application classes merely to encode a JSON envelope. File streams are
copied into independent local and process values so storing one cannot exhaust
the other's stream. File auditing duplicates content in engine storage.

The envelope records only metadata, for example:

```json
{
  "version": 2,
  "submissionId": "3c64f924-9dc6-4c2d-a7b0-8278a233da91",
  "taskId": "task-id",
  "taskDefinitionKey": "review",
  "processInstanceId": "instance-id",
  "action": "complete",
  "timestamp": "2026-12-09T16:00:00Z",
  "userId": "reviewer",
  "variableTypes": { "approved": "boolean", "attachment": "file" },
  "variableInstanceIds": { "approved": "approval-variable-id", "attachment": "file-variable-id" },
  "variableRevisions": { "approved": 0, "attachment": 0 },
  "excludedVariables": []
}
```

`variableTypes` identifies the names in this submission. `variableInstanceIds`
identifies their engine variable instances for historical lookup. Camunda can reuse
an instance when a task submits the same name again; `variableRevisions` matches
that submission's `HistoricVariableUpdate` revision at FULL history. Each accepted
submission replaces its managed local copies. Other task-local variables remain untouched.
Omitted fields from the previous submission are removed from the current local
audit copies, while normal process variables retain native behavior.

`excluded-variables` matches exact top-level names and excludes the entire value.
Transient variables are always excluded. Excluded names are listed in metadata,
but no local audit copy is made. These exclusions do not change native process
storage or retroactively erase values already recorded in history.

## Covered operations and validation

Covered paths are `FormService.submitTaskForm`, all `TaskService.complete`
overloads (including return variables), `resolveTask`, `handleBpmnError` and
`handleEscalation`, plus their native REST endpoints. Start forms, raw variable
writes and tasks without a declared validator do not produce snapshots.

Enabling auditing also enables the declared validator for covered direct task
commands, even if `validate-on-complete` and `validate-on-task-actions` are false.
Every action uses the same regular form schema; see
[task action validation](task-action-validation.md). Missing schemas retain the
existing policy: use `require-schema: true` for strict validation. The metadata
variable name is reserved against caller submissions on these audited paths even
if the schema permits extra properties.

Actions are `submit-form`, `complete`, `resolve`, `bpmnError`, and
`bpmnEscalation`. `submit-form` identifies the API path even when native Camunda
resolves a pending delegated task instead of completing it. `userId` comes from
engine authentication, is null if none is installed, and is the synthetic guest
identity in the anonymous demo. Error/escalation codes and error messages remain
command metadata and are not included in this envelope.

## Reading in a task listener

A completion listener can deserialize the metadata into the typed class and read
exactly the submitted native values:

```java
String json = (String) delegateTask.getVariableLocal("__jsonformsSubmission");
JsonFormsSubmissionSnapshot snapshot = objectMapper.readValue(
    json, JsonFormsSubmissionSnapshot.class);
for (String name : snapshot.getVariableTypes().keySet()) {
  TypedValue submittedValue = delegateTask.getVariableLocalTyped(name, false);
  // false keeps serialized Object/JSON values serialized.
}
String submissionId = snapshot.getSubmissionId();
```

Use the names in the envelope, rather than all task-local variables, to distinguish
this submission from unrelated local state. `FileValue` provides the file's stream
and metadata through the native variable API.

Original local names intentionally shadow process variables while the task is
active, for example after resolve or a noninterrupting escalation. Read directly
from RuntimeService when you need the process scope instead. Before a subsequent
submit-form, the plugin removes its previous managed local copies so Camunda's
scope-based form writes reach the process as usual, then records the new local
copies before native lifecycle listeners run. Other pre-existing task-local
variables keep their normal native scope behavior.

Recording runs after authorization and validation, before the command's native
lifecycle events. Resolve/error/escalation retain normal Camunda events; they do
not acquire a completion event. Snapshot metadata, native copies, process writes
and task transitions share the engine transaction. Validation failures record
nothing; a later failure also restores any previous snapshot and local values.

For reliable delivery to MongoDB or other external systems, application code can
write an outbox entry in the same database transaction and deliver it after commit.
A direct external write in a listener cannot be rolled back by Camunda.
`submissionId` supports deduplication. The plugin does not install an outbox or a
MongoDB listener.

## Completed tasks and history

Runtime task-local variables disappear when the task ends. With history level
`audit` or `full`, retrieve the latest metadata by task id:

```java
HistoricVariableInstance metadata = historyService
    .createHistoricVariableInstanceQuery()
    .taskIdIn(taskId)
    .variableName("__jsonformsSubmission")
    .singleResult();
JsonFormsSubmissionSnapshot snapshot = objectMapper.readValue(
    (String) metadata.getValue(), JsonFormsSubmissionSnapshot.class);

for (String variableId : snapshot.getVariableInstanceIds().values()) {
  HistoricVariableInstance variable = historyService
      .createHistoricVariableInstanceQuery()
      .variableId(variableId)
      .singleResult();
  TypedValue value = variable.getTypedValue();
}
```

Two completed tasks updating the same process variable have independent task-local
records. The recorded variable-instance IDs locate the latest native values. Querying only
by task id plus variable name can return multiple historic instances when a field
is removed in one submission and reintroduced in another. Native file/history APIs expose file data without
embedding it in JSON.

The metadata variable holds the latest accepted submission for that task. Use
history level `full` to retrieve every metadata revision. To get an older value,
select its historic variable update by both variable-instance ID and revision,
rather than reading the instance's latest value:

```java
historyService.createHistoricDetailQuery()
    .taskId(taskId)
    .variableUpdates()
    .list(); // select HistoricVariableUpdate entries for the metadata variable name

// For a deserialized older metadata envelope and one of its variable names:
historyService.createHistoricDetailQuery()
    .variableInstanceId(snapshot.getVariableInstanceIds().get(name))
    .variableUpdates()
    .list().stream()
    .map(HistoricVariableUpdate.class::cast)
    .filter(update -> update.getRevision() == snapshot.getVariableRevisions().get(name))
    .findFirst();
```

Auditing does not change the application's history level or retention policy.
History cleanup removes these records along with other historic task data. The
native history APIs make them available for inspection or a Cockpit integration;
this feature does not add a custom Cockpit submission tab.

Native variable/history permissions govern access. Form read filtering does not
redact raw history APIs. Administrators with raw variable-write permissions can
edit local values and metadata; this is an application audit aid, not an immutable
or cryptographically verified audit log. The version-2 envelope replaces the
initial version-1 format that embedded JSON values. Existing version-1 historic
records remain readable as their original JSON, without native-copy identifiers.

## Engines configured without Spring

Create one `JsonFormsSubmissionAudit` with the enabled flag, metadata variable name
and exclusion list. Pass it to both
`JsonFormsParseListenerProcessEnginePlugin(audit)` and
`JsonFormsTaskServicePlugin(validateComplete, validateActions, audit)`.
Existing no-argument constructors leave auditing disabled.

Cleanup now checks the recorded variable-instance id before removing a prior managed
local copy. A different local instance under the same name is preserved. Native
engine revisions and historical value revisions have different update timing, so
current revision equality is not used to decide ownership. Corrupt metadata leaves
the transaction unchanged and names the task-local metadata variable an administrator
must inspect and remove to recover. This does not authenticate metadata against a
caller already authorized to edit raw task-local variables.
