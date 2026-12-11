# camunda-jsonforms-workflow

Svelte JSON Forms with shadcn renderers. Import `camunda-jsonforms-workflow` from npm, or load
`dist/camunda-jsonforms-workflow.js` with `<script type="module">` for standalone hosting.
The module registers `<camunda-jsonforms-workflow>` and the reusable
`<camunda-jsonforms-appearance for="workflow-id">` settings panel.
There is no custom-tag registration entry.

Copy the complete `dist/` directory, including chunks, assets and workers.
Wait for `customElements.whenDefined('camunda-jsonforms-workflow')` before assigning object
properties, listeners, interceptors and engine identifiers.

See the [workspace guide](../../README.md) for setup and the
[shared UI guide](../camunda-jsonforms-ui/README.md) for properties and behavior.
