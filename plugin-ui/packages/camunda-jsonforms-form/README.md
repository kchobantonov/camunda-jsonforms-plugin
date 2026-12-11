# Tasklist/Cockpit form component

Private package `@chobantonov/camunda-jsonforms-svelte-shadcn-form-webcomponent`.
It renders one start or task form for Camunda Tasklist and Cockpit. The Maven
plugin JAR embeds its distribution; this package is not published to npm.

[Server installation](../../../plugin/README.md) · [Frontend workspace](../../README.md) · [Component API](../camunda-jsonforms-ui/README.md)

## Use it through the server plugin

Install and enable the [Maven server plugin](../../../plugin/README.md), deploy your
BPMN and JSON form resources, and use a form key such as:

```text
embedded:app:webjars/forms/jsonforms.html?deployment=forms/request.form.json
```

Tasklist loads the embedded form host; Cockpit uses the plugin's form tabs. The
host integration supplies engine/session bindings and action handling. A host
application does not need to install this package from npm or compile Svelte.

For a separate website that starts/resumes processes and follows user tasks, use
the [public workflow package](../camunda-jsonforms-workflow/README.md).

## Maintain this entry

From `plugin-ui`, run:

```sh
pnpm install --frozen-lockfile
pnpm build
```

The build emits `dist/camunda-jsonforms-form.js` plus its chunks, assets, workers,
declarations and asset manifest. The module registers only `<camunda-jsonforms-form>`
with its fixed tag; it does not register the workflow or appearance elements.
Maven copies the complete distribution into the Tasklist and Cockpit resource paths.
Keep those resources together when changing the asset assembly.

Wait for `customElements.whenDefined('camunda-jsonforms-form')` before assigning
object properties to a manually hosted form. The [shared UI guide](../camunda-jsonforms-ui/README.md)
documents the properties, events, error UI and renderer options used by the hosts.
Run `mvn clean verify` from the repository root for frontend and server verification.
