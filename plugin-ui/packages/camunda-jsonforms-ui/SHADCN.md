# Shadcn component ownership

This package owns the Svelte source in `src/lib/components/ui`. The renderer's
`@jsonforms-svelte-shadcn-ui/*` imports resolve there through Vite and TypeScript.
`$lib` points to `src/lib`; `components.json` configures the CLI to use the same
locations and `src/styles.css`. Tailwind scans the local components explicitly.

Prefer shadcn components whenever an appropriate component is available, including
workflow notices, errors, action buttons, and loading indicators.

The initial manual installation copies the reviewed sources from the sibling
`jsonforms-svelte` webcomponent host, omitting generated declarations and unused
`sheet` and `scroll-area` components. Versions of the runtime dependencies remain
in `package.json`, the workspace catalog and `pnpm-lock.yaml`.

## Installed components

The base renderer guide requires:

```text
accordion avatar badge breadcrumb button calendar card checkbox collapsible
command dialog field input input-otp item label native-select popover radio-group
resizable select separator slider switch table tabs textarea toggle-group tooltip
```

The extended renderer additionally requires `progress` and `color-picker`.
`input-group` and `toggle` are transitive component dependencies. Base renderers
also use `stepper` and `tags-input`. The workflow host adds official `alert` and
`spinner` components. Cockpit uses official `sheet` for its side panel. There are 38 component directories in total.

`paneforge` supports resizable panes. `runed` and `svelte-toolbelt` support the
Extras state helpers. These are ordinary direct dependencies of this package,
alongside Bits UI, Lucide, internationalized date utilities and Tailwind helpers.

## Source and licenses

[shadcn-source.json](shadcn-source.json) records the source checkout commit,
official Nova registry revision and accepted component digests from that checkout,
and the Extras manifests. Those accepted digests describe the sibling baseline;
local formatting may differ. This migration uses:

- Official registry: `23daf0e26e65e247e49a18b9757b19c4f95437e0`, Nova style.
- Extras: `b18b6301951a519aea96ac791a881c547cea44be`.

`hostAdditions` records Alert, Spinner, and Sheet from that same pinned Nova registry.
Spinner resolves its upstream icon placeholder to Lucide's loader-circle icon.
The owned Button adds Spinner when `aria-busy` is true; the external JSON Forms
renderer already supplies this state for the active action. This host adapter
preserves the renderer's action handling, disabled state, and label behavior.

The reviewed copies retain icon alias resolution and Resizable layout forwarding.
Stepper retains registration cleanup and trigger DOM ordering. Tags Input retains
localized removal labels. Color Picker retains typed state and portal forwarding
for its format selector. JSON Forms behavior belongs in the renderer packages.
`ui/utils.ts` is a host integration helper and must survive component updates.

`ui/LICENSE` preserves the shadcn-svelte MIT notice;
`ui/LICENSE.jsonforms-svelte` preserves the source project's MIT notice. Each
Extras directory includes its own MIT license and attribution. `pnpm pack:ui`
includes all five notices in both standalone distributions.

## Updating

Follow the renderer guides as well as the official
[manual installation](https://www.shadcn-svelte.com/docs/installation/manual) and
[components.json](https://www.shadcn-svelte.com/docs/components-json) documentation.
The sibling renderer guides are `packages/jsonforms-svelte-shadcn/README.md` and
`packages/jsonforms-svelte-shadcn-extended/README.md` in `jsonforms-svelte`.

The installed CLI can add official components from this package directory:

```sh
pnpm exec shadcn-svelte add <component>
```

Review generated source and dependencies before accepting updates. The CLI
registry changes independently of the CLI version. Preserve the Nova style,
reviewed host adapters and current renderer API when updating existing copies;
use the sibling project's pinned upstream staging procedure documented in
`docs/shadcn-maintenance.md` for reproducible source updates. Refresh
`shadcn-source.json` when adopting a new baseline.

Extras are separate copied components, not official CLI component names. Follow
`docs/shadcn-extras-upstream-review.md` in the sibling repository and review each
pinned component update, retaining its adapters and license. Do not replace the
local tree automatically when preparing renderer archives.

Run `pnpm check`, `pnpm lint`, `pnpm test`, `pnpm build`, `pnpm pack:ui` and
`pnpm fallow:check` from the workspace root. Copied primitives are excluded from
Fallow finding, duplication and complexity reports to preserve their upstream
APIs; their imports and runtime dependencies remain analyzed. Type checking,
formatting and linting include the copied source.
