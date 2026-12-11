# Camunda Forms UI

Svelte 5 JSON Forms with the current shadcn base and extended renderers. The
framework-independent Camunda client is in `packages/camunda`; both custom
elements share the view in `packages/camunda-jsonforms-ui`.

Use Node 22.22+ and pnpm 10.28.2. The catalog, compiler override and Vite Plus
commands follow the sibling `jsonforms-svelte` workspace. UI packages are not
published by Maven.

## Package guides

| Package                                                             | Role                                                                                 |
| ------------------------------------------------------------------- | ------------------------------------------------------------------------------------ |
| [Workflow component](packages/camunda-jsonforms-workflow/README.md) | Public ready-made workflow and appearance elements, including `/define` registration |
| [Form component](packages/camunda-jsonforms-form/README.md)         | Private Tasklist/Cockpit form entry bundled in the Maven plugin                      |
| [Shared UI](packages/camunda-jsonforms-ui/README.md)                | Private Svelte controller, views, properties/events and renderer integration         |
| [Core](packages/camunda/README.md)                                  | Private Camunda transport, variables and workflow orchestration                      |

See the [server Maven guide](../plugin/README.md) for enabling the backend, the
[demo guide](../demo/README.md) for a running example, and
[release procedure](../docs/releasing.md) for publication.

## Install and develop

All five JSON Forms Svelte dependencies use the published npm release `2.1.0`.
A clean build needs only this repository and registry access; no sibling checkout,
local renderer archives or renderer overrides are required.

```sh
cd plugin-ui
pnpm install --frozen-lockfile
pnpm build
pnpm test
```

`pnpm check`, `pnpm lint`, and `pnpm check-format` check the workspace. Browser
tests use Playwright Chromium; install it with `pnpm --filter
camunda-jsonforms-ui exec playwright install chromium`
if absent. All test files belong in a **`tests/` directory beside `src/`** in
each package. Never put tests under `src/`.

## App-owned shadcn components

`packages/camunda-jsonforms-ui/src/lib/components/ui` contains the committed Svelte
sources for the base and extended renderer requirements, including transitive
`input-group` and `toggle` components. Stepper, Tags Input and Color Picker are
reviewed source copies from shadcn-svelte-extras. There is no skin package or
runtime Extras package. Dependency installation does not overwrite these components.

See [the UI maintenance guide](packages/camunda-jsonforms-ui/SHADCN.md) for the
component list, source revisions, retained adaptations and update procedure.

## Browser distribution

The internal form package is
`@chobantonov/camunda-jsonforms-svelte-shadcn-form-webcomponent`; the public
workflow package is `@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent`.
Their directories, output filenames and HTML tags retain the short
`camunda-jsonforms-form` and `camunda-jsonforms-workflow` names. Each has its own `dist/` with chunks,
styles, fonts and editor workers. Copy the **complete `dist` directory**;
these entries are not literal single-file bundles. No host Svelte runtime,
external stylesheet or CDN is required. The workflow entry also registers
`<camunda-jsonforms-appearance>` for live presentation settings.
Its `/define` export provides explicit custom-tag registration and application
defaults without automatic tag registration; see [registration examples](packages/camunda-jsonforms-workflow/README.md#register-a-tag-with-application-defaults).

The build also emits an explicit asset manifest for the Cockpit REST allowlist.
Maven copies the distribution to the Tasklist asset directory and the Cockpit
plugin's static assets. The existing Tasklist embedded form keeps its form key
and tag. Cockpit adds JSON Forms tabs on process definitions and instances.
The independent Java demo serves a parallel-review workflow at `/workflow/`.
Its page and CSS live in `demo/src/main/resources/static/workflow`; its
TypeScript host belongs to `demo/frontend`. The demo Maven build compiles the
host to JS and copies the complete workflow component distribution into its
static assets. `plugin-ui` contains no demo host and does not build the demo.

```html
<script type="module" src="./vendor/camunda-jsonforms-workflow.js"></script>
<camunda-jsonforms-workflow
  url="/engine-rest"
  process-definition-key="parallel-review"
  start-mode="form"
  location-param="workflow"
></camunda-jsonforms-workflow>
```

Wait for `customElements.whenDefined(...)` before setting object properties.
Use `interceptors` to supply authentication; the component has no login UI.
Camunda transport/change/action events keep array `detail`. Workflow state
events (`step-change`, `workflow-error`, `instance-started`,
`instance-completed`) use objects. All events bubble and cross shadow roots.

## npm packaging and releases

`pnpm pack:ui` prepares one standalone workflow npm archive in `.artifacts/`.
The manifest contains the public scoped name and no runtime workspace dependencies.
The form and shared implementation packages stay private; their compiled assets
ship inside the Maven plugin JAR. The packer retains the project and bundled
third-party licenses. Copy the complete workflow `dist/` when self-hosting it.

```sh
npm install @chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent
```

```ts
import '@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent';
```

The workflow starts/resumes a process instance and follows its user tasks; its
HTML tag remains `<camunda-jsonforms-workflow>`. Svelte, shadcn components and styles
are bundled, so consumers do not supply them. Custom renderer/source-component
packaging is not part of this release contract.

From the repository root, `mvn clean verify` builds both components, runs frontend
lint/format/fallow checks, core and browser tests, packages the workflow tarball,
and builds/tests the Java plugin and demo. Maven also checks the demo frontend
with shared Vite+ settings and its own fallow configuration. Chromium is installed
automatically; Linux hosts need Playwright's system libraries installed first.
Use `-DskipBrowserTests=true` to skip only browser installation/tests; core tests
and the other checks still run. `mvn package` builds artifacts without the
additional checks bound to `verify`.

See [release procedure](../docs/releasing.md) for GitHub workflows,
registry setup, version preparation and Maven Central requirements.

The shadcn renderer API delegates UI primitives to a host alias pointing to our
committed `camunda-jsonforms-ui/src/lib/components/ui` source. Published renderer
releases are pinned in the workspace catalog and registry lockfile. Validate dependency
upgrades with the build, browser, packing and Camunda integration checks.

The demo owns its live integration checks. Run
`pnpm --dir ../demo/frontend test:integration` against a running Java demo;
see `demo/frontend/README.md` for configuration.

## VS Code and Fallow

Open `../camunda-jsonforms.code-workspace`: `plugin-ui` is the first workspace
folder, followed by `camunda-jsonforms-plugin` for the whole repository.
The workspace recommends the Fallow and Svelte extensions. Fallow resolves
`.fallowrc.json` from the first folder, so it analyzes the pnpm workspace.

`pnpm fallow:check` checks dead code and dependencies in CI.
`pnpm fallow` shows findings; `pnpm fallow:report` writes `.fallow/report.json`.
The config checks unused code/dependencies, unresolved imports and cycles.
Build-only declaration/config inputs are support entries. Copied shadcn and Extras
primitives are excluded from finding reports, duplication and complexity metrics
so upstream component APIs remain intact. Fallow still resolves their imports and
checks their runtime dependencies. Application code remains fully checked.

## Coverage and backend quality

`pnpm test:coverage` generates HTML, LCOV and JSON coverage for the TypeScript core
and Svelte UI/component entries. The V8 provider is pinned to the Vitest version
bundled by Vite+; keep the runner and provider aligned when upgrading.

Maven `verify` runs those coverage scripts alongside the Java/POM checks and JaCoCo.
See [coverage reports](../coverage/README.md) for scope and output locations, and
[Java/POM quality rules](../config/README.md) for the backend formatter and API checks.
