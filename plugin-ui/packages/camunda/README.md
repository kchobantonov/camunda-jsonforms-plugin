# Camunda JSON Forms core

Private TypeScript package `@chobantonov/camunda-jsonforms`. It provides the
Camunda REST transport, form/resource loading, variable conversion, submission
lifecycle and process/user-task orchestration used by both web components.
It contains no Svelte or shadcn view components.

[Frontend workspace](../../README.md) · [Shared UI implementation](../camunda-jsonforms-ui/README.md) · [Public workflow component](../camunda-jsonforms-workflow/README.md)

## Consumers

This package is bundled into the form/workflow distributions and is not published
separately to npm. Applications should use the public workflow component or the
server plugin's embedded form integration. Workspace contributors import the core
through `@chobantonov/camunda-jsonforms`.

The package root exports its core APIs from `src/core`: engine/resource clients,
form lifecycle and validation helpers, typed variable conversion and workflow
resolution. Treat changes here as changes to the behavior of both UI products.

## Build and verify

From `plugin-ui`, install the workspace dependencies and run:

```sh
pnpm install --frozen-lockfile
pnpm --filter @chobantonov/camunda-jsonforms build
pnpm --filter @chobantonov/camunda-jsonforms test
pnpm --filter @chobantonov/camunda-jsonforms test:coverage
```

The build emits JavaScript and declarations to `lib/`. Tests live in `tests/`;
shared variable-mapping fixtures live in `spec/` and are also consumed by the
server Java tests. Keep client/server mapping behavior aligned when editing them.

Use `pnpm lint`, `pnpm check-format`, and `pnpm fallow:check` from the frontend
workspace for the shared quality checks, or `mvn clean verify` from the repository
root to include the Java integration. Package versions follow the Maven release
version; this does not make the core a separately published npm product.
