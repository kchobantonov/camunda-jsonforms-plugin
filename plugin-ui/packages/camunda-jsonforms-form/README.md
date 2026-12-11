# camunda-jsonforms-form

Svelte JSON Forms with shadcn renderers. Import `camunda-jsonforms-form` from npm, or load
`dist/camunda-jsonforms-form.js` with `<script type="module">` for standalone hosting.
The module registers only `<camunda-jsonforms-form>`, using its fixed tag.
There is no custom-tag registration entry.

Copy the complete `dist/` directory, including chunks, assets and workers.
Wait for `customElements.whenDefined('camunda-jsonforms-form')` before assigning object
properties, listeners, interceptors and engine identifiers.

See the [workspace guide](../../README.md) for setup and the
[shared UI guide](../camunda-jsonforms-ui/README.md) for properties and behavior.
