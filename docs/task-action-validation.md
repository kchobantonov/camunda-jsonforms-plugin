# User task action validation

Enable the independent task command guards in `application.yaml`:

```yaml
camunda:
  jsonforms:
    require-schema: true
    validate-on-start: true
    validate-on-complete: true
    validate-on-task-actions: true
```

These properties default to false for compatibility. A user task must declare a
JSON Forms validator through its `jsonFormsValidator` extension property.
Tasks without a validator retain native behavior. `require-schema` rejects a
missing schema; malformed schemas always fail.

The action guard covers every TaskService overload of `resolveTask`,
`handleBpmnError` and `handleEscalation`, including native REST
`POST /task/{id}/resolve`, `/bpmnError` and `/bpmnEscalation`.
Authorization runs first. Validation runs in the same command context before
variables are stored or the task changes state. Invalid payloads return HTTP 400
with `validationErrors`; valid payloads keep native Camunda lifecycle behavior.

## One schema for every submission

The default validator applies the **same regular form JSON Schema** to submit,
complete, resolve, BPMN error and escalation. There is no separate action-schema
extension and no action-specific fallback. This also applies when the schema is
referenced by a `.form.json` definition.

Use ordinary schema composition (`if`/`then`/`else`, `allOf`, `oneOf`) and an ordinary
payload variable when different user choices need different fields. For example:

```json
{
  "type": "object",
  "properties": {
    "intent": { "type": "string", "enum": ["complete", "escalate"] },
    "approved": { "type": "boolean" },
    "reason": { "type": "string", "minLength": 5 },
    "requestId": { "type": "string", "readOnly": true }
  },
  "required": ["intent"],
  "additionalProperties": false,
  "if": { "properties": { "intent": { "const": "escalate" } } },
  "then": { "required": ["reason"] },
  "else": { "required": ["approved"] }
}
```

Declare root variable names and their type/mapping information in root
`properties`, then use conditional schemas to refine them. This matches how the
client loads, filters and encodes form variables. Validation sees only the submitted
map, not the accumulated process scope. Set `additionalProperties: false` to reject
unknown variables and `readOnly: true` to protect server-owned values. Required
fields must be present in the actual payload, including for without-data actions.

## Binding the same discriminator to the UI

A normal JSON Forms enum control renders the user's choice. Standard SHOW rules
can select the matching fields and buttons using that same variable:

```json
{
  "type": "VerticalLayout",
  "elements": [
    { "type": "Control", "scope": "#/properties/intent" },
    {
      "type": "Control", "scope": "#/properties/approved",
      "rule": {
        "effect": "SHOW",
        "condition": { "scope": "#/properties/intent", "schema": { "const": "complete" }, "failWhenUndefined": true }
      }
    },
    {
      "type": "Control", "scope": "#/properties/reason",
      "rule": {
        "effect": "SHOW",
        "condition": { "scope": "#/properties/intent", "schema": { "const": "escalate" }, "failWhenUndefined": true }
      }
    },
    {
      "type": "Button", "label": "Complete", "action": "camunda:complete",
      "rule": {
        "effect": "SHOW",
        "condition": { "scope": "#/properties/intent", "schema": { "const": "complete" }, "failWhenUndefined": true }
      }
    },
    {
      "type": "Button", "label": "Escalate", "action": "camunda:escalation",
      "params": { "escalationCode": "REVIEW" },
      "rule": {
        "effect": "SHOW",
        "condition": { "scope": "#/properties/intent", "schema": { "const": "escalate" }, "failWhenUndefined": true }
      }
    }
  ]
}
```

`camunda:submit`, `camunda:complete`, `camunda:resolve`, `camunda:error` and
`camunda:escalation` all send the current form data plus configured button
variables. Button variables take precedence. Each has a `-without-data` variant
that sends only configured button variables; those still need to satisfy the same
server schema. Error and escalation now include form data by default; use
`camunda:error-without-data` or `camunda:escalation-without-data` when retaining a
button-only payload is intentional.

The selected button/API endpoint determines the native operation. The discriminator
only selects payload validation and UI presentation; it does not switch endpoints
or have to match their names. A valid payload is accepted on any covered action.
Error/escalation codes and error messages remain native command metadata, outside
the variable schema. BPMN still determines event routing and configured error
variables. Hiding a button is presentation, while native authorization controls
who may invoke the operation.

Custom `JsonFormsValidator` implementations still receive
`validateAction(action, values, scope)` for task actions. Its default calls
`validate(values, scope)`, which is the shared-schema behavior above. An application
may override it for additional business rules. Returning false rejects the
operation. Validators should avoid external side effects because transactions
can roll back. Optional [submission auditing](submission-audit.md) records the
accepted payload and actual operation separately.

## Administrator access and anonymous demo limits

The guard applies to all callers, including Cockpit users invoking these actions.
Authorized administrators can still use native raw variable-editing routes.
These guards do not cover raw variable writes, message/conditional starts,
instance modification or restart APIs.

The demo combines a synthetic guest identity, native authorization and a REST
allowlist after authentication. Public definitions grant `TASK_WORK` rather than
broad `UPDATE_TASK`. Automatic task grants use
`defaultUserPermissionNameForTask: TASK_WORK`. Managed guest grants replace older
broad grants at startup. Private definitions remain inaccessible to guests.

`TASK_WORK` also allows resolve/error/escalation, so it needs the action guards.
Other native permissions (`UPDATE_VARIABLE`, `UPDATE`, `UPDATE_TASK_VARIABLE`,
`UPDATE_TASK`) can allow raw variable writes. The demo allowlist denies guest raw
task/process/execution/local-variable writes, uploads, message correlation,
modification, restart and direct starts. Complete and action endpoints are exposed
only while their respective guard is installed. Authenticated users retain native
engine permissions.

Other applications must install their own endpoint policy and ownership checks.
A shared guest identity does not isolate anonymous visitors' instances. Require
declared validators and strict schemas, and account for custom APIs, listeners and
plugins that write variables. Schemas intentionally permitting extra properties
allow those properties.

## Guarded lifecycle entry

With task-action validation enabled (also enabled by submission auditing), explicit
`resolve` requires a JSON Forms task to have pending delegation. Native authorization
runs first. Resolve cannot silently unclaim an ordinary task. A delegated submit-form
continues to use Camunda's native form lifecycle. Tasks without a declared validator
and applications that have not enabled the guard keep their native behavior.

With direct-start validation enabled, definitions declaring a start-form validator
must enter through their modeled start event. The plugin refuses start-before,
start-after and start-transition instructions, as well as synchronous/asynchronous
restart builders, on those definitions. Valid variables do not authorize skipping
intermediate activities. Definitions without a validated start form retain native
instruction/restart behavior. Administrative process modification and raw variable
APIs remain separate permission boundaries; the form validator is not a blanket
administrative API filter.

Definition resolution, validation and start share a command context. A guarded
start is pinned to the exact definition validated for that invocation; a concurrent
deployment cannot substitute a newer definition. A reused key-based builder resolves
the latest definition again on its next invocation.
