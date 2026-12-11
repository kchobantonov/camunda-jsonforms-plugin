# Camunda JSON Forms workflow web component

Package: `@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent`.
An embeddable Camunda 7 process and user-task UI: start or resume an instance,
follow sequential or parallel user tasks, and display waiting/completion states.
The target server must have the Camunda JSON Forms integration installed.

[Server Maven setup](https://github.com/kchobantonov/camunda-jsonforms-plugin/blob/master/plugin/README.md) · [Runnable demo](https://github.com/kchobantonov/camunda-jsonforms-plugin/blob/master/demo/README.md) · [Full component API](https://github.com/kchobantonov/camunda-jsonforms-plugin/blob/master/plugin-ui/packages/camunda-jsonforms-ui/README.md)

## Install

The registry command below uses the public package name. Before its first release,
build the checkout and install its standalone archive from the repository root:

```sh
mvn -B -DskipBrowserTests=true clean verify
npm install ./plugin-ui/.artifacts/*.tgz
```

For a published release:

```sh
npm install @chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent
```

```ts
import '@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent';
```

```html
<camunda-jsonforms-workflow
  url="/engine-rest"
  process-definition-key="parallel-review"
  start-mode="form"
></camunda-jsonforms-workflow>
```

## Register a tag with application defaults

The npm package name does not determine the HTML tag: the default import already
registers `<camunda-jsonforms-workflow>`. For a different tag or application defaults,
import only the side-effect-free `/define` entry instead of the package root:

```ts
import { define } from '@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent/define';

define('camunda-jsonforms-workflow', {
  url: '/my-camunda/engine-rest',
  startMode: 'form',
  config: { enableFilterErrorsBeforeTouch: true },
});
```

```html
<camunda-jsonforms-workflow process-definition-key="parallel-review"></camunda-jsonforms-workflow>
```

You can register a different tag, such as `loan-workflow`, using the same factory.
It returns the element constructor, so `const Workflow = define('loan-workflow', defaults)`
also supports `new Workflow()` with typed options. Each tag gets its own defaults.
The first registration of a tag wins; importing the automatic package root before
calling `define` prevents customizing the already-registered default tag.

Per-element attributes and properties override registration defaults; the last
assignment wins. Removing an attribute or assigning `undefined` restores the default.
`config` merges recursively with the default config; other options replace their
corresponding defaults. Nested `config` values can be cleared with `null`. Plain
objects and arrays in registration defaults are copied per instance, and interceptor
callbacks retain their functions. Defaults are client configuration, not server-side
constraints on submitted values.

Calling `define` also registers the shared `<camunda-jsonforms-appearance>` element,
so no separate package or registration call is needed:

```html
<camunda-jsonforms-workflow id="loan" process-definition-key="loan"></camunda-jsonforms-workflow>
<camunda-jsonforms-appearance for="loan"></camunda-jsonforms-appearance>
```

The appearance element can target any custom workflow tag by its element ID (or its
`target` property). Multiple workflow registrations reuse the same appearance
element definition. Importing `/define` alone still registers neither element.

Svelte, shadcn components, renderer dependencies and styles are included. The package-root module
registers `<camunda-jsonforms-workflow>` and
`<camunda-jsonforms-appearance for="workflow-id">`. It is a ready-made component;
consumers do not supply shadcn source components or a Tailwind build.

For standalone hosting, copy the complete `dist/` directory, including chunks,
assets and workers, and load `dist/camunda-jsonforms-workflow.js` with a module
script. This is not a single-file bundle. With a bundler, ensure its deployment
preserves the module's lazy-loaded assets.

Wait for `customElements.whenDefined('camunda-jsonforms-workflow')` before assigning
object properties, listeners, interceptors and engine identifiers. Use `interceptors`
for authentication; the component does not provide a login UI. Cross-origin hosting
requires matching server CORS and authentication configuration.

The companion `<camunda-jsonforms-form>` used by Tasklist/Cockpit ships in the server
plugin JAR and is not part of this npm package's public element registrations.

See the [properties and behavior guide](https://github.com/kchobantonov/camunda-jsonforms-plugin/blob/master/plugin-ui/packages/camunda-jsonforms-ui/README.md).
