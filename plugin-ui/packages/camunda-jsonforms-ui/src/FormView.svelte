<script lang="ts">
  import { JsonForms, createAjv } from '@chobantonov/jsonforms-svelte-extended';
  import { createCatalogTranslator } from '@chobantonov/jsonforms-svelte-renderer-common';
  import {
    shadcnRenderers,
    shadcnCells,
    PortalTargetContextSymbol,
    normalizeShadcnDesignSystem,
    buildShadcnDesignSystemCss,
  } from '@chobantonov/jsonforms-svelte-shadcn';
  import {
    shadcnExtendedRenderers,
    shadcnExtendedCells,
  } from '@chobantonov/jsonforms-svelte-shadcn-extended';
  import { setContext } from 'svelte';
  import InfoIcon from '@lucide/svelte/icons/info';
  import XIcon from '@lucide/svelte/icons/x';
  import * as Tabs from './lib/components/ui/tabs';
  import * as Alert from './lib/components/ui/alert';
  import { Button } from './lib/components/ui/button';
  import { Spinner } from './lib/components/ui/spinner';
  import { formConfiguration, mergeConfiguration, unplacedErrors } from './configuration';
  import { hostedCatalogs } from './host-localization';
  import type { createController } from './controller.svelte';
  import css from './styles.css?inline';
  import { isolatedStyles } from './styles';
  const baseStyles = isolatedStyles(css);
  import CamundaButtonRenderer from './CamundaButtonRenderer.svelte';
  let { controller, host }: { controller: ReturnType<typeof createController>; host: HTMLElement } =
    $props();
  const model = $derived(controller.state);
  const options = $derived(model.options);
  let container = $state<HTMLDivElement>();
  setContext(PortalTargetContextSymbol, () => container);
  const renderers = [
    ...shadcnRenderers,
    ...shadcnExtendedRenderers,
    {
      renderer: CamundaButtonRenderer,
      tester: (ui: any) => (ui.type === 'Button' && ui.action?.startsWith('camunda:') ? 10 : -1),
    },
  ];
  const cells = [...shadcnCells, ...shadcnExtendedCells];
  const i18n = $derived({
    locale: options.locale ?? 'en',
    translate: createCatalogTranslator(
      options.locale ?? 'en',
      controller.workflow
        ? mergeConfiguration(model.form?.translations, options.translations)
        : hostedCatalogs(model.form?.translations, options.translations),
    ),
  });
  const context = $derived({
    ...options.external,
    ...model.form,
    fetch: controller.fetch,
    camundaFormConfig: model.form?.camundaFormConfig,
    variables: model.form?.variables,
    uidata: model.form?.uidata,
    locale: options.locale,
  });
  const theme = $derived(normalizeShadcnDesignSystem(options.designSystem));
  const designCss = $derived(
    buildShadcnDesignSystemCss(theme, '[data-theme]', "[data-theme][data-mode='dark']"),
  );
  const registry = $derived(
    model.form?.uischemas?.map((entry) => ({
      ...entry,
      tester: entry.tester ?? (() => -1),
    })) as any,
  );
  const effectiveConfig = $derived({
    restrict: true,
    trim: false,
    enableFilterErrorsBeforeTouch: true,
    filterErrorKeywordsBeforeTouch: ['required'],
    ...formConfiguration(model.form?.config, options.rendererSettings, options.config),
    ...(model.additionalErrors.length ? { enableFilterErrorsBeforeTouch: false } : {}),
  });
  const summaryErrors = $derived(
    unplacedErrors(model.additionalErrors, model.form?.uischema, model.data, model.ajv),
  );
  const displayError = $derived(controller.displayError(model.error));
  const errorData = $derived({ error: displayError });
  const errorAjv = createAjv();
  const errorSchema = {
    type: 'object',
    properties: {
      error: {
        type: 'object',
        properties: Object.fromEntries(
          ['code', 'kind', 'message', 'phase', 'outcome', 'processInstanceId', 'taskId'].map(
            (key) => [key, { type: 'string', readOnly: true }],
          ),
        ),
      },
    },
  };
  const visibleUi = $derived.by(() => {
    const ui = model.form?.uischema;
    if (model.form?.camundaFormConfig && 'taskId' in model.form.camundaFormConfig) return ui;
    function filter(value: any): any {
      if (!value || typeof value !== 'object') return value;
      if (Array.isArray(value)) return value.map(filter).filter(Boolean);
      if (
        value.type === 'Button' &&
        value.action?.startsWith('camunda:') &&
        !value.action.startsWith('camunda:submit')
      )
        return null;
      return Object.fromEntries(Object.entries(value).map(([key, item]) => [key, filter(item)]));
    }
    return filter(ui);
  });
  $effect(() => {
    host.dataset.theme = options.theme ?? 'slate';
    host.dataset.mode = options.mode ?? (options.dark ? 'dark' : 'system');
    host.dataset.style = theme.style;
    host.dataset.iconLibrary = theme.iconLibrary;
    host.dataset.menuColor = theme.menuColor;
    host.dataset.menuAccent = theme.menuAccent;
  });
  $effect(() => {
    const root = host.shadowRoot;
    if (!root) return;
    let style = root.querySelector<HTMLStyleElement>('style[data-camunda-styles]');
    if (!style) {
      style = document.createElement('style');
      style.dataset.camundaStyles = '';
      if (options.nonce) style.nonce = options.nonce;
      root.prepend(style);
    }
    style.textContent =
      baseStyles + '\n' + isolatedStyles(designCss) + '\n' + (options.customStyle ?? '');
  });
  function errorAction(event: any) {
    const action =
      event.action === 'workflow:refresh'
        ? 'refresh'
        : event.action === 'workflow:restart'
          ? 'restart'
          : undefined;
    if (action && model.error?.actions.includes(action)) return controller[action]();
  }
</script>

<div
  bind:this={container}
  data-theme={options.theme ?? 'slate'}
  data-mode={options.mode ?? (options.dark ? 'dark' : 'system')}
  data-style={theme.style}
  data-icon-library={theme.iconLibrary}
  data-menu-color={theme.menuColor}
  data-menu-accent={theme.menuAccent}
  dir={options.rtl ? 'rtl' : 'ltr'}
  class="camunda-form"
>
  <svelte:element this={"slot"} name="styles"></svelte:element>
  <svelte:element this={"slot"} name="form-header"></svelte:element>
  {#if model.error}
    <Alert.Root
      class="camunda-workflow-error"
      variant={model.error.kind === 'suspended' ? 'default' : 'destructive'}
    >
      {#if host.querySelector('[slot="error"]')}
        <svelte:element this={"slot"} name="error"></svelte:element>
      {:else if options.errorUimodel}
        <svelte:boundary>
          <JsonForms
            data={errorData}
            schema={options.errorUimodel.schema ?? errorSchema}
            uischema={options.errorUimodel.uischema}
            {renderers}
            {cells}
            ajv={errorAjv}
            config={effectiveConfig}
            i18n={{
              locale: options.locale ?? 'en',
              translate: createCatalogTranslator(
                options.locale ?? 'en',
                controller.workflow
                  ? options.errorUimodel.translations
                  : hostedCatalogs(options.errorUimodel.translations),
              ),
            }}
            onhandleaction={errorAction}
          />
          {#snippet failed()}
            <Alert.Description>{displayError?.message}</Alert.Description>
            {#each model.error?.actions ?? [] as action (action)}<Button
                variant="outline"
                type="button"
                onclick={() => controller[action as 'refresh' | 'restart']()}
                >{controller.hostText(action, action)}</Button
              >{/each}
          {/snippet}
        </svelte:boundary>
      {:else}
        <Alert.Title>
          {i18n.translate(
            model.error.kind === 'suspended'
              ? 'camundaWorkflow.suspended.title'
              : 'camundaWorkflow.error.title',
            controller.hostText(
              model.error.kind === 'suspended' ? 'suspendedTitle' : 'errorTitle',
              model.error.kind === 'suspended' ? 'Workflow suspended' : 'Unable to continue',
            ),
          )}
        </Alert.Title>
        <Alert.Description>{displayError?.message}</Alert.Description>
        {#each model.error?.actions ?? [] as action (action)}<Button
            variant="outline"
            type="button"
            onclick={() => controller[action as 'refresh' | 'restart']()}
            disabled={model.loading}
            >{controller.hostText(action, action === 'refresh' ? 'Refresh' : 'Restart')}</Button
          >{/each}
      {/if}
    </Alert.Root>
  {:else if model.step?.kind === 'completed'}
    <div class="camunda-workflow-completed" role="status">
      <svelte:element this={"slot"} name="completed">Process completed.</svelte:element>
    </div>
  {:else if model.step?.kind === 'waiting'}
    <div class="camunda-workflow-waiting" role="status">
      <svelte:element this={"slot"} name="waiting">Waiting for the next task.</svelte:element
      ><Button variant="outline" onclick={() => controller.refresh()}
        >{controller.hostText('refresh', 'Refresh')}</Button
      >
    </div>
  {:else}
    {#if model.loading && !model.form}
      <div role="status" class="camunda-workflow-loading flex items-center gap-2">
        <Spinner aria-hidden="true" role="presentation" />
        <span>{controller.hostText('loading', 'Loading…')}</span>
      </div>
    {/if}
    {#snippet notice()}
      <Alert.Root class="camunda-workflow-notice mb-3">
        <InfoIcon aria-hidden="true" />
        <Alert.Description>{controller.noticeText()}</Alert.Description>
        <Alert.Action>
          <Button
            variant="ghost"
            size="icon-sm"
            aria-label={controller.hostText('dismiss', 'Dismiss notification')}
            onclick={controller.dismissNotice}
          >
            <XIcon aria-hidden="true" />
          </Button>
        </Alert.Action>
      </Alert.Root>
    {/snippet}
    {#snippet taskForm()}
      {#if model.notice && options.errorPlacement !== 'bottom'}{@render notice()}{/if}
      {#if summaryErrors.length && options.errorDisplay !== 'none'}
        <ul class="camunda-validation-summary" role="alert">
          {#each summaryErrors as error, index (index)}<li>
              {error.instancePath || controller.hostText('form', 'Form')}: {error.message}
            </li>{/each}
        </ul>
      {/if}
      {#if model.form}
        {#key model.revision}
          <JsonForms
            data={model.inputData}
            schema={model.form.schema}
            uischema={visibleUi}
            uischemas={registry}
            {renderers}
            {cells}
            ajv={model.ajv}
            {i18n}
            {context}
            external={context}
            config={effectiveConfig}
            readonly={options.readonly || model.busy || model.loading || model.startAccepted}
            validationMode={options.validationMode ?? 'ValidateAndShow'}
            additionalErrors={[...(options.additionalErrors ?? []), ...model.additionalErrors]}
            onchange={controller.change}
            onhandleaction={controller.action}
            ondiagnostic={(detail) => controller.emit('diagnostic', detail)}
          />
        {/key}
      {/if}
      {#if model.notice && options.errorPlacement === 'bottom'}{@render notice()}{/if}
    {/snippet}
    {#if model.step?.tasks && model.step.tasks.length > 1 && options.taskSelection !== 'first'}
      <Tabs.Root
        bind:value={
          () => model.step?.task?.id ?? '',
          (id) => {
            if (id && id !== model.step?.task?.id && !model.busy && !model.loading)
              void controller.selectTask(id);
          }
        }
      >
        <Tabs.List aria-label="Active tasks" class="camunda-workflow-tasks">
          {#each model.step.tasks as task (task.id)}
            <Tabs.Trigger value={task.id} disabled={model.busy || model.loading}>
              {i18n.translate(
                'camundaWorkflow.task.' + task.taskDefinitionKey,
                task.name ?? task.id,
              )}
            </Tabs.Trigger>
          {/each}
        </Tabs.List>
        {#each model.step.tasks as task (task.id)}
          <Tabs.Content value={task.id}>
            {#if model.step.task?.id === task.id}{@render taskForm()}{/if}
          </Tabs.Content>
        {/each}
      </Tabs.Root>
    {:else}
      {@render taskForm()}
    {/if}
  {/if}
  <svelte:element this={"slot"} name="form-footer"></svelte:element>
  {#if model.busy}
    <p class="sr-only" role="status" aria-live="polite">
      {controller.hostText('submitting', 'Submitting…')}
    </p>
  {:else if model.loading && model.form}
    <div class="flex items-center gap-2" role="status" aria-live="polite">
      <Spinner aria-hidden="true" role="presentation" />
      <span>{controller.hostText('loading', 'Loading…')}</span>
    </div>
  {/if}
</div>
