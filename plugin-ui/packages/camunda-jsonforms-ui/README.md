# Camunda Svelte shadcn web components

See the [workspace setup](../../README.md) for published renderer dependencies, builds,
test layout and distribution. This package provides:

- `<camunda-jsonforms-form>`: one start/task form, used by Tasklist and Cockpit.
- `<camunda-jsonforms-appearance>`: live presentation settings for a form/workflow target.
- `<camunda-jsonforms-workflow>`: start/resume an instance and follow user tasks,
  including parallel tasks, waiting, completion and suspension recovery.

This is a private implementation package shared by the
[internal form entry](../camunda-jsonforms-form/README.md) and the
[public workflow package](../camunda-jsonforms-workflow/README.md).
The form entry registers its matching form tag; the workflow entry registers the
workflow and appearance tags. Shared implementation imports do not register tags.
The workflow package also exposes `/define` for application-specific tags and defaults.

For backend installation, see the [server Maven guide](../../../plugin/README.md).
For application code and a runnable host, see the [demo guide](../../../demo/README.md).

Both use one Svelte view with the current shadcn base/extended renderers.
Set engine identifiers after listeners and interceptors; naming a form starts
loading. Objects use JavaScript properties or JSON attributes. Public attributes
use kebab-case (`process-definition-key`, `error-uimodel`, `design-system`).

```js
import '@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent';
await customElements.whenDefined('camunda-jsonforms-workflow');
const form = document.createElement('camunda-jsonforms-workflow');
form.interceptors = [
  {
    request(input, init) {
      const headers = new Headers(init?.headers);
      headers.set('Authorization', 'Bearer ' + getAccessToken());
      return [input, { ...init, headers }];
    },
  },
];
form.errorUimodel = {
  uischema: {
    type: 'VerticalLayout',
    elements: [
      {
        type: 'Control',
        scope: '#/properties/error/properties/message',
        options: { readonly: true },
      },
      { type: 'Button', label: 'Check again', action: 'workflow:refresh' },
    ],
  },
};
form.processDefinitionKey = 'parallel-review';
form.startMode = 'form';
document.body.append(form);
```

The error model receives an isolated `{ error }` presentation snapshot. A named
`error` slot takes precedence. `completed` and `waiting` slots customize those
states. Refresh checks lifecycle state without replaying a write. An uncertain
start blocks automatic retry because a missing response does not prove rollback.

Appearance uses `mode`, `theme`, `designSystem`, `rtl`, `customStyle`, and an
optional style `nonce`. Legacy `dark` maps to mode when mode is not explicit.
Templates use the Svelte extended renderer's Ractive language and named partials;
Vue markup and renderer options must be migrated. Named template registry
entries may omit a tester; the adapter supplies a never-matching tester so they
can be used by name without evaluating JavaScript from JSON.

The generic elements deny script/template evaluation by default. The shipped
Camunda host adapters explicitly enable
`config.jsonformsExtended.security.allowScriptEvaluation` for trusted deployed
application templates. Hosts loading untrusted resources must leave it disabled.
Invoice user selection uses `options.camunda.users: true`; the Camunda loader
fetches authorized users and supplies ordinary schema choices to shadcn.

## Complete element API

The form and workflow tags expose these properties. Scalar HTML attributes use kebab-case.
Object/array attributes contain JSON; JavaScript property values stay typed.
Removing an attribute removes that explicit value. Set interceptors as a property.

| Attribute / property                              | Purpose and default                                                                                                                                                                                           |
| ------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `url`                                             | REST root; `/engine-rest` by default.                                                                                                                                                                         |
| `task-id` / `taskId`                              | Single form: task to render. Workflow: preferred task in a resumed instance.                                                                                                                                  |
| `process-definition-id` / `processDefinitionId`   | Exact deployed version to start; wins over key.                                                                                                                                                               |
| `process-definition-key` / `processDefinitionKey` | Latest definition by key; optional tenant selection.                                                                                                                                                          |
| `tenant-id` / `tenantId`                          | Narrow key lookup to one tenant.                                                                                                                                                                              |
| `process-instance-id` / `processInstanceId`       | Workflow resume; takes precedence over starting.                                                                                                                                                              |
| `task-definition-key` / `taskDefinitionKey`       | Preferred BPMN user-task key when resuming; task id wins.                                                                                                                                                     |
| `start-mode` / `startMode`                        | Workflow `auto`, `form`, `direct`; default `auto`.                                                                                                                                                            |
| `variables`                                       | Direct-start plain values or typed Camunda descriptors, JSON object.                                                                                                                                          |
| `business-key` / `businessKey`                    | Direct-start business key.                                                                                                                                                                                    |
| `schema`, `uischema`, `uischemas`, `data`         | Local single-form model when no engine binding is supplied.                                                                                                                                                   |
| `config`                                          | Host renderer configuration; overrides file configuration with recursive merging. `null` removes a merged value.                                                                                              |
| `renderer-settings` / `rendererSettings`          | Renderer configuration defaults below the form model and host `config`. Use Svelte renderer options; Ant Design visual tokens are not translated.                                                             |
| `external`                                        | Host data for dynamic expressions/templates. Camunda metadata and `fetch` remain reserved and cannot be replaced through this object.                                                                         |
| `additional-errors` / `additionalErrors`          | Host-owned AJV errors, combined with server errors. Editing clears applicable server errors without deleting these host errors.                                                                               |
| `readonly`                                        | Prevent editing/submission; false by default.                                                                                                                                                                 |
| `validation-mode` / `validationMode`              | `ValidateAndShow` (default), `ValidateAndHide`, `NoValidation`. Server enforcement remains independent.                                                                                                       |
| `locale`                                          | Form and request language; `en` by default.                                                                                                                                                                   |
| `translations`                                    | Host catalogs layered over model catalogs.                                                                                                                                                                    |
| `mode`, `dark`                                    | `system` (default), `light`, `dark`; explicit mode wins over the legacy dark adapter.                                                                                                                         |
| `theme`                                           | Named shadcn theme; `slate` by default.                                                                                                                                                                       |
| `design-system` / `designSystem`                  | Svelte/shadcn design tokens, styles, fonts and icons.                                                                                                                                                         |
| `rtl`                                             | Right-to-left direction; false by default.                                                                                                                                                                    |
| `custom-style` / `customStyle`                    | Extra shadow-root CSS.                                                                                                                                                                                        |
| `nonce`                                           | Nonce on injected styles for the host CSP.                                                                                                                                                                    |
| `task-selection` / `taskSelection`                | Workflow `choose` (default) shows shadcn tabs for parallel tasks; `first` chooses the highest-ranked task.                                                                                                    |
| `task-wait-timeout` / `taskWaitTimeout`           | Wait for asynchronous work, default 30000 ms; zero probes once.                                                                                                                                               |
| `location-param` / `locationParam`                | Opt into instance/task query-parameter synchronization. Read once; explicit bindings win.                                                                                                                     |
| `restart-on-complete` / `restartOnComplete`       | Opt into starting another instance after completion. False by default.                                                                                                                                        |
| `error-display` / `errorDisplay`                  | `inline` (default) or `none` for handled submission notices.                                                                                                                                                  |
| `error-placement` / `errorPlacement`              | `top` (default) or `bottom`.                                                                                                                                                                                  |
| `error-uimodel` / `errorUimodel`                  | Isolated error schema/UI/catalog model; a named error slot takes precedence.                                                                                                                                  |
| `interceptors` (property only)                    | Optional async request/response/error hooks. Used by engine requests and the `context.fetch`/`external.fetch` bridge for host controls/templates. This does not intercept arbitrary browser resource loading. |

Methods: `refresh()` re-resolves the current state, `reload()` aliases refresh,
and `restart()` explicitly starts again when safe. Parallel tasks sort by priority
(descending), creation time (ascending), BPMN task key, then id. Set distinct task
priorities in BPMN for a guaranteed semantic order across separate instances.

Focus, blur, visibility changes, and switching browser tabs do not trigger
requests. If another client completes the displayed task, attempting its action
or explicitly calling `refresh()` re-resolves the instance and loads an available
form, shows waiting/completion, or reports suspension. Actions are never replayed
against the next task. An unchanged task retains its draft; changed server values
discard the old draft with a notice. Completion requires readable ended process
history; missing runtime data alone is reported as unavailable. There is no
continuous background polling while a form is displayed.

Transport/action events retain array details (`detail[0]`): `change`,
`handle-action`, `load-request`, `load-response`, `load-error`, `submit-request`,
`submit-response`, and cancelable `submit-error`. Workflow `step-change`,
`instance-started`, `instance-completed`, and `workflow-error` carry object details.
Events bubble and cross the shadow boundary. Listeners receive response copies.
The workflow's waiting/completed/error slots and `form-header`/`form-footer` slots
are presentation hooks; error UI data never becomes business submission data.

The public workflow package offers a side-effect-free `/define` factory for
application-specific tags and defaults such as the server URL, config and
interceptors. Element properties and attributes override those defaults; see
[registration examples](../camunda-jsonforms-workflow/README.md#register-a-tag-with-application-defaults).
Authoritative fixed variables belong in server validation. Its Ant Design themes, custom controls and remote
document widgets are not portable Svelte APIs. External data, host errors and
renderer defaults are now exposed without importing those components.

## Cockpit host defaults

The Camunda 7.24 definition tab binds the exact process-definition id; the instance
tab lists active form tasks with their assignees and an **Open form** button for
each. On the definition tab, **Start an instance** opens its start form. Both use a
Cockpit-owned drawer on the right side of the page, outside Cockpit's scrolling
tab pane so form popups have room. The trigger, task list, heading, Close button,
and drawer are ordinary host DOM using Cockpit styles. Only the form is a web
component. The definition tab has no Refresh button. Forms load only when opened. Successful submissions
close the panel and refresh the list; missing or suspended tasks are reconciled
on action. Close or Escape dismisses the panel; clicking outside keeps it open.
Leaving the Cockpit tab removes the panel. No focus/visibility refresh runs.
Historical variable values are not drawn through forms. Engine URL, session/XSRF
and locale are provided by the Cockpit host. Parallel tasks use the same deterministic ranking;
suspended tasks are excluded from the list.

Spring Boot applications can supply the Cockpit JSON Forms configuration directly
in `application.yaml`:

```yaml
camunda:
  jsonforms:
    cockpit:
      config:
        restrict: true
        trim: false
        showUnfocusedDescription: true
        jsonformsExtended:
          security:
            allowScriptEvaluation: false
```

The plugin binds this map without converting booleans, numbers, arrays or nested
objects to strings. Cockpit fetches it from the plugin's same-origin JSON
configuration endpoint when mounting a tab, with caching disabled.
Only this explicit frontend map is returned. Changes to application configuration
follow the application's normal restart/reload lifecycle.

Configuration precedence is built-in defaults, then YAML configuration, then
`window.camundaJsonFormsCockpit.config` overrides, merged recursively. A browser
host overriding an unrelated nested setting does not reset a YAML security flag.
The renderer configuration applies to both definition and instance tabs; engine
URL, task/definition bindings and XSRF handling remain owned by Cockpit.

Default config includes `restrict: true`, `trim: false`,
`enableFilterErrorsBeforeTouch: true` and `filterErrorKeywordsBeforeTouch: [required]`, with
`jsonformsExtended.security.allowScriptEvaluation: true` for trusted deployed
application templates, and appearance defaults to `mode: 'light'` to match Camunda's host UI. To customize
before mounting a tab, set `window.camundaJsonFormsCockpit` with `config`, `mode`,
`theme`, `designSystem`, `external`, `rendererSettings` or `readonly`. Explicitly
set `config.jsonformsExtended.security.allowScriptEvaluation: false` when the
resources should not execute templates. This does not change generic element
trust defaults, which stay disabled. The adapter does not replace Camunda's API
or import any successor-specific admin-console behavior.

## Submission lifecycle and host navigation

`submit-response` remains an observation of HTTP transport. Navigate or dismiss a
form using `submission-accepted`, whose **object** detail contains `action`,
`taskId`, `processInstanceId`, `instance` (start forms), `response`, and `stale`.
Ignore stale events for navigation. Resolve and non-interrupting escalation may
leave a task active; refresh its state rather than assuming completion.

```js
form.addEventListener('submission-accepted', (event) => {
  if (event.detail.stale) return;
  status.textContent = `Accepted action: ${event.detail.action}`;
});
form.addEventListener('instance-superseded', (event) => {
  // Retain this id for reconciliation; it belongs to an obsolete/disconnected view.
  console.info('Started instance:', event.detail.processInstanceId);
});
```

A successful single start form becomes read-only; `restart()` explicitly loads a
new start form. An uncertain start stays blocked across refresh, disconnect and
binding echoes. A redirect, an interceptor-replaced response, a missing instance
id, a network failure, or an untrusted 5xx cannot authorize another start. An
unchanged 4xx refusal remains retryable. Request-interceptor failures before the
write is sent are not submissions. Reads are cancelable; in-flight starts retain
their response so a late engine id is not discarded.

If the host has independently established the accepted instance id, call
`await form.reconcileInstance(verifiedInstanceId)` to resume it. The normal
`processInstanceId` setter does not release an uncertain-start guard. The workflow
checks that the reconciled instance belongs to its configured definition/tenant.
The client does not search for a guessed instance or provide server idempotency.

Custom `handle-action` listeners may assign `event.detail[0].callback`, including
an async function. The element invokes it once and awaits it while busy. Failures
produce the normal error notice/event. Server errors with no visible control
(including root and hidden-field errors) are listed in an accessible summary.

## Tasklist configuration

Spring applications can override Tasklist JSON Forms settings separately from
Cockpit:

```yaml
camunda:
  jsonforms:
    tasklist:
      config:
        restrict: true
        trim: false
        enableFilterErrorsBeforeTouch: true
        filterErrorKeywordsBeforeTouch: [required]
        jsonformsExtended:
          security:
            allowScriptEvaluation: false
```

The host fetches only this frontend map from
`<camunda-webapp-path>/app/tasklist/scripts/jsonforms/config.json`, with no caching,
and merges it over its existing defaults. No unrelated application properties are
exposed. Standalone Tomcat uses `JSONFORMS_TASKLIST_CONFIG`, a JSON object with the
same renderer settings. Light mode and native engine/session bindings stay owned
by the adapter. A missing endpoint on an older server retains the previous defaults;
other configuration failures are shown rather than silently ignored.

Both Camunda hosts and generic elements hide required-field messages until the
field first loses focus. Other schema errors remain visible; server submission
errors are shown immediately. Set `enableFilterErrorsBeforeTouch: false` to show
required errors immediately too. Filtering changes presentation, not submission
validation.

The [demo application.yaml](../../../demo/src/main/resources/application.yaml)
provides a commented renderer profile shared by Tasklist and Cockpit through a
YAML anchor. It lists common control, array, layout, template, Markdown and security
settings. Optional locale/control-dependent overrides remain commented instead of
forcing one format on every renderer. Add overrides under either host independently.

## Shadcn styling inside Camunda

The components use the published JSON Forms Svelte shadcn theme and the same
shadcn control components as its demo. Styles stay inside the shadow root. Camunda
uses a 10px document root, so the bundle normalizes rem lengths to the shadcn 16px
baseline. It also initializes Tailwind 4 custom-property defaults inside that root:
shadow styles do not reliably register `@property` declarations, which otherwise
leaves borders and focus effects without their required CSS values. No global
Camunda styles or custom-property registrations are changed.

## Appearance settings element

The workflow distribution also registers `<camunda-jsonforms-appearance>`, a
reusable shadcn settings panel. Bind it by `for="id"` or set its `target` property
to a form/workflow element. It controls preset, theme, radius, installed font
family, mode, language, primary colour override, font size, density, validation
visibility, notice placement and custom CSS. Appearance changes preserve drafts
and do not reload forms or make engine requests.

```html
<camunda-jsonforms-workflow
  id="request"
  process-definition-key="public-parallel-review"
></camunda-jsonforms-workflow>
<camunda-jsonforms-appearance
  for="request"
  storage-key="request-appearance"
></camunda-jsonforms-appearance>
```

`storage-key` optionally persists presentation settings in local storage. The
`value` property accepts partial settings, and `appearance-change` emits the
current settings in its object detail. `reset()` restores the target's initial
appearance. The panel includes copyable embed markup. Existing form configuration
is preserved; only the visited-field error-display preference is merged into it.
Fonts use available local fonts and system fallbacks; the panel does not fetch
fonts. Custom CSS is applied inside the target's shadow root.

Workflow notices use shadcn Alert with a **Dismiss notification** action. Dismissal
clears the notice without changing the current form or making requests. Workflow
errors that require recovery retain their Refresh/Restart actions.

### File uploads stored as URIs

Use `options: { "format": "file" }` on a string Control to select the file picker
explicitly. With `format: "uri"` in the JSON Schema, uploads remain full data URIs.
Keep `contentMediaType: "image/png"` for the PNG picker hint; omit
`contentEncoding: "base64"`, which describes raw Base64 rather than a data URI.
