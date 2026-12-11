# Form resource definitions

Use `?deployment=forms/request.form.json` or `?path=/forms/request.form.json`
to select a definition. A key selecting `forms/request` still loads the existing
`.schema.json`, `.uischema.json`, optional `.uischemas.json`, `.i18n.json` and
`.uidata.json` siblings. A nearby `.form.json` never overrides that legacy key.

Definitions follow the JSON Forms editor's top-level model and `resources` map:

```json
{
  "resources": {
    "schema": "models/request.json",
    "uischema": "views/request.json",
    "i18n": "messages/request.json"
  },
  "data": { "label": "Initial value" },
  "config": { "trim": false, "restrict": true }
}
```

Portable parts are `schema`, `uischema`, `data`, `uischemas`, `config`, and `i18n`.
Each can be inline or referenced, never both. `uidata` remains a Camunda extension
and can also be inline or referenced. Unknown inline metadata is preserved in the
server's resolved model; unknown resource-map keys are rejected. On disk use
`i18n`, not `translations`; the client adapts it to the existing translation API.

References are relative JSON filenames inside the definition's directory,
including subdirectories and `./`. Absolute URLs/paths, backslashes and `..`
segments are refused, matching the editor's file-reference boundary. Parts must
use separate files and cannot reference the definition itself. Invalid JSON,
conflicts and missing referenced files fail runtime loading; unlike an editor
that can leave a new file undefined, a deployed runtime never silently falls back
to a different file. An explicit definition needs a schema for the Camunda client;
its UI schema can be absent, allowing the renderer's generated layout.

The same resolver supplies the server's deployed-form response, submission schema
and form-variable read filtering. Both deployed and filesystem definitions work.
Clients can also read path files or deployment resources individually when the
one-call deployed-form endpoint is unavailable. Inline schema identifiers remain
intact. This resource map selects form parts; it does not promise arbitrary
network fetching of external JSON Schema references.

Model `data` supplies initial values for declared readable properties. Values
returned by the engine take precedence; an explicit cleared engine variable does
not resurrect a file default. Renderer settings supply defaults; model configuration overrides those defaults,
and host `config` overrides both, as described in the web-component API. A file cannot
grant script/template-evaluation trust: the host must explicitly enable that
capability. Host configuration and per-element state stay isolated.

Server schemas support Draft 4, 6, 7, 2019-09 and 2020-12; Draft 7 remains the
default. Access annotations and read redaction apply to each registered dialect.
The client selects its renderer library's 2020-12 validator for explicit 2020-12
schemas, otherwise its existing Draft 7 profile. A backend capability does not
prove that the frontend implements every keyword or renderer for it. Form authors
should choose the shared feature set needed for their UI.

A validator with no schema retains the compatibility warning/pass policy unless
`camunda.jsonforms.require-schema=true`. Strict mode raises a server configuration
error before writing. Broken JSON or missing explicitly referenced resources fail
regardless of that property. Form-variable reads always require a usable schema;
strict submission mode does not widen the routes protected by read filtering.

Task resolve, BPMN error and escalation use the same regular form schema as submit
and complete. Use a payload discriminator with standard schema conditionals and UI
rules when user choices need different fields; see [task action validation](task-action-validation.md).

[Submission auditing](submission-audit.md) can preserve the accepted task payload
separately from accumulated process variables, with field exclusions and native
history support.

## Resource authority and defensive reads

The client asks the engine's deployed-form endpoint first for both deployment and
path keys. Explicit `.form.json` definitions are resolved by the server; their
resource references are not followed independently by the browser. A missing or
failed server response for such a definition is surfaced. Deploy a matching server
plugin when using this format. Ordinary sibling-resource keys retain direct path/
deployment fallback for unsupported endpoints and transient gateway failures;
authorization failures and engine configuration errors are not silently bypassed.

Client data and returned variable descriptors receive defensive nested writeOnly
redaction. This client pass conservatively redacts alternative branches and withholds
values for unsupported dynamic/external references or applicators. It can hide more
data than the server's data-dependent annotation evaluator. It is a defense for
fallback/initial data, not an independent replacement for server read authorization.

Form-key query parameters are serialized with UTF-8 encoding. Resource paths are
absolute URL paths when using `path`; keys naming both `path` and `deployment` are
rejected consistently.
