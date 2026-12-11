# Specification: Svelte shadcn UI migration, form enforcement and workflow web components

Status: **proposed migration plan**, reviewed against this repository and the
sibling `jsonforms-svelte` checkout on 2026-12-04. Implementation branch:
`feat/svelte-shadcn-webcomponents`.

The original behavioural reference comes from a CIB seven implementation using
React and Ant Design. It supplies requirements, not UI code, engine-specific
proof, or a toolchain to copy. This project targets Camunda 7 and MUST migrate
all its UI to the current Svelte JSON Forms shadcn implementation. Preserve the
server contracts below, and verify engine assumptions against Camunda's own
tests. Do not introduce React or Ant Design.

The migration uses the current local Svelte packages first. Switching to their
published release happens only after the integration has been reviewed and the
renderer packages have been released. Building this branch MUST NOT publish
packages or trigger the sibling project's release workflow.

The key words MUST, MUST NOT, SHOULD and MAY are used as in RFC 2119.

## Contents

0. [Migration architecture and delivery](#0-migration-architecture-and-delivery)
1. [Scope and current state](#1-scope-and-current-state)
2. [Server: where a submission is enforced](#2-server-where-a-submission-is-enforced)
3. [Server: the validator](#3-server-the-validator)
4. [Server: the REST error response](#4-server-the-rest-error-response)
5. [Server: read protection](#5-server-read-protection)
6. [Application recipe: who may call `/engine-rest`](#6-application-recipe-who-may-call-engine-rest)
7. [Client: shared form core](#7-client-shared-form-core)
8. [Client: the single-form element and Camunda integrations](#8-client-the-single-form-element-and-camunda-integrations)
9. [Client: the workflow element](#9-client-the-workflow-element)
10. [What must not regress](#10-what-must-not-regress)
11. [Decisions taken in this document](#11-decisions-taken-in-this-document)
12. [Open items](#12-open-items)
13. [Acceptance checklist](#13-acceptance-checklist)

---

## 0. Migration architecture and delivery

### 0.1 Reference and toolchain

Use `../jsonforms-svelte` as the development reference, especially its root
`package.json`, `pnpm-workspace.yaml`, `webcomponent-vite.ts`, shadcn base and
extended renderer packages, and shadcn web-component package. Record the exact
source commit when reviewing that reference. Builds consume the published `2.0.0`
renderer releases and do not require that sibling checkout.

Keep UI tests in `tests/` beside each package's `src/`, never inside `src/`.

Match its current toolset: Node 22.22, pnpm 10.28.2, Svelte 5, TypeScript,
Vite Plus (`vp`), Tailwind CSS 4, shadcn-svelte/Bits UI, svelte-check, ESLint for
Svelte, `vp lint`/`vp fmt`, Vitest and Playwright browser tests. These versions
are a snapshot of the local reference, not an instruction to fetch latest.
Keep one pnpm catalog and lockfile, align JSON Forms core and Ajv across all
packages, and update Maven's Node/pnpm properties with the UI toolchain. Do not
copy the reference project's Changesets, release groups, Pages deployment,
renderer synchronization machinery, or automatic npm publishing.

### 0.2 Package boundaries and the two elements

Retain `plugin-ui` as the UI workspace, with these responsibilities:

| Package | Responsibility |
| --- | --- |
| `packages/camunda` | Framework-independent TypeScript: REST, resources, variable mapping, validation error classification, workflow resolution and driver. No Svelte, DOM rendering or renderer dependency in its public core. |
| `packages/camunda-jsonforms-ui` | Shared Svelte form view, Camunda Button/action adapter, per-element state, shadcn integration, both custom-element shells and browser registration entries. |
| `apps/demo` | UI development harness and workflow demo; uses the same components and renderers as the embedded integration. No second renderer implementation. |

The public elements are exactly `<camunda-jsonforms-form>` for a single start/task
form, including the existing Camunda webapp integration (§8), and
`<camunda-jsonforms-workflow>` for starting/resuming and progressing a process
(§9). The workflow shell uses the same form view and action adapter. Registering
both must not register an extra generic JSON Forms element as a side effect.
Import the Svelte form/renderer libraries directly rather than nesting an
independent generic form web component and duplicating its state.

The existing webapp files are under `camunda/app/tasklist` and
`webjars/forms/jsonforms.html`: this is Tasklist integration. Preserve it.
Cockpit integration is also required (§8.6). Use the replacement single-form
element there, while retaining the existing Tasklist embedding unchanged in
its host lifecycle. The standalone workflow demo is a separate page (§9.7).

### 0.3 Consume published renderer releases

Use published npm release `2.0.0` for every renderer dependency:

- `@chobantonov/jsonforms-svelte`;
- `@chobantonov/jsonforms-svelte-extended`;
- `@chobantonov/jsonforms-svelte-shadcn`;
- `@chobantonov/jsonforms-svelte-shadcn-extended`;
- `@chobantonov/jsonforms-svelte-renderer-common`.

Pin the releases in `plugin-ui/pnpm-workspace.yaml` and use `catalog:` in package
manifests. Commit their registry resolutions and
integrities in the pnpm lockfile. CI, Maven and Docker must build from this checkout
with frozen dependency installation; they must not require sibling source builds,
locally packed renderer archives or path overrides. Keep app-owned shadcn primitives
and their provenance separately from the released renderer implementation.
Verify upgrades with type checks, browser tests, distribution packing and Camunda
integration checks. No renderer source is copied into this repository as a build input.

### 0.4 Distribution and Maven integration

Deliver self-hostable browser ES modules: `camunda-jsonforms-form.js`,
`camunda-jsonforms-workflow.js`, from separate packages whose folder, npm name
and fixed tag match: `camunda-jsonforms-form` and `camunda-jsonforms-workflow`. Loading either default entry registers its own tag;
loading both must be safe. Follow the reference build's relative asset URLs,
bundled Svelte/renderers, injected shadow-root CSS and production environment
constants. Hosts need no frontend build or Svelte runtime.

The reference web component is **not a literal single file**: its entry loads
`chunks/` and `assets/`. The initial distribution therefore includes the full
`dist` tree, including optional editor workers/fonts/styles. Document this
clearly. A strict one-file bundle, if required, needs a separate build profile
and acceptance test; copying only an entry file is insufficient.

Keep the existing Maven resource location under
`webjars/camunda/app/tasklist/scripts/jsonforms`, copying the complete output tree.
Update the Tasklist loader to load an ES module, await element registration,
and preserve relative chunk/worker loading from that deployed location.
Synchronize the parent `frontend.camunda.build.path` and plugin copy rules if
output locations change. Ordinary Maven build/deploy must not publish npm
packages; remove or explicitly gate existing `pnpm-publish` and automatic UI
version synchronization. Java plugin release behaviour otherwise stays intact.

Also prepare npm-consumable artifacts with explicit exports for registration,
`./define`, declarations and distributable assets. `pnpm pack` and consumer
smoke tests are in scope; actual publication is a later explicit action.
No local paths or unresolved `workspace:` references may remain in a consumer
package. Document that npm consumers self-host the complete asset tree.

### 0.5 Styling, templates and compatibility

Use the current shadcn renderer base and extended registries and cells, adding
only the Camunda action renderer. Follow the current Svelte extended-spec
contracts for templates, dynamic values, actions, translation and security.
Do not port Vue template compilation or emulate its runtime.

Keep each element's Ajv, locale, theme, configuration, errors, abort controllers
and workflow state isolated. Use shadcn `mode` (`system`/`light`/`dark`), `theme`
and `designSystem`, plus `rtl`/direction and custom styles. Keep legacy `dark`
only as a documented adapter to `mode`, with explicit `mode` winning.
`vuetify-options`, Vue component markup, icon names and framework-specific CSS
are intentionally replaced; they are not compatibility promises.

Templates MUST use the current Svelte extended renderer's supported template
language, context and trust gates; serialised Svelte source is not compiled at
runtime. Preserve access to Camunda metadata through the form host's context
or external bridge, including variables, configuration and uidata. Convert
all demo templates and action scripts to that contract. Document any context
aliases retained for hosts, and update expressions where the current template
language differs. Use the renderer's trust capability for trusted dynamic
functions; a JSON boolean MUST NOT grant that capability.

Compile Tailwind/shadcn styles into the shadow root; support runtime-rendered
template content through documented styles/tokens rather than assuming
Tailwind scans deployed JSON. Verify dialogs, popovers, selects, date pickers,
tooltips, focus, keyboard navigation and portals inside the correct element.
Keep same-origin assets and CSP nonce support; verify under the actual Camunda
webapp CSP rather than assuming inline style injection is permitted.

The generic Svelte element uses object event details; the Camunda adapter MUST
translate them to this project's existing array details and callback lifecycle
(§8.3), without duplicate native `change` events reaching hosts as form changes.

### 0.6 Demo conversion and delivery order

Convert **all** shipped form families: Quickstart, Loan, invoice and job.
Inventory `.schema.json`, `.uischema.json`, `.uischemas.json`, `.uidata.json`,
`.i18n.json`, `.actions.js`, embedded HTML, presets and UI examples. Preserve
business schemas, process keys, form-resource paths, translations and variable
mapping unless a separately documented contract change requires otherwise.
Replace framework-specific options, templates, theme actions, icons, layout
classes and descriptions with current shadcn/extended-spec equivalents.

The job demo must still exercise language and theme switching, custom layouts,
registries and actions; invoice must retain file download links; Loan and
Quickstart must retain their dynamic templates and validation. Add the workflow
demo in §9.7, using the same converted form resources. Document the actual
supported options rather than mechanically renaming framework option objects.
Active demo resources and user-facing setup examples must contain no obsolete
Vue/Vuetify markup, APIs or dependency instructions.

Deliver in reviewable stages on the migration branch:

1. Toolchain, published renderer dependencies and core extraction; preserve conformance tests.
2. Shared Svelte form and single-form element, then real Tasklist and Cockpit integrations.
3. Workflow resolver/driver and second element, including cancellation and retry tests.
4. Complete demo conversion and workflow demonstration.
5. Standalone/npm packaging, full browser and Camunda verification, integration review.
6. Later: consume the separately released Svelte shadcn packages and verify again.

Server requirements below remain part of the target, but several are already
implemented. Audit and retain them rather than reimplementing from the copied
baseline. Record test evidence before marking any acceptance item complete.

---

## 1. Scope and current state

The goal is that **a form's JSON Schema is the contract for the variables that
reach a user task or a start event, whichever route they take**, and that a
form's `writeOnly` values are never handed back to a reader. On the client, the
single-form element gains a few missing pieces, and a second element is added
that drives a whole process: start form, then each task form, until the
process ends.

| Area | This project today | Required by this spec |
| --- | --- | --- |
| `submitTaskForm` validation | Yes (form handler) | Keep |
| `TaskService.complete` validation | Yes, opt-in (`camunda.jsonforms.validate-on-complete`) | Keep, document as required for enforcement (§2.3) |
| `submitStartForm` validation | Yes (form handler) | Keep |
| Every other way of starting a process | **Not validated** | New: `JsonFormsRuntimeService` (§2.4) |
| All schema errors reported, AJV-style `params` | Error conversion and `params` already present; exception message still first-only | Retain conversion; aggregate exception message (§3.4) |
| Locale-aware messages | No request-specific locale configured | New (§3.5) |
| Compiled schema cache | Deployment LRU and eager initialization already present | Verify/retain (§3.6) |
| Nullable properties | Schema-aware null handling already present | Reconcile client/server (§3.7) |
| Binary values | Non-mutating empty-string placeholder for binary streams | Keep tested behaviour (§3.8) |
| REST error mapping | One cause level | Change (§4) |
| `writeOnly` read filter for task form variables | Yes (`JsonFormsReadFilter`) | Keep; extend to start-form variables (§5) |
| Single-form element | `<camunda-jsonforms-form>` (legacy UI) | Replace rendering with Svelte shadcn; preserve Camunda host contract (§0, §8) |
| Workflow element | None | New (§9) |

---

## 2. Server: where a submission is enforced

### 2.1 Principle

A form with a JSON Forms validator declares the variables its task or start
event accepts. **Any engine API that writes variables as part of completing that
task or starting that definition MUST run the same validation as the form's own
submit route**, and MUST refuse the operation (no task completed, no instance
created) when validation fails. A route that skips validation is a bypass of
the form, not a convenience.

### 2.2 Routes

| Route | Java API | Enforced by | State |
| --- | --- | --- | --- |
| `POST /task/{id}/submit-form` | `FormService.submitTaskForm` | `JsonFormsFormHandler` (parse listener wraps the task form handler) | exists |
| `POST /task/{id}/complete` | `TaskService.complete(id[, vars])`, `completeWithVariablesInReturn` | `JsonFormsTaskService` | exists, opt-in |
| `POST /process-definition/{id or key}/submit-form` | `FormService.submitStartForm` | `JsonFormsFormHandler` (parse listener wraps the start form handler) | exists |
| `POST /process-definition/{id or key}/start` | `RuntimeService.startProcessInstanceBy*`, `createProcessInstanceBy*` builder incl. start instructions and `executeWithVariablesInReturn` | `JsonFormsRuntimeService` | **new** |
| `POST /task/{id}/resolve`, `/bpmnError`, `/bpmnEscalation` with variables | task work | opt-in action guard | `camunda.jsonforms.validate-on-task-actions`; [shared form schema](task-action-validation.md) |
| `PUT`/`POST /task/{id}/variables`; instance modification and restart | various | none | open item (§12) |
| Message and conditional starts | `correlateMessage`, `evaluateConditional` | none, deliberately | out of scope (§12) |

JSON Forms validation is enabled only through the `jsonFormsValidator` extension
property. The form handler validates submissions once before delegating to the
native form handler; other guarded routes invoke the same property validator.

### 2.3 `TaskService.complete` (existing, keep)

`JsonFormsTaskService` validates before delegating to the engine. It runs a
separate command, finds the `TaskEntity` (if missing, it does nothing and lets
the engine raise its own not-found), and calls `validate(submitted, task)` when
the task's form handler is a `JsonFormsFormHandler`. It does **not** reroute the
call through `submitTaskForm`, so form-field history is unchanged.

Keep the existing opt-in `camunda.jsonforms.validate-on-complete` and its test.
Change the documentation: with it off, `POST /task/{id}/complete` completes a
JSON Forms task with any variables at all, so the README MUST say that an
application relying on the schema for integrity has to set it to `true`.

### 2.4 `JsonFormsRuntimeService` (new)

**Behaviour.** A process definition whose start event has a JSON Forms
validator can only be started with variables that form accepts, however the
start is made. A definition without a start form, or whose start form has no
JSON Forms validator, starts exactly as before.

**Design.**

- `JsonFormsRuntimeService extends RuntimeServiceImpl` overrides
  `createProcessInstanceById(String)` and `createProcessInstanceByKey(String)`.
  Every start API in `RuntimeService`, including the plain
  `startProcessInstanceByKey/Id` overloads, goes through one of these.
- Each returns the engine's own `ProcessInstantiationBuilderImpl`, constructed
  with a wrapping `CommandExecutor`. The wrapper intercepts execution of
  `StartProcessInstanceCmd` **and** `StartProcessInstanceAtActivitiesCmd` and,
  immediately before delegating, calls `validateStart` with the
  builder's current variables and command context. Instruction-scoped and local
  variables MUST also be validated; `builder.getVariables()` alone omits them.
  Intercepting the command, not the builder methods, is what covers `startBeforeActivity(...)`, `startAfterActivity(...)`
  and `executeWithVariablesInReturn()`.
- `validateStart` runs inside the start command's context (updated by the
  implementation review to keep validation and the write together):
  - Find the definition through the deployment cache, by id, or by key with or
    without tenant id. An expected not-found or
    authorization outcome must retain the engine's normal error semantics. Do
    not catch arbitrary `ProcessEngineException` and continue starting: schema,
    deployment-cache and infrastructure failures must not disable validation.
  - If `definition.getStartFormHandler()` is a `JsonFormsFormHandler`, call
    `validate(submittedVariables, startEventScope(definition))`.
- `startEventScope(definition)` is a transient `ExecutionEntity` that is never
  inserted: `processDefinition` set, `activity = definition.getInitial()`. The
  validator reads the form key from `getBpmnModelElementInstance()` (the
  `StartEvent`) and resolves `${bean}` expressions against it.
- `FormService.submitStartForm` does **not** pass through this service, so a
  start form submitted through its own route is validated exactly once.
- `JsonFormsRuntimeServicePlugin.preInit(cfg)` sets
  `cfg.setRuntimeService(new JsonFormsRuntimeService())`.

**Wiring.** Register the plugin in `spring/JsonFormsPluginConfig` like the task
service plugin: `@ConditionalOnMissingBean`, gated by a new property
`camunda.jsonforms.validate-on-start` (default `false`, for the same
compatibility reason as `validate-on-complete`). Document both properties
together, and that without them the schema is enforced on the `submit-form`
routes only.

**Tests** (port as `JsonFormsRuntimeServiceTest`, engine-level):

- a refused start creates no process instance and reports the failing path;
- an accepted start runs the validator exactly once;
- undeclared variables are refused;
- a start with no variables fails on the schema's `required` properties;
- every way of starting is covered: `startProcessInstanceById`, the builder with
  `executeWithVariablesInReturn`, and the builder with `startBeforeActivity`;
- `submitStartForm` validates once, not twice;
- a definition without a start form starts with any variables;
- without the plugin, the same refused start is accepted (proves the test
  exercises the plugin, not something else).

Plus one REST test: `POST /process-definition/key/{key}/start` with an invalid
body answers **400** with `validationErrors` and creates no instance.

### 2.5 Declaring the validator

Declare the whole-submission validator using `camunda:properties` inside the start
event or user task's `bpmn:extensionElements`:

```xml
<camunda:properties>
  <camunda:property name="jsonFormsValidator" value="${jsonFormsValidator}" />
</camunda:properties>
```

This is the only supported JSON Forms validator declaration. Existing form-field
constraint declarations must be replaced with this property before redeployment.
Native Camunda field validation remains separate and does not enable the JSON
Forms guards or submission audit.

---

## 3. Server: the validator

`DefaultJsonFormsValidator` keeps networknt `json-schema-validator` 2.x (the
Jackson 2 line; 3.x needs Jackson 3). Everything below is additive to the
current implementation unless it says "change".

### 3.1 Order of work

1. If the scope's form key is null or not a JSON Forms key, return valid.
2. Load the schema (§3.6). A missing schema logs a warning naming the form key
   and the fact that the submission was **not** validated, then returns valid
   by default. With `camunda.jsonforms.require-schema=true`, reject the write
   as a server configuration error instead.
3. Build the submission object from the submitted variables (§3.7, §3.8).
4. Validate against the schema in the **write** access context.
5. If there are schema errors, throw `JsonFormsValidatorException` carrying
   **all** of them (§3.4). Stop.
6. Only then run `additionalValidations` (§3.9). A rule there may therefore rely
   on the data being schema-valid.

### 3.2 Drafts and access keywords (keep)

Use `JsonFormsSchemaValidation` for drafts 4, 6, 7, 2019-09 and 2020-12,
with draft 7 as the default. `readOnly` and `writeOnly` assert only when their
value is the boolean `true` in every registered draft. Preserve the existing
access-context tests and exercise modern-draft keywords independently of the
client's renderer capabilities. The installed library's false-annotation
workaround remains until a fixed dependency is adopted.

### 3.3 `required` with `readOnly` (keep this project's rule)

This project enforces `required` even for an absent property marked
`readOnly` or `writeOnly` (Everit semantics, pinned by
`ReadWriteContextTest.requiredRemainsIndependentOfAccessAnnotationsInBothContexts`).
networknt's stock validator skips such a property in a write context. **Keep
this project's rule** and say so in the README: a form must not mark a property
both `required` and `readOnly` unless the process supplies it some other way.

### 3.4 Errors: every one, AJV-shaped (already present; verify)

The client places server errors on fields by `instancePath`, the same way it
places Ajv errors. So the server's error objects MUST look like Ajv's.

For each networknt `Error`:

| Field | Value |
| --- | --- |
| `keyword` | `error.getKeyword()` |
| `instancePath` | `error.getInstanceLocation().toString()`; the root is `""` (no `#`, no leading `/`) |
| `schemaPath` | `"#" + fragment` of the schema location; the whole location only when it has no fragment |
| `params` | `required` → `{ "missingProperty": "<name>" }`; `additionalProperties` → `{ "additionalProperty": "<name>" }` (both from `error.getProperty()`); otherwise `{}` |
| `message` | the library's message; never blank: fall back to `does not satisfy "<keyword>"`, then `is not valid` |

`required` and `additionalProperties` errors sit on the **parent** object's path
with the property in `params`, exactly as Ajv reports them; do not move them to
the child path. The client relies on that to put a "required" message on the
right control.

The exception message MUST describe every error, one per entry, as
`#<instancePath>: <message>` joined with `"; "`, so a log line names all
failures, not the first.

Keep this project's better paths for values that cannot be validated: a
malformed JSON variable and an object variable not serialized as
`application/json` are reported at `"/" + escapedName` (JSON Pointer escaping,
`~0` and `~1`), with the existing messages.

### 3.5 Messages in the caller's language (new)

- Pass the locale to networknt per call: `schema.validate(node, ctx ->
  ctx.executionConfig(c -> c.readOnly(true).locale(locale)))`.
- The locale is the request's, from Spring's `LocaleContextHolder` (Spring's
  request filter puts `Accept-Language` there for the thread the engine
  validates on). With no locale context, use `Locale.ENGLISH`. **Never** the
  JVM default: a server whose default is German must still answer an English
  caller in English.
- The installed networknt 2.0.8 artifact ships English and many translations,
  including German. Use its bundled languages; ship `jsv-messages_<lang>.properties`
  for additional supported languages (including Bulgarian), at the classpath root
  under networknt's base name.
- Add a test per bundle that **its key set equals networknt's
  `jsv-messages.properties`**, so a library upgrade that adds a message fails
  the build instead of silently falling back to English.
- Caveat to handle: networknt loads bundles with the default
  `ResourceBundle.Control`, which tries the JVM default locale before the base
  bundle. Either set `-Duser.language=en` in deployment guidance or pass a
  `Control` that disables the fallback, and test an English request on a
  non-English JVM.

`additionalValidations` messages follow the same locale (§3.9).

### 3.6 Compiled schema cache (already present; verify)

The current validator already caches deployed schemas. Preserve and verify the
following contract; path-based forms remain reloadable during development.

- Cache `LoadedSchema(JsonNode json, Schema compiled)` in a synchronized,
  access-ordered LRU map (512 entries is ample).
- `protected String schemaCacheKey(String formKey, String deploymentId)`:
  `deploymentId + '\n' + deploymentLocation` for a `?deployment=` key; **`null`
  (do not cache) for a `?path=` key**, because path forms are the edit-on-disk
  development mode and an edit must show on the next submit.
- Call `schema.initializeValidators()` when caching, so a broken schema fails at
  first load rather than half-way through a validation.
- A subclass whose `getSchema` can return different schemas for one form key and
  deployment MUST override `schemaCacheKey` to return `null`. Say so in its
  javadoc.
- Tests: a deployed schema is loaded once across two submissions; a path schema
  is read every time.

### 3.7 `null` versus absent (already present; reconcile)

The current validator already distinguishes schema-admitted nulls from absence.
Reconcile that behaviour with client typed nulls (§7.3) and retain tests for
required nullable properties (`"type": ["string", "null"]`).

When building the submission object:

- A `null` value (plain or typed) is put into the object as JSON `null` **only
  if the property's schema admits null**; otherwise it is left out (absent), as
  today.
- The client null-preservation check MUST match the current server, including
  local `$ref` and `allOf` cases already pinned in `SubmissionValidationTest`.
  Full schema validation still applies after preserving null: finding a
  nullable branch does not bypass intersecting constraints. The basic explicit
  null declarations are: `type` is `"null"` or an array
  containing `"null"`; `enum` contains `null`; `const` is `null`; any `oneOf` /
  `anyOf` branch admits null (recursively).

This is the same test the client uses when reading (§7.3); the two must agree.
Tests: a required nullable property submitted as `null` is accepted on both
`submit-form` and `complete`; a typed null against a non-nullable property is
still an absence (and so fails `required` if required); a null `String`
variable is stored as a `String`, not as `Json`.

### 3.8 Binary values (keep current tested behaviour)

Keep the existing non-mutating empty-string placeholder for streams declared
with binary format, including local `$ref` and nullable string schemas. Never
consume a stream during validation. Preserve the wrong-type rejection and
repeated validation against a cached schema in `SubmissionValidationTest`.
Do not replace this tested behaviour with the reference's BinaryNode/POJO
proposal during a UI migration. File content/size validation remains an
application responsibility; the placeholder does not inspect bytes.

### 3.9 `additionalValidations` (keep the signature)

Keep this project's hook signature `additionalValidations(Schema schema,
ObjectNode submission)`. Document:

- it runs only after the schema passes;
- it MUST NOT modify the schema (the compiled schema is shared through the
  cache);
- it reports failures by throwing `JsonFormsValidatorException` with error
  objects shaped as in §3.4, each on the `instancePath` of the field it is
  about, **all** failures together;
- messages SHOULD be localized with the same locale as §3.5 (for example a
  `ResourceBundleMessageSource` with `setFallbackToSystemLocale(false)`).

A validator rule that should not fire for a field the form shows read-only
should check the field's schema for `readOnly: true` and skip it.

### 3.10 Transient variables

Validation runs on the submitted values whether or not they are transient. Add
the two tests: a transient value is still validated; an undeclared transient
value is refused.

---

## 4. Server: the REST error response

`JsonFormsValidatorExceptionDto` keeps its shape:

```json
{
  "type": "JsonFormsValidatorException",
  "message": "#/age: must be >= 18; #: required property 'name' not found",
  "validationErrors": [
    { "keyword": "minimum", "instancePath": "/age", "schemaPath": "#/properties/age/minimum", "params": {}, "message": "must be >= 18" },
    { "keyword": "required", "instancePath": "", "schemaPath": "#/required", "params": { "missingProperty": "name" }, "message": "required property 'name' not found" }
  ]
}
```

**Change:** `JsonFormsRestExceptionHandler` MUST find the validation failure
anywhere in the cause chain, not only as the direct cause. The engine wraps
exceptions differently per route (a start through the runtime service adds
layers that `submit-form` does not). Walk `getCause()` with an identity set
guarding against cycles; the first `JsonFormsValidatorException` found wins.
Answer **400** with `application/json`. Anything without one goes to the
engine's normal mapping. Keep the existing logging of the failure.

Tests: direct cause; nested cause; the body carries all errors; an unrelated
failure keeps the engine's mapping; a chain with no match; a cyclic chain
terminates; the first match wins.

### 4.1 Suspension, availability and write outcomes

Keep validation errors separate from engine lifecycle and infrastructure errors.
Use standard authorized definition/instance/task reads for lifecycle state;
no new status endpoint is required merely to discover suspension. Retain
Camunda's normal REST status/body for unrelated failures. Do not classify a
localized message by substring or map every 400/409/500 to suspension.

First implement HTTP contract tests against this project's Camunda 7.24.0:
start form and direct start on a suspended definition; submit/complete on a
suspended instance or task; definition-only suspension with an existing active
instance; suspension between a successful state read and a write. Record the
actual status, body, exception type and transaction result for each route.
The UI adapter derives stable lifecycle codes from authorized state checks
and any verified engine code/type. If a machine-readable server extension is
needed after these tests, keep it additive and scoped to verified suspension
exceptions; leave the validation DTO and unrelated mappings intact.

An accepted submit is followed only by next-step resolution. A failed or lost
response with an uncertain commit MUST NOT be automatically replayed. Report
`outcome: 'unknown'` and offer a state refresh/reconciliation. Task existence
alone does not prove a start was not committed. Do not offer an automatic
start retry when there is no returned instance id and commit is uncertain.

### 4.2 Backend review baseline and required changes

The UI replacement does not remove the server work. Review status at this
branch's baseline:

| Area | Evidence in this checkout | Required work |
| --- | --- | --- |
| Validation declarations | `JsonFormsFormHandler` supports the `jsonFormsValidator` extension property only | Test start/task routes and exactly-once validation |
| Complete enforcement | `JsonFormsTaskService` and conditional Spring bean already exist | Retain opt-in; verify suspension/authorization behaviour and typed/transient overload coverage |
| Start enforcement | No runtime-service wrapper/plugin/property exists | Implement §2.4 after proving Camunda 7.24 overload coverage and tenant/authorization semantics |
| Error conversion | Validator already produces all errors and AJV `params` | Retain; aggregate `JsonFormsValidatorException` message, which currently uses only the first error |
| REST mapping | `JsonFormsRestExceptionHandler` inspects only the direct cause | Implement cause-chain handling and real HTTP tests (§4) |
| Locale | No request locale supplied to networknt | Implement §3.5, including actual Jersey request locale propagation; do not assume a Spring MVC locale filter covers Jersey |
| Cache/null/files | Existing cache and submission tests cover local refs, nullable composition and unread streams | Retain these stronger contracts; reconcile client vectors, avoid reference-driven regression |
| Form-variable reads | `JsonFormsFormService` overrides task reads, not start reads | Add start filtering; prove storage safety and conditional selector completeness |
| Schema read failure | Task resource loading currently catches IO errors or returns original variables for an unusable schema | Define and test failure policy: a declared form with unreadable/invalid schema must not return unfiltered secrets; distinguish this from the existing missing-schema submission policy (§3.1) |
| Demo authentication | Basic-only `/engine-rest` filter and localhost CORS currently exist | Implement and test the session/anonymous recipe only in the demo, preserving webapp auth and clearing identities |
| Deployment | `processes.xml` has no explicit `isDeployChangedOnly=false`; extra resource suffix is only `json` | Include migrated action scripts/assets and complete form bundles; prove editing a form updates the deployed definition's resources |
| Cockpit | No Cockpit plugin registration/resources currently exist | Add frontend plugin integration and required Java service registration/static packaging; no alternative business API |

The existing separate validation command before `complete` is not proof of
atomicity with the subsequent engine write. Test authorization, suspension,
rollback and concurrency without claiming the preflight replaces engine
checks. Custom validators must remain free of side effects.

---

## 5. Server: read protection

### 5.1 What exists (keep)

`JsonFormsReadFilter`, applied in `JsonFormsFormService` to
`getTaskFormVariables` (REST `GET /task/{id}/form-variables`), is the right
design and stays:

- it evaluates the schema with annotation collection, so `writeOnly` is found
  through `$ref` (including recursive), `if/then/else`, `anyOf` / `oneOf`,
  `patternProperties`, `additionalProperties` and tuple items;
- conditions are evaluated against **all** of the task's form variables, even
  when the caller asked for a subset;
- non-JSON object values are removed outright;
- it fails closed (`BadUserRequestException`) when a value cannot be parsed;
- after pruning, variables not declared in the root `properties`, or declared
  `writeOnly: true`, are removed.

### 5.2 Storage-safety rules (add as tests)

The filter returns copies; the engine's stored values MUST be untouched. Pin
these, which the current tests do not all cover:

- reading `form-variables` twice, serialized and deserialized
  (`deserializeValues=true|false`), leaves the stored variables byte-identical;
- the variable's type is preserved (`Json` stays `Json`; a JSON `Object` stays
  `Object` with the same `objectTypeName`);
- a variable with nothing to strip is returned as the same value instance;
- the top-level pass iterates **variable names only** and never calls
  `getValue()` on an entry it is about to drop: an undeserialized `ObjectValue`
  whose class is not on the classpath throws on `getValue()`.

A worked fixture for the tests: top-level `password` (`writeOnly`) removed;
undeclared `internal` removed; `profile.pin` and `profile.card.cvc` removed two
levels down; `contacts[*].token` removed from every array element;
`settings.apiKey` removed from an `application/json` `ObjectValue`; `address`
returned exactly as stored.

### 5.3 Start-form variables (new)

Apply the same filter to `FormService.getStartFormVariables` (REST
`GET /process-definition/{id or key}/form-variables`), using the start event's
form key and the definition's deployment. Same tests, for a start form.

### 5.4 What is not protected (document it)

The filter protects the **form** routes. The engine's raw variable routes
(`/task/{id}/variables`, `/process-instance/{id}/variables`,
`/variable-instance`, `/history/variable-instance`, the map returned by
`completeWithVariablesInReturn` and by `submitTaskForm`) are not filtered, and
filtering them is an open item (§12). The README MUST say so, and §6.4 says what
an application has to do about it meanwhile.

### 5.5 Form resources

Deployed form resources are read without an authorization check of their own;
access is already gated by the engine's deployed-form commands (READ on the task
for a task form, READ on the definition for a start form). Keep that, and keep
`.uidata.json` in the bundle.

---

## 6. Application recipe: who may call `/engine-rest`

This is **application configuration, not library code**. Put it in the demo and
in a README section, so that an application exposing forms to anonymous or
mixed users has a correct starting point. It is what the workflow element (§9)
needs when some processes are public and some are not.

### 6.1 Authentication filter

One servlet filter on `/engine-rest/*`, deciding the engine identity per
request, in this order:

1. `POST /engine-rest/identity/verify` runs with **no** identity, whatever
   header it carries. (The Camunda / CIB webclient's login check sends an empty
   `Authorization` header; as `anonymous` the engine would refuse it.) Omit
   this rule if the application has no such client.
2. `Authorization: Basic …` → `identityService.checkPassword`; a wrong password
   is **401** with `WWW-Authenticate: Basic realm="<engine>"`.
3. `Authorization: Bearer …` (if the application issues tokens) → validate,
   take the user id; an invalid or expired token is **401**.
4. Otherwise the webapp session's authenticated user for this engine.
5. Otherwise the **anonymous user id** (configurable, default `anonymous`).

Groups come from the group query (`groupMember(userId)`), tenants from the
tenant query including the user's groups. Clear the authentication in a
`finally`. A request with no credentials is no longer a 401 challenge;
authorization decides.

### 6.2 Anonymous must be a user id

The anonymous identity MUST be a non-null user id (the user need not exist).
**With no authenticated user the engine skips authorization checks entirely**,
so an unauthenticated request with no identity set would be allowed to do
everything.

### 6.3 Grants

With `camunda.bpm.authorization.enabled: true`, grant per process definition
**key**:

| Resource | Permissions | To |
| --- | --- | --- |
| `PROCESS_DEFINITION` `<key>` | `READ`, `CREATE_INSTANCE`, `READ_INSTANCE`, `READ_TASK`, `TASK_WORK`, `READ_HISTORY` | global (`*`) for public processes; a group for secured ones |
| `PROCESS_INSTANCE` `*` | `CREATE` | the same subject |
| `APPLICATION` `tasklist` | `ACCESS` | the group, if its users also use Tasklist |

Run it idempotently on post-deploy (find, then add missing permissions). Validate group ids against this application's configured Camunda identity
resource pattern; do not assume the reference deployment's group-id rules
apply unchanged. Pin allowed demo group ids with a startup test.

### 6.4 Behaviours a client must expect

- A definition the caller may not read answers **404**, not 403, to a by-key
  lookup or start, because the engine filters it out of the query. A client
  that knows a process is secured asks for a login up front; one that does not
  treats a 404 on `/process-definition/key/…` as "log in".
- Not every 404 means that: `/process-instance/{id}` answers 404 for an
  instance that simply ended.
- A task of another user's instance answers 403 to `form` and `submit-form`.
- **Warning:** the grants above give anonymous `READ_INSTANCE` /
  `READ_HISTORY` on public processes, which also opens the unfiltered raw
  variable routes (§5.4), `writeOnly` values included. Until those routes are
  filtered, an application with public processes MUST block them for the
  anonymous identity (in the filter, or by not granting the history and
  variable reads to anonymous).

### 6.5 Tests

Through HTTP: no browser challenge without credentials; session login and
logout; a wrong Basic password is refused (use a user id that does not exist:
the engine throttles logins per real user and would lock it for the next
test); anonymous cannot see a secured definition (404) or another user's task
(403); a forged Bearer token is 401; `identity/verify` answers with an empty
header.

---

## 7. Client: shared form core

The two elements share one UI-independent core: loading a form, mapping
variables, submitting, the error vocabulary, and (for §9) the workflow steps.
Keep it free of UI frameworks so the workflow driver and both Svelte elements
use the same code. The UI roles in §8 and §9 use the current shadcn renderer
and component contracts (§0).

### 7.1 Loading

Keep the current flow (form key → `?deployment=` one-call deployed form with a
fallback to listing resources, or `?path=` resolved against the engine `url`,
then `form-variables?deserializeValues=false&variableNames=…`). Changes:

- **Bug:** the by-key deployed **start** form URL is missing `/key/`
  (`/process-definition/key/{key}/deployed-start-form`). Fix it, with a test.
- `variableNames` MUST list only the root properties that are not `writeOnly`.
- **Do not mutate the schema** to make `{"$ref": "/#"}` resolve. Register an
  `$id`-less copy of the loaded schema in the form's Ajv under the key `/`,
  replacing any earlier one, with one Ajv per element instance. Mutating
  `schema.$id` breaks re-validation when the same schema object is reused.
- Expose task-specific values to templates as a context object
  (`{ ...camundaFormConfig, formKey, variables }`), keeping the existing
  `context.camundaFormConfig`, `context.variables` and `context.uidata`.
- A load that is superseded (the element is pointed at another form while
  loading) MUST drop its result; expose `reload()`.
- UI-schema registry testers and rule validators supplied as code MUST obey
  the current Svelte extended-spec security gates. Do not add an independent
  evaluator that bypasses those gates. Prefer declarative registry matching
  and rules; trusted host functions are supplied as properties, not JSON.
  Test denied evaluation and diagnostics against the pinned renderer inputs.

### 7.2 Locale on the wire

Send `Accept-Language: <locale>` on **every** engine request, from the element's
`locale`. Put it first so a host interceptor can still override it. This is what
makes the server's messages (§3.5) arrive in the form's language.

### 7.3 Variable mapping: one table

This project and the production implementation have diverged on a few cases.
Reconcile them to this table and update `spec/variable-mapping.json` to match
(the vectors are the contract; keep the server-side `VariableConformanceTest`
that round-trips them through a real engine).

| Case | Rule |
| --- | --- |
| Key absent from the data | not sent |
| `undefined` value | not sent (an absent key) |
| `null` value | sent as a typed null: `{ "type": <resolved type>, "value": null }` |
| `null` File | not sent |
| empty File | not sent |
| `readOnly: true` property | not sent |
| `Json` / `Object` value | always stringified |
| Map `objectTypeName` derived from `x-camunda` | `java.util.LinkedHashMap<java.lang.String,X>` — pick one spelling (with or without the space after the comma) and use it in both client and vectors; the engine compares it as text |
| Button variable with an explicit `type` | passed **as given**: no merge with the property's descriptor, no stringify |
| Button variable without a `type`, matching a schema property | takes the property's descriptor; the button's `valueInfo` merges over it |
| Button variable without a `type`, not in the schema | sent untyped; the engine infers |
| Read: malformed JSON in a `Json` variable | the property is **dropped with a warning**; the form still loads |
| Read: non-JSON `Object` | dropped |
| Read: `null` | placed only if the property's schema admits null (§3.7's test) |
| Read: `File` | dropped (file download goes through a template link) |

### 7.4 Submit and actions

Keep the action vocabulary (`camunda:submit`, `camunda:complete`,
`camunda:resolve`, `camunda:error`, `camunda:escalation`, each with a
`-without-data` variant) and its routes. All regular actions include form data;
without-data variants include only button variables. The same form schema
validates every action. Changes:

- Read `variables`, `errorCode`, `errorMessage`, `escalationCode` from the
  Button's `params` first and fall back to the same fields at the Button's top
  level, which existing forms use. Both MUST work.
- Keep hiding task-only buttons (`complete`, `resolve`, `error`, `escalation`)
  on a start form; a click on one must never reach the engine as an unsupported
  action.
- On submit: clear the previous server errors; make the form read-only for the
  duration; await the request.
- On a 400 with `validationErrors`: publish each error as an additional error at
  its `instancePath` (with `params.missingProperty` / `additionalProperty`
  turned into the child's path for display). Clear each when the value at its
  path changes; clear those without a path on any change. While server errors
  are shown, show every error, including on untouched fields (turn off
  "hide errors until touched" for the duration), or the user cannot see what
  the server refused.
- An error that is not a validation error is surfaced as an error event; it is
  rethrown only when no listener handles it.
- Each failure MUST raise its error event **once**. (Today a network failure
  raises `submit-error` twice, once from the emitter and once from the catch;
  `load-error` has the same double path in `reload()`.)

### 7.5 Error vocabulary

Classify any failure into one of these kinds, so hosts and the workflow element
can show one sentence per kind:

| Kind | When |
| --- | --- |
| `network` | the request did not complete |
| `validation` | 400 with `validationErrors` |
| `invalid` | other 4xx with an engine message (bad request) |
| `unauthenticated` | 401 |
| `forbidden` | 403 |
| `gone` | authorized follow-up confirms the task/instance no longer exists; status alone is insufficient |
| `suspended` | verified definition, instance or task suspension (§9.8) |
| `unavailable` | verified service-unavailable response; transport failure with no response stays `network` |
| `server` | 5xx |
| `unknown` | anything else |

Also provide `unplacedValidationErrors(errors, form)`: the validation errors
whose `instancePath` matches no **visible** control. Those are the ones a host
must show itself, because no field will.

---

## 8. Client: the single-form element and Camunda integrations

`<camunda-jsonforms-form>` stays the tag, and its existing attributes keep their
meaning except for the explicit styling/template migration in §0.5. The current
embedding is Tasklist and MUST keep its existing host lifecycle. Add Cockpit
integration using the same replacement element (§8.6).

### 8.1 Attributes and properties

| Name | Change |
| --- | --- |
| `tenant-id` | **new**; passed with a by-key definition lookup |
| `task-id`, `process-definition-id`, `process-definition-key` | keep; precedence task > definition id > definition key; an empty attribute counts as absent; **nothing is fetched until a form is named** |
| `interceptors` (property) | **new**: an array of `{ request?, response?, responseError? }` applied to every engine request. This is the supported way to add auth headers (Basic, Bearer, XSRF), instead of mutating `init.headers` inside an event listener |
| `locale` | keep; also drives `Accept-Language` (§7.2) |
| form settings | keep `config` defaults, `readonly`, `validation-mode`, `rtl`, `custom-style`, slots; map the public adapter names to the Svelte form properties |
| appearance | `mode`, `theme`, `design-system` / `designSystem`; legacy `dark` adapter as in §0.5; replace the legacy renderer options |

### 8.2 Fixed registration and host configuration

Each public package registers only its fixed matching tag. Do not ship a public
`define.js` or custom-tag override API. Hosts, including `jsonforms.html`, assign
properties, listeners and interceptors before binding engine identifiers.
The private shared UI package contains implementation only. The independent
Java demo owns its TypeScript host and copies the built workflow component. Tasklist retains its existing embedded form
lifecycle. Cockpit tabs are a separate adapter and are not required by Tasklist.

### 8.3 Events

Keep the six transport events and their **array** `detail`
(`load-request` / `submit-request`: `[input, init]`; `load-response` /
`submit-response`: `[response]`, the submit response being a clone so listeners
can read the body; `load-error` / `submit-error`: `[error]`). Keep `change` and
`handle-action` as `[event]`, and the `event.callback` pattern for host actions.

Every event MUST be dispatched `bubbles: true, composed: true`, so a listener
outside the shadow root receives it. Dispatch explicit DOM CustomEvents from
the Svelte adapter; do not rely on a framework callback to set DOM flags.

### 8.4 Tasklist integration

- In `jsonforms.html`, set every listener and `interceptors` **before** naming
  the form (`task-id` / `process-definition-*`): naming it starts the load, and a
  listener attached after that misses the first request.
- Add the XSRF header through an interceptor on **every** request, not only on
  submit. Read the cookie defensively: when it is absent, send no header. (Today
  `.find(...).split` throws when the cookie is missing.)
- Pass the signed-in user to the form as `config.securityContext`
  (`{ user, groups }`, from Tasklist's user profile and group list), so a UI
  schema can show or hide elements by role. This is presentation only; the
  server and the engine's authorizations remain the enforcement.
- Keep: hiding Tasklist's own Start/Complete buttons on `form-loaded`, the
  `engine://engine/:engine` URL, `dismissTask()` / `$dismiss()` on a 2xx
  submit response, the font copied from Tasklist's body, and self-hosted
  Monaco and icon fonts.
- **CSP:** Tasklist allows scripts from `https:` but styles only from `'self'`.
  Anything the element loads must therefore come from the same origin
  (Monaco's CSS included); a CDN stylesheet is refused and the code editor
  degrades to a textarea.

### 8.5 Bugs to fix

- Missing `/key/` in the deployed start-form URL (§7.1).
- Double `submit-error` / `load-error` (§7.4).
- The XSRF cookie lookup throwing (§8.4).
- The application store is a module-level singleton, so a second element on the
  same page shares the first one's theme, locale and options. Make it
  per-element.

### 8.6 Cockpit integration

Add a JSON Forms tab to the process-definition runtime view and the
process-instance runtime view. Use Camunda 7.24's frontend plugin extension
points, with a thin host adapter mounting `<camunda-jsonforms-form>`:

- Definition tab: bind the selected **definition id**, so previewing/starting
  version N cannot silently start the latest version. Display its JSON Forms
  start form, with an explicit submit action. Mounting a tab never starts an
  instance. If no supported start form exists, show an explanatory empty state.
- Instance tab: query authorized tasks for the selected instance, present a
  selector for supported JSON Forms tasks, and bind the selected task id to the
  same single-form element. Refresh the task list after successful submission;
  retain parallel tasks and show an empty/completed/suspended state as appropriate.
- Use the current Cockpit engine/session, locale and XSRF handling. Set
  interceptors and listeners before binding an id. Do not embed demo Basic
  credentials or assume Cockpit's internal engine URL equals `/engine-rest`.
- Loading the module, changing tabs and selecting another instance/definition
  must clean up elements, listeners and pending requests. Respect authorized
  read and task-work permissions; a Cockpit viewer is not automatically allowed
  to complete a task. Keep standard Cockpit controls available.
- Package registration and assets with the Java plugin. Reuse the complete UI
  distribution from one documented same-origin location; do not resolve
  Cockpit-relative asset paths as if they were Tasklist-relative paths.

This is a proposed concrete placement for the requested Cockpit integration;
no new standalone Cockpit application or BPMN editor is required. Verify the
actual plugin points and render/unmount lifecycle in the packaged application.
Camunda documents the definition and instance runtime tabs in its
[Cockpit plugin extension points](https://docs.camunda.org/manual/7.24/webapps/cockpit/extend/plugins/).

---

## 9. Client: the workflow element

A new element, `<camunda-jsonforms-workflow>`, that takes a user through a
whole process: start form (or a direct start), then each user-task form in
turn, waiting through service tasks, until the process ends. It reuses the
form core (§7) and the single-form rendering; only the step logic is new. Put
the step logic in the UI-independent core (as `workflow.ts`) and the
orchestration in a renderer-agnostic driver, so the element is a thin shell.

### 9.1 The rule the design exists for

**A submitted form stays on screen until the next form is fully loaded.**
The submit handler awaits "resolve the next step" inside the same awaited
action that the submit button's spinner covers, so the user keeps looking at
the form they just sent (button spinning) rather than at a blank loader. Do not
move next-step loading out of that await "to free the button".

### 9.2 Step resolution (core)

Configuration:

```ts
interface WorkflowConfig {
  url: string;                       // engine REST base
  processDefinitionKey?: string;     // or processDefinitionId (+ tenantId)
  processDefinitionId?: string;
  tenantId?: string;
  processInstanceId?: string;        // resume this instance; with a process named
                                     // above, only an instance of that process
  taskId?: string;                   // prefer this task
  taskDefinitionKey?: string;        // or this task definition
  startMode?: 'auto' | 'form' | 'direct';   // default 'auto'
  businessKey?: string;
  variables?: Record<string, unknown>;     // for a direct start
}
```

Steps, each returned **only once its form, resources and variables are fully
loaded**:

| Step | Meaning |
| --- | --- |
| `start` | a start form to show; **nothing has been started yet** |
| `task` | a task form to show, plus `tasks` (all active tasks with a JSON Forms form, for a switcher) |
| `waiting` | the instance is running without an actionable supported form (async work or another form type); suspension is resolved separately (§9.8) |
| `completed` | the instance has ended; carries its history `state` when readable |

`resolveWorkflowStart(config)`:

1. With `processInstanceId`: resume (`resolveTaskStep`), narrowed to the
   configured process when one is named (see "Instance of another process"
   below).
2. Otherwise resolve the exact definition and check its suspension state
   (§9.8), then, unless `startMode` is `direct`, fetch the definition's start form
   key. If it is a JSON Forms key (contains `?deployment=` or `?path=`), return
   a `start` step.
3. If `startMode` is `form` and there is no JSON Forms start form, fail with
   `NO_START_FORM`.
4. Otherwise start directly: `POST /process-definition/{…}/start` with the
   `variables` (descriptors pass through; objects become `Json`; `null` becomes
   `Null`; primitives become `{ value: primitive }` descriptors) and
   `businessKey`. Never send bare primitives where the REST API expects a
   variable descriptor. Report the new instance
   (`instance-started`), then `resolveTaskStep`, narrowed to the process like
   every other task query.

`resolveTaskStep(instanceId, prefer, definition?)`:

1. Resolve authorized runtime instance state first (§9.8); a suspended
   instance raises its lifecycle error immediately. An authorized runtime 404
   goes to the history/completion-evidence branch, not directly to completion. Then
   `GET /task?processInstanceId=…&active=true`, plus the definition filter when
   the configuration names a process: `&processDefinitionId=…` when it has an
   id, else `&processDefinitionKey=…` (and `&tenantIdIn=…` with a `tenantId`).
   The id wins over the key, as it does for a start. If that filtered query is
   empty, see "Instance of another process" below. Keep the tasks with a JSON
   Forms form key, sorted by priority descending, then created ascending.
2. Exclude individually suspended tasks from actionable forms, reporting task
   suspension if there are supported tasks but all are suspended (§9.8).
   Because `active=true` excludes suspended tasks, use a second authorized
   task-state query without that flag when needed, retaining the same
   instance/definition/tenant constraints; never infer suspended-task absence
   from the active-only response.
   Choose: the preferred task id; else a task with the preferred definition
   key; else the first. Return a `task` step.
3. Active tasks but none with a JSON Forms key: `waiting`.
4. No active tasks: read `/history/process-instance/{id}`. Ended → `completed`.
   If history is not readable (401, 403 or 404), ask the runtime
   `/process-instance/{id}`: a 404 there means unavailable or ended, not proof
   of completion without corroboration (§9.8). Propagate authentication and
   authorization failures on the required runtime reads.
5. Still running with no task yet (an asynchronous service task in progress):
   poll with back-off, interval 250 ms doubling to 2000 ms, until a deadline
   (default 30 s), then return `waiting`.

Every resolution takes an `AbortSignal`; a superseded resolution throws a
dedicated `WorkflowCancelled` error, which callers ignore.

**Instance of another process.** An instance id can come from a link anyone
can craft (§9.5). A page that names only its process, for a public one that an
anonymous caller can read, would otherwise load the instance from
`?<param>=<their instance>` and collect whatever the visitor types into it. So
when the configuration names a process **and** an instance:

- Every task query carries the definition filter above, for every step: the
  first resolution, each step after a submit, a task switch, `refresh()` and
  Retry after an error. The engine then never returns a task of another
  process's instance, and its form is never loaded. Enforcing it in the query,
  rather than checking once at start, is what keeps Retry from bypassing it: a
  Retry re-resolves the instance already held, not the configuration.
- When the filtered query is empty, ask once more **without** the filter. If
  that finds tasks, the instance is of another process: fail with
  `PROCESS_INSTANCE_NOT_OF_DEFINITION` (params `processInstanceId`, `process`)
  instead of waiting out the deadline for a task that will never match. If that
  probe itself fails, ignore it and carry on: the filter already keeps the
  other process's tasks out, so the probe only improves the message.
- An ended instance of another process resolves to `completed` as any other
  ended instance does; nothing of it is shown.
- With no process named (a page bound to an instance only), nothing is
  filtered, as before.

A process named beside an instance is therefore enforced, not ignored. Do not
"simplify" the filter into a single check at start.

**Error codes** raised by the workflow core (as `AppException`, `code` plus a
message built from `params`; the element shows the message on its error screen
with a Retry):

| Code | When |
| --- | --- |
| `INVALID_WORKFLOW_CONFIG` | engine workflow requested without a process or instance, or configuration is contradictory; plain-form mode is exempt |
| `NO_START_FORM` | `startMode: 'form'` and the process has no JSON Forms start form (param `process`) |
| `START_PROCESS_INSTANCE` | the direct start failed; the engine's answer is in `data` |
| `INVALID_PROCESS_INSTANCE_RESPONSE` | a start, or a start form's `submit-form`, answered with no instance id |
| `RETRIEVE_TASKS` / `INVALID_TASKS_RESPONSE` | the task query failed or did not return an array |
| `RETRIEVE_PROCESS_INSTANCE` | the runtime instance lookup failed with anything but 404 |
| `PROCESS_DEFINITION_SUSPENDED` / `PROCESS_INSTANCE_SUSPENDED` / `TASK_SUSPENDED` | verified suspension; typed recoverable lifecycle error (§9.8) |
| `ENGINE_UNAVAILABLE` | verified service unavailability, not proof of suspension |
| `PROCESS_INSTANCE_UNAVAILABLE` | absent/unreadable runtime instance without trustworthy completion evidence |
| `PROCESS_INSTANCE_NOT_OF_DEFINITION` | the named instance is not an instance of the named process (params `processInstanceId`, `process`) |

Message for the last: `The process instance <id> is not an instance of <process>`,
where `<process>` is the definition id when one is configured, else the key.

After a start form is submitted, the new instance id comes from the
`submit-form` response body; a body without one is the error
`INVALID_PROCESS_INSTANCE_RESPONSE`.

### 9.3 Driver behaviour

- Each transition aborts the previous one.
- **Host-router echo.** A host that keeps the step in its own router writes each
  `step-change` back into the element's `process-instance-id` / `task-id` /
  `task-definition-key`. A configuration change that lands on the instance and
  task **already shown** MUST be ignored. Without this check every step the host
  echoes is fetched twice and the in-flight load is aborted.
- **Parallel tasks.** With several JSON Forms tasks, show a switcher
  (`task-selection="choose"`), or always take the first (`"first"`). Picking a
  task keeps the current form on screen, with the picked tab showing progress,
  until the picked form is loaded. Keep the selected task stable while it
  remains actionable. Completing one branch removes only that task; resolve
  the remaining branch, wait at a join, and proceed only when the engine
  exposes the downstream task. The client never simulates a BPMN gateway.
  Cache unsent drafts per task for switches within the mounted workflow;
  never merge one task's edits into another task's submission. Refresh and
  server changes require an explicit draft-conflict policy (§9.8).
- If resolving the next step fails **after** the submit was accepted, the error
  replaces the form (the submit itself succeeded; re-submitting would be wrong).
- `restart-on-complete`: on `completed`, start over once per transition.
- `refresh()` re-resolves the current step; `restart()` starts from the
  definition again and clears the URL state (§9.5).
- Every re-resolution (`refresh()`, Retry, a task switch, the step after a
  submit) passes the configured process to `resolveTaskStep`, so an instance
  refused once is refused again (§9.2).

### 9.4 Element API

Attributes:

| Attribute | Meaning |
| --- | --- |
| `url` | engine REST base |
| `process-definition-key` / `process-definition-id`, `tenant-id` | the process |
| `process-instance-id`, `task-id`, `task-definition-key` | resume / prefer |
| `business-key`, `variables` (JSON) | for a direct start |
| `start-mode` | `auto` (default), `form`, `direct` |
| `task-selection` | `choose` (default), `first` |
| `task-wait-timeout` | ms, default 30000 |
| `restart-on-complete` | boolean |
| `location-param` | opt-in URL sync, §9.5 |
| `error-display` | `inline` (default) or `none` |
| `error-placement` | `top` or `bottom` |
| `locale`, `config`, `readonly`, theme options, `custom-style` | as the single-form element |

Properties `interceptors` (as §8.1) and `errorUimodel` (§9.9). Methods
`refresh()`, `restart()`. With no
process named, the element renders plain `schema` / `uischema` / `data` with no
engine, so a page can show a form before it knows which process applies.

Events (`bubbles`, `composed`):

| Event | `detail` |
| --- | --- |
| `step-change` | `{ kind, processInstanceId?, task?, tasks?, state?, formKey?, variables? }` |
| `instance-started` | `{ processInstanceId, instance }` |
| `instance-completed` | `{ processInstanceId, state? }` |
| `workflow-error` | structured error state from §9.9; emitted once per failed transition |
| the six transport events | as §8.3 |
| `submit-error` | `[error, description]`, where `description` is the §7.5 classification; **cancelable**: `preventDefault()` suppresses the inline notice |

Inline submit-error notice (unless `error-display="none"` or the event was
cancelled): one translated sentence per error kind, with the engine's message
added for `invalid`, `server` and `unknown`; a Refresh action for `gone`;
scrolled into view; cleared by the next attempt or a step change. Validation
errors appear in it **only when unplaced** (§7.5); placed ones are on their
fields.

Translations under `camundaWorkflow.*`, including
`camundaWorkflow.task.<taskDefinitionKey>` for switcher tab labels (falling back
to the task name). Slots `completed`, `waiting` and `error` replace those screens
with the precedence described in §9.9.
Class hooks for styling: `.camunda-workflow-notice`, `-loading`, `-error`,
`-completed`, `-waiting`, `-tasks`.

### 9.5 URL sync

Opt-in with `location-param="<name>"`:

- The URL carries `?<name>=<instanceId>&<name>-task=<taskId>`.
- The element reads the URL **once**, at start. It writes the URL as the
  process moves, with `history.replaceState` (never `pushState`). Re-reading its
  own writes would turn every step into a configuration change and reload the
  step just shown.
- A start step writes nothing (there is no instance yet).
- A `process-instance-id` set by the page **wins over** one in the URL, so a
  crafted link cannot move a page bound to one instance onto another.
- A task id from the URL is used only when the URL names the page's own
  instance and the page names no task.
- A page that names only its process (`process-definition-key` or
  `process-definition-id`) takes the instance from the URL, but **only an
  instance of that process**: one of any other is refused with
  `PROCESS_INSTANCE_NOT_OF_DEFINITION` (§9.2), and again on Retry. The element
  cannot check this from its attributes, because an instance's process is known
  only after a request; the check therefore lives in the core's task query.

### 9.6 Login is the host's job

The element has no login UI. The host page decides, through an interceptor's
`responseError`:

- 401 or 403 → ask the user to log in, then retry;
- 404 on a URL containing `/process-definition/key/` → the definition may be
  hidden from the current identity (§6.4): ask to log in, **only when nobody is
  logged in**;
- any other 404 is not a login prompt (`/process-instance/{id}` is 404 for an
  ended instance).

A host that knows a process is secured asks for a login before naming it.

With this project's demo (Basic-or-401 on `/engine-rest`), Basic credentials go
in through `interceptors`. The §6 recipe is what makes public and secured
processes work side by side on one page.

### 9.7 Demo

Serve a standalone workflow demo page from the Java demo application at
`/workflow/` (respecting its configured context path), linked from the demo's
landing/documentation page. It loads the packaged workflow component and uses
the same form resources/renderers as Tasklist and Cockpit. A Vite development
page alone does not satisfy this requirement. Keep the page and CSS under `demo/src/main/resources/static/workflow`. Its
TypeScript/Vite host and example error UI model belong to `demo/frontend`,
outside `plugin-ui`. The demo build compiles `workflow.js` and copies the full
workflow component distribution into the static resources. The plugin and UI
remain independent of the demo.

The primary **Parallel review** process MUST have this real executable BPMN:

```text
Start (JSON Forms start form)
  → asynchronous preparation
  → parallel split
      → User task A: Review request (JSON Forms)
      → User task B: Approve budget (JSON Forms)
  → parallel join
  → User task C: Confirm outcome (JSON Forms)
  → End
```

Opening the page shows the start form without creating an instance. Submitting
creates one instance and leads to both A and B appearing in the task selector.
Either completion order works. Completing A leaves B available; C cannot appear
until both complete. Use distinct task fields and schema-valid server-rule
triggers, localized descriptions/messages, and deliberate async boundaries
(timer/job execution, not a long request-thread sleep) to expose waiting.
Show instance id and task names, resume by URL, completion, and restart.

Include a visible error-page customization example using `errorUimodel` (§9.9),
with a custom suspension message and Refresh action. Document a hands-on test:
suspend the definition before starting; reactivate it; start; suspend the running
instance from Cockpit; observe the error page; reactivate and refresh the same
instance without another start or duplicate task submission. Also demonstrate
an unavailable backend and verify it gets a different message.

Keep the public/secured and direct-start variants from §6/§9.2 as smaller demo
fixtures; the start-form/parallel process is the primary acceptance path.
Add engine tests proving the two tasks exist simultaneously and the join waits
for both; browser tests exercise switching, either completion order, refresh,
external completion, suspension and custom error-page recovery.

### 9.8 Suspension, unavailable engines and safe recovery

Suspension is a recoverable **error screen**, not `waiting` or `completed`.
Use distinct codes `PROCESS_DEFINITION_SUSPENDED`,
`PROCESS_INSTANCE_SUSPENDED` and `TASK_SUSPENDED`. A server that cannot be
reached is `network`; a verified service-unavailable response is
`ENGINE_UNAVAILABLE`. A stopped job executor with a reachable active instance
may remain `waiting`; it is not evidence of suspension. These distinctions
follow Camunda 7's
[definition and instance suspension semantics](https://docs.camunda.org/manual/7.24/user-guide/process-engine/process-engine-concepts/#suspend-process-instances).

- Before offering a start, resolve the exact authorized definition and inspect
  its suspension flag. All start paths, including direct start and a later
  submit, must still handle a suspension race rejected by the engine.
- Before showing/resolving an instance's tasks, inspect the authorized runtime
  instance suspension flag. Do not infer completion or waiting from an empty
  `active=true` task query. Check task-level suspension when selecting a task;
  a suspended preferred task must not silently submit another task instead.
- Suspending only a definition prevents new starts; do not block an already
  active instance solely because its definition is suspended. Existing
  instances are blocked when their own state/tasks require it.
- Recheck on refresh, switching, after submission and every polling iteration.
  Cancel pending resolution/polling when entering the error screen. No tight
  retry loop or automatic reactivation. Another browser's suspension becomes
  visible on the next state check; continuous idle monitoring is not required.
- Verify definition identity/tenant before requesting form resources or custom
  metadata. Preserve §9.2's process filter on every recovery path.
- A 401/403 keeps its authentication/authorization meaning; do not hide it as
  completion or use privileged reads to improve an error message. A 404 with
  no trustworthy end evidence yields `PROCESS_INSTANCE_UNAVAILABLE`, since an
  unknown/hidden id cannot be proved complete. Emit `instance-completed` only
  with positive ended evidence (readable history or a previously observed
  instance and an authorized lifecycle result establishing its end).
- Known rejected suspension leaves the current task/start draft in memory and
  prevents writes while the error screen is shown. Refresh checks state and
  returns to the same form after reactivation. If refreshed variables/schema
  differ, notify about the stale draft and offer explicit reload/discard;
  never overwrite changed server state with an automatic resubmit.
- A successful write followed by a failed next-step lookup resumes resolution
  from the known instance. A lost write response uses `outcome: 'unknown'` and
  the reconciliation rules in §4.1. Retry never automatically repeats a write.

The single-form replacement and Cockpit host use the same classification and
state checks for their bound start/task form. Native engine checks remain the
source of truth; client preflight cannot authorize or guarantee a later write.

### 9.9 Customizable error UI model

Provide `errorUimodel` as a JavaScript property, optionally JSON via
`error-uimodel`, with this proposed concrete contract:

```ts
interface WorkflowErrorUimodel {
  schema?: JsonSchema; // optional schema for presentation state
  uischema: UISchemaElement;
  translations?: Record<string, unknown>;
}
interface WorkflowErrorState {
  code: string;
  kind: string; // §7.5
  message: string; // safe, localized user-facing text
  phase: 'load' | 'start' | 'submit' | 'resolve';
  outcome: 'not-submitted' | 'rejected' | 'accepted' | 'unknown';
  processDefinitionId?: string;
  processInstanceId?: string;
  taskId?: string;
  recoverable: boolean;
  actions: Array<'refresh' | 'restart'>;
}
```

Render the UI model with the same Svelte shadcn extended form host. Its data
is a presentation snapshot `{ error: WorkflowErrorState }`, isolated from the
business form's data, schema, Ajv and submission lifecycle. Provide only safe
context; never inject credentials, request headers, raw exception stacks,
writeOnly values or unsent business form data into an error UI model.

Supply a default accessible error page with translated title/message, an
announced error and a Refresh action where safe. The host may supply a full
UI model or an `error` slot (slot wins); otherwise the default is used. If a
custom model fails to render, fall back to the default and report a diagnostic.
A host-authored UI model is local presentation configuration, not fetched from
an unverified process resource during a failure. Future per-code page maps can
extend this contract without changing the workflow state machine.

Only allow presentation actions `workflow:refresh` and `workflow:restart`,
handled by the driver. Offer only actions present in `error.actions`; restart
requires an explicit user action and an available definition, and is not
available for an uncertain start outcome. Disable duplicate action clicks.
Do not expose `camunda:submit`/`complete` or treat error-page edits as process
variables. `error-display="none"` suppresses inline notices only; the error
state still blocks unsafe writes and is exposed via `workflow-error`.

Custom error content follows the same template trust gates, sanitizer, locale,
RTL, theme, CSP and shadow-root rules as ordinary forms. Tests must verify
custom content, fallback, locale changes, isolated data, allowed actions,
no duplicate write and recovery to the existing instance/draft.

---

## 10. What must not regress

Things this project has that an implementation of this spec MUST keep:

- `@EnableJsonForms`, conditional beans (`@ConditionalOnMissingBean`), and the
  `camunda.jsonforms.validate-on-complete` property with its test.
- `JsonFormsReadFilter` with its conditional, `$ref` and pattern handling, its
  fail-closed behaviour and its tests; `JsonFormsSchemaValidation` (drafts 4/6/7,
  `readOnly` / `writeOnly` fix in all drafts, the `required` override);
  `ReadWriteContextTest`.
- `.uidata.json` in the form bundle and `context.uidata` in templates.
- Escaped per-variable error paths for malformed or non-JSON values.
- `USE_BIG_DECIMAL_FOR_FLOATS` and `FAIL_ON_TRAILING_TOKENS` on the server's
  JSON mapper.
- `VariableConformanceTest` round-tripping the shared vectors through a real
  engine.
- `?path=` resolved to an absolute URL against the engine `url` (it matters
  when the engine is on another origin).
- Hiding task-only buttons on start forms.
- The element's default `config`, slot sanitisation (scripts, iframes, objects,
  embeds, applets, canvases, `meta`, `base` removed), and the theme CSP nonce.
- `rtl`, locale-aware dates and theme isolation, implemented through the current
  shadcn contracts; replace legacy renderer-specific configuration (§0.5).
- Array-shaped event `detail` and the `event.callback` action pattern.
- Button fields at the Button's top level, `options.i18n` labels and free
  colours (§7.4 adds `params` beside them; it does not replace them).
- Camunda template data: variables, form configuration and uidata, using the
  current Svelte extended template/context contract (§0.5).

---

## 11. Decisions taken in this document

Where the two implementations disagree, this spec chose as follows. Change a
decision here, not in code, so the rationale stays with it.

| Question | Decision | Why |
| --- | --- | --- |
| `required` on an absent `readOnly` property | enforced (§3.3) | this project's tested behaviour; the alternative silently accepts an incomplete submission |
| Enforcement on `complete` and on start | opt-in properties (§2.3, §2.4) | backward compatibility; the README states they are needed for integrity |
| `additionalValidations` signature | `(Schema, ObjectNode)` (§3.9) | this project's published hook |
| Read filtering | this project's annotation-based filter (§5) | it handles `$ref` and conditionals; the alternative walks `properties`/`items` only |
| `change` / `handle-action` detail | array (§8.3) | existing hosts read `detail[0]` |
| Button action fields | `params` first, top level as fallback (§7.4) | new forms gain a namespace; old forms keep working |
| Malformed JSON on read | drop the property with a warning (§7.3) | one bad variable should not make the whole task unusable |
| Explicit button `type` | passed as given (§7.3) | an explicit type is the author overriding inference |
| Server locale fallback | English, never the JVM default (§3.5) | the same request must not get a different language per server |
| Suspension/recovery | distinct error screen and safe state refresh (§9.8) | active-only queries cannot distinguish a paused instance from absent work |
| Error presentation | isolated shadcn UI model with safe actions (§9.9) | customize errors without submitting presentation data as business variables |
| UI implementation | Svelte 5 with current shadcn base/extended renderers (§0) | use the existing renderer implementation across all UI |
| Renderer consumption | published npm releases pinned to 2.0.0 (§0.3) | verify the current implementation before its release |
| UI distribution | complete self-hostable ES-module distribution and npm-ready artifacts (§0.4) | match the reference asset model without copying its release workflow |
| Framework-specific compatibility | migrate templates/options; preserve Camunda transport/actions (§0.5) | avoid retaining a second UI runtime |
| A process named beside an instance | enforced: every task query is filtered to the process (§9.2) | an instance id can come from a crafted link; checking only at start would let Retry through |

## 12. Open items

Not required by this spec; record them so nobody assumes they are covered.

- Validation on raw task and instance variable writes, process instance modification and restart.
  Resolve, BPMN error and escalation now have an opt-in guard; see [task action validation](task-action-validation.md).
- Message and conditional starts (no form is involved; a definition that must
  never be started with arbitrary variables needs its own guard).
- `writeOnly` filtering on the raw variable routes (§5.4).
- File variables on read (currently dropped; a download link is the workaround).
- Server rules (`additionalValidations`) for a field shown read-only are the
  validator's own responsibility (§3.9); there is no framework help.

## 13. Acceptance checklist

Migration and distribution:

- [ ] Toolchain matches the local Svelte project; pnpm catalogs, lockfile and
      Maven Node/pnpm settings agree. No active legacy UI framework dependencies.
- [ ] Published renderer packages and transitive inputs resolve from the committed
      registry lockfile without local archives, overrides or sibling checkout steps.
- [ ] Framework-independent core; one shared Svelte shadcn form/action view;
      exactly two public Camunda elements, usable together and independently.
- [ ] Per-element state isolation verified with different locales, themes and forms.
- [ ] Tasklist start/task forms retain their existing embedding, and Cockpit
      integration works from the packaged Java plugin, including
      XSRF, host actions, dismissal, registration timing and self-hosted assets.
- [ ] All demo families, registries, templates, scripts, examples and setup docs
      migrated; no active legacy renderer references or framework template syntax.
- [ ] Browser checks cover shadcn overlays, focus, keyboard navigation, RTL,
      dark/light modes, live translations and Camunda CSP/nonce behaviour.
- [ ] Full standalone `dist` works without a bundler, external runtime or CDN;
      workers/assets load relative to the entry from a non-root deployment path.
- [ ] Packed npm consumer resolves exports/types/assets with no local or
      `workspace:` references. Each loader registers only its fixed matching tag.
- [ ] Maven copies the complete distribution; normal build/deploy never publishes npm.
- [ ] Type checking, lint, formatting, core/conformance tests, browser tests and
      relevant Java/HTTP checks pass; record commands and environment.
- [ ] Integration reviewed before switching to published renderer versions;
      published dependency switch verified as a separate later step.

Server:

- [ ] Review-baseline gaps in §4.2 resolved with evidence; lifecycle HTTP
      contracts recorded before adding any suspension error mapping.
- [ ] Declared-form schema read failures cannot expose unfiltered variables.
- [ ] `JsonFormsRuntimeService` + plugin + property; all §2.4 tests, including
      the REST 400 with no instance created.
- [ ] All schema errors reported, AJV-shaped, with `params`; multi-error message.
- [ ] Locale per request, English fallback, at least one non-English bundle with
      a key-set test; an English request on a non-English JVM answers in English.
- [ ] Schema cache with `schemaCacheKey`; deployed loaded once, path re-read.
- [ ] `admitsNull` on submit; the three null tests.
- [ ] Existing non-mutating/unread-stream binary tests retained; no BinaryNode rewrite.
- [ ] REST handler walks the cause chain; its seven tests.
- [ ] Read filter on start-form variables; storage-safety tests (§5.2) for task
      and start forms.
- [ ] Transient-variable tests.
- [ ] README: the two enforcement properties, the extension-property
      declaration, the `required` + `readOnly` rule, the unprotected routes.
- [ ] Demo: the §6 recipe and its HTTP tests; `isDeployChangedOnly=false` on
      every process archive with the reason (with `true`, editing a form's
      `.json` deploys that file alone and the definitions keep serving the old
      form, with no error).

Client:

- [ ] `/key/` fix; double error events fixed; XSRF lookup fixed; per-element
      store.
- [ ] `Accept-Language` on every request.
- [ ] Root schema registered in Ajv under `/`, schema not mutated.
- [ ] Variable mapping reconciled to §7.3, vectors updated, both test suites
      green.
- [ ] `tenant-id`, `interceptors` and independent fixed-tag registration.
- [ ] Events bubble and are composed.
- [ ] Server validation errors placed, cleared on change, all errors shown
      while present.
- [ ] Workflow element per §9, with tests for: a submitted form staying until
      the next is loaded; direct start; start form; waiting through an async
      service task; parallel tasks with the switcher; ended instance;
      host-router echo not reloading; URL read once and page-bound instance
      winning over the link; a link to an instance of another process refused
      with `PROCESS_INSTANCE_NOT_OF_DEFINITION`, by key and by id, before and
      after Retry, with no form of it requested; an instance of the named
      process with no task yet still waited for; the 404 login rule;
      `submit-error` cancelable.
- [ ] Packaged `/workflow/` page with a start form, a real parallel split into
      at least two simultaneous user tasks, join, final task and end; either
      completion order and external completion tested (§9.7).
- [ ] Definition/instance/task suspension and engine unavailability distinguished;
      race during writes, reactivation, safe refresh and uncertain write outcomes
      covered by engine/HTTP/browser tests (§4.1, §9.8).
- [ ] Default/error-slot/UI-model error pages with isolated presentation state,
      safe action routing, fallback and recovery tested (§9.9).
- [ ] Cockpit definition/instance tabs mount the replacement single-form element,
      preserve version/engine/session, select parallel tasks and clean up (§8.6).
