import { formConfiguration } from './configuration';
import { hostedCatalogs, hostedError, hostedText } from './host-localization';
import { hostMessages } from './host-i18n.js';
import {
  CamundaFormApi,
  RestClient,
  writeOutcome,
  type WriteProgress,
  WorkflowCancelled,
  WorkflowError,
  checkFormState,
  describeError,
  resolveTaskStep,
  resolveWorkflowStart,
  isAction,
  isTaskIdConfig,
  type CamundaFormContext,
  type WorkflowStep,
  type WorkflowConfig,
  type FetchInterceptor,
} from '@chobantonov/camunda-jsonforms';
import type { ErrorObject } from 'ajv';
import isEqual from 'lodash/isEqual';
import { createAjv } from '@chobantonov/jsonforms-svelte-extended';
import { tick } from 'svelte';
import { createCatalogTranslator } from '@chobantonov/jsonforms-svelte-renderer-common';

export interface ErrorUimodel {
  schema?: any;
  uischema: any;
  translations?: Record<string, any>;
}
export interface ErrorState {
  code: string;
  kind: string;
  message: string;
  phase: 'load' | 'start' | 'submit' | 'resolve';
  outcome: 'not-submitted' | 'rejected' | 'accepted' | 'unknown';
  processInstanceId?: string;
  taskId?: string;
  recoverable: boolean;
  actions: string[];
}
export interface ElementOptions extends WorkflowConfig {
  schema?: any;
  uischema?: any;
  uischemas?: any[];
  data?: any;
  config?: Record<string, any>;
  external?: Record<string, unknown>;
  rendererSettings?: Record<string, unknown>;
  additionalErrors?: ErrorObject[];
  readonly?: boolean;
  validationMode?: 'ValidateAndShow' | 'ValidateAndHide' | 'NoValidation';
  locale?: string;
  mode?: string;
  dark?: boolean;
  theme?: string;
  designSystem?: any;
  rtl?: boolean;
  customStyle?: string;
  nonce?: string;
  translations?: Record<string, any>;
  interceptors?: FetchInterceptor[];
  errorUimodel?: ErrorUimodel;
  taskSelection?: 'choose' | 'first';
  locationParam?: string;
  restartOnComplete?: boolean;
  errorDisplay?: 'inline' | 'none';
  errorPlacement?: 'top' | 'bottom';
}
export function createController(host: HTMLElement, workflow: boolean) {
  const state = $state({
    options: {
      url: '/engine-rest',
      locale: 'en',
      mode: 'system',
      theme: 'slate',
      config: {},
    } as ElementOptions,
    form: null as CamundaFormContext | null,
    step: null as WorkflowStep | null,
    loading: false,
    busy: false,
    data: {} as any,
    inputData: {} as any,
    errors: [] as ErrorObject[],
    additionalErrors: [] as ErrorObject[],
    error: null as ErrorState | null,
    notice: '',
    noticeError: null as ReturnType<typeof describeError> | null,
    startAccepted: false,
    instanceId: undefined as string | undefined,
    ajv: createAjv(),
    revision: 0,
  });
  let abort: AbortController | undefined;
  let generation = 0;
  let readLocation = false;
  let uncertainStart = false;
  let connected = false;
  let epoch = 0;
  let pendingRefresh = false;
  const inputErrors = new Map<string, unknown>();
  const drafts = new Map<string, { data: any; initial: any; schema: any }>();
  const api = new CamundaFormApi();
  function emit(type: string, ...detail: any[]) {
    host.dispatchEvent(new CustomEvent(type, { detail, bubbles: true, composed: true }));
  }
  function event(type: string, detail: any) {
    host.dispatchEvent(new CustomEvent(type, { detail, bubbles: true, composed: true }));
  }
  function client(phase: 'load' | 'submit', signal?: AbortSignal) {
    return new RestClient(state.options.interceptors, {
      locale: state.options.locale,
      signal,
      emit,
      phase,
    });
  }
  function workflowConfig(): WorkflowConfig {
    return {
      ...state.options,
      processInstanceId: state.instanceId ?? state.options.processInstanceId,
    };
  }
  function formConfig() {
    const o = state.options;
    return o.taskId
      ? { url: o.url, taskId: o.taskId }
      : o.processDefinitionId
        ? { url: o.url, processDefinitionId: o.processDefinitionId }
        : o.processDefinitionKey
          ? { url: o.url, processDefinitionKey: o.processDefinitionKey, tenantId: o.tenantId }
          : undefined;
  }
  function draftKey(step = state.step, form = state.form) {
    if (step?.task?.id) return step.task.id;
    if (step?.kind === 'start' && form && !isTaskIdConfig(form.camundaFormConfig)) {
      const config = form.camundaFormConfig;
      return (
        'start:' +
        ('processDefinitionId' in config ? config.processDefinitionId : config.processDefinitionKey)
      );
    }
    return undefined;
  }
  function rememberDraft() {
    const id = draftKey();
    if (id && state.form)
      drafts.set(id, {
        data: structuredClone($state.snapshot(state.data)),
        initial: structuredClone($state.snapshot(state.form.data)),
        schema: structuredClone($state.snapshot(state.form.schema)),
      });
  }
  function showForm(form: CamundaFormContext) {
    state.form = form;
    const key = draftKey(state.step, form);
    const draft = key ? drafts.get(key) : undefined;
    if (draft && (!isEqual(draft.initial, form.data) || !isEqual(draft.schema, form.schema))) {
      state.notice =
        'The form changed on the server. Your previous draft was discarded; review the refreshed values.';
      if (key) drafts.delete(key);
    }
    state.data =
      draft && isEqual(draft.initial, form.data) && isEqual(draft.schema, form.schema)
        ? draft.data
        : form.data;
    // Treat JSON Forms data as an input snapshot. Reflecting each emitted edit
    // back into its data prop interrupts the renderer's pending-action flush.
    state.inputData = state.data;
    state.additionalErrors = [];
    state.ajv = createAjv(
      () => ({
        locale: state.options.locale ?? 'en',
        translate: createCatalogTranslator(
          state.options.locale ?? 'en',
          workflow
            ? state.form?.translations
            : hostedCatalogs(state.form?.translations, state.options.translations),
        ),
      }),
      () =>
        formConfiguration(state.form?.config, state.options.rendererSettings, state.options.config),
      [],
      String((form.schema as any)?.$schema).includes('2020-12') ? 'draft-2020-12' : 'draft-07',
    );
    const copy = typeof form.schema === 'boolean' ? form.schema : { ...form.schema };
    if (typeof copy === 'object') delete (copy as Record<string, unknown>).$id;
    state.ajv.addSchema(copy, '/');
    state.revision++;
  }
  function accept(step: WorkflowStep) {
    state.step = step;
    if (step.processInstanceId) state.instanceId = step.processInstanceId;
    if (step.form) showForm(step.form);
    else state.form = null;
    state.error = null;
    syncLocation(step);
    event('step-change', {
      ...step,
      form: undefined,
      formKey: step.form?.taskForm?.key,
      variables: step.form?.variables,
    });
    if (step.kind === 'completed')
      event('instance-completed', { processInstanceId: step.processInstanceId, state: step.state });
    if (step.kind === 'completed' && state.options.restartOnComplete)
      queueMicrotask(() => restart());
  }
  function syncLocation(step: WorkflowStep) {
    if (!state.options.locationParam || !step.processInstanceId) return;
    const url = new URL(location.href);
    url.searchParams.set(state.options.locationParam, step.processInstanceId);
    if (step.task) url.searchParams.set(state.options.locationParam + '-task', step.task.id);
    else url.searchParams.delete(state.options.locationParam + '-task');
    history.replaceState(history.state, '', url);
  }
  function failure(error: unknown, phase: ErrorState['phase'], outcome: ErrorState['outcome']) {
    const description = describeError(error);
    state.error = {
      code: description.code,
      kind: description.kind,
      message: description.message,
      phase,
      outcome,
      processInstanceId: state.instanceId,
      taskId: state.step?.task?.id,
      recoverable: !uncertainStart,
      actions: uncertainStart
        ? []
        : [
            'refresh',
            ...(!state.instanceId &&
            (state.options.processDefinitionId || state.options.processDefinitionKey)
              ? ['restart']
              : []),
          ],
    };
    event('workflow-error', $state.snapshot(state.error));
  }
  async function refresh() {
    if (!connected || uncertainStart || state.startAccepted) return;
    if (state.busy) {
      pendingRefresh = true;
      return;
    }
    if (inputErrors.size) {
      failure([...inputErrors.values()][0], 'load', 'not-submitted');
      return;
    }
    pendingRefresh = false;
    readLocationOnce();
    const editor = host.shadowRoot?.activeElement;
    if (editor instanceof HTMLElement) editor.blur();
    await tick();
    if (!connected) return;
    rememberDraft();
    const token = ++generation;
    const operationEpoch = epoch;
    abort?.abort();
    abort = new AbortController();
    state.loading = true;
    state.error = null;
    state.notice = '';
    let directStartAttempted = false;
    try {
      const config = formConfig();
      if (
        workflow &&
        (state.options.processDefinitionKey ||
          state.options.processDefinitionId ||
          state.instanceId ||
          state.options.processInstanceId)
      ) {
        const step = await resolveWorkflowStart(
          client('load', abort.signal),
          workflowConfig(),
          (instance) => {
            const stale = token !== generation || !connected;
            uncertainStart = false;
            if (epoch === operationEpoch) {
              state.instanceId = instance.id;
              state.error = null;
            }
            event(stale ? 'instance-superseded' : 'instance-started', {
              processInstanceId: instance.id,
              instance,
            });
          },
          () => {
            directStartAttempted = true;
            state.busy = true;
            uncertainStart = true;
          },
        );
        if (generation === token) accept(step);
      } else if (!workflow && config) {
        await checkFormState(client('load', abort.signal), config);
        const form = await api.loadForm(client('load', abort.signal), config);
        if (generation === token) {
          state.step = { kind: isTaskIdConfig(config) ? 'task' : 'start' };
          showForm(form);
        }
      } else {
        state.step = null;
        showForm({
          camundaFormConfig: { url: state.options.url, processDefinitionId: '' },
          schema: state.options.schema ?? { type: 'object', properties: {} },
          uischema: state.options.uischema,
          data: state.options.data ?? {},
          variables: {},
          translations: state.options.translations ?? {},
          uischemas: state.options.uischemas,
        });
      }
    } catch (error) {
      if (directStartAttempted && error instanceof Error && 'outcome' in error)
        uncertainStart = (error as any).outcome === 'unknown';
      if (operationEpoch !== epoch || error instanceof WorkflowCancelled) return;
      if (generation !== token && !directStartAttempted) return;
      const outcome = describeError(error).outcome;
      if (workflow && directStartAttempted && !state.instanceId)
        uncertainStart = outcome === 'unknown';
      const started = directStartAttempted && Boolean(state.instanceId);
      failure(
        error,
        started ? 'resolve' : directStartAttempted ? 'start' : 'load',
        started
          ? 'accepted'
          : uncertainStart
            ? 'unknown'
            : directStartAttempted
              ? 'rejected'
              : 'not-submitted',
      );
      emit('load-error', error);
    } finally {
      if (generation === token) state.loading = false;
      if (directStartAttempted) state.busy = false;
      if (
        connected &&
        (pendingRefresh || (generation !== token && state.instanceId)) &&
        !uncertainStart
      )
        void refresh();
    }
  }
  async function action(source: any) {
    if (
      state.busy ||
      state.loading ||
      state.error ||
      state.options.readonly ||
      state.startAccepted ||
      !state.form
    )
      return;
    if (!isAction(source.action)) {
      state.busy = true;
      try {
        emit('handle-action', source);
        const callback = source.callback;
        // The renderer also invokes callbacks after this handler returns.
        // Consume it here so busy/error handling covers exactly one invocation.
        delete source.callback;
        await callback?.(source);
      } catch (error) {
        state.notice = error instanceof Error ? error.message : String(error);
        emit('submit-error', error, describeError(error));
      } finally {
        state.busy = false;
        if (pendingRefresh) void refresh();
      }
      return;
    }
    const form = state.form;
    const start = !isTaskIdConfig(form.camundaFormConfig);
    if (start && !source.action.startsWith('camunda:submit')) return;
    state.busy = true;
    state.additionalErrors = [];
    state.notice = '';
    const token = generation;
    const operationEpoch = epoch;
    const progress: WriteProgress = {};
    let accepted = false;
    let responseBody: any;
    try {
      await checkFormState(client('load'), form.camundaFormConfig);
      if (token !== generation || !connected) return;
      const element = source.element ?? {};
      const payload = Object.fromEntries(
        ['variables', 'errorCode', 'errorMessage', 'escalationCode'].map((key) => [
          key,
          source.params?.[key] ?? element[key],
        ]),
      );
      if (state.options.businessKey && start)
        Object.assign(payload, { businessKey: state.options.businessKey });
      if (start) uncertainStart = true;
      const response = await api.submitForm(
        client('submit'),
        form.schema,
        source.context?.data ?? state.data,
        form,
        source.action,
        payload,
        progress,
      );
      if (start) {
        responseBody = await response
          .clone()
          .json()
          .catch(() => undefined);
        if (typeof responseBody?.id !== 'string' || !responseBody.id)
          throw new WorkflowError(
            'INVALID_PROCESS_INSTANCE_RESPONSE',
            'The engine did not return a process instance id.',
          );
        uncertainStart = false;
        if (operationEpoch === epoch) {
          state.instanceId = responseBody.id;
          state.startAccepted = !workflow;
          state.error = null;
        }
        event(token === generation && connected ? 'instance-started' : 'instance-superseded', {
          processInstanceId: responseBody.id,
          instance: responseBody,
        });
      }
      accepted = true;
      const stale = token !== generation || !connected;
      event('submission-accepted', {
        action: source.action,
        taskId: isTaskIdConfig(form.camundaFormConfig) ? form.camundaFormConfig.taskId : undefined,
        processInstanceId: responseBody?.id ?? state.instanceId,
        response: response.clone(),
        instance: responseBody,
        stale,
      });
      const previousDraft = draftKey(state.step, form);
      if (previousDraft) drafts.delete(previousDraft);
      if (stale) {
        pendingRefresh = workflow && operationEpoch === epoch;
        return;
      }
      if (workflow) {
        abort?.abort();
        abort = new AbortController();
        const next = await resolveTaskStep(
          client('load', abort.signal),
          { ...workflowConfig(), taskId: undefined },
          state.instanceId!,
        );
        if (token === generation) accept(next);
      } else if (start) state.notice = 'Form submitted.';
    } catch (error) {
      const outcome = accepted ? 'accepted' : writeOutcome(progress);
      if (start) uncertainStart = outcome === 'unknown';
      if (operationEpoch !== epoch) return;
      if (outcome !== 'unknown') state.error = null;
      if (start && !state.instanceId) uncertainStart = outcome === 'unknown';
      if (error instanceof WorkflowCancelled && accepted) {
        pendingRefresh = true;
        return;
      }
      const description = describeError(error);
      // Another client can finish or suspend a task after it was displayed, or
      // even between our preflight read and the write. Reconcile by reading the
      // instance; never replay the action against the newly selected task.
      if (
        workflow &&
        !start &&
        !accepted &&
        connected &&
        token === generation &&
        state.instanceId &&
        (description.kind === 'suspended' ||
          (description.kind !== 'validation' &&
            [400, 404, 409, 500].includes(description.status ?? 0)))
      ) {
        rememberDraft();
        try {
          abort?.abort();
          abort = new AbortController();
          const next = await resolveTaskStep(
            client('load', abort.signal),
            workflowConfig(),
            state.instanceId,
          );
          if (token !== generation || !connected) return;
          if (next.kind !== 'task' || next.task?.id !== state.step?.task?.id) {
            const previous = draftKey();
            if (previous) drafts.delete(previous);
            accept(next);
            state.notice = 'The previous task is no longer available. The workflow was refreshed.';
            return;
          }
        } catch (resolutionError) {
          if (token !== generation || !connected) return;
          failure(resolutionError, 'resolve', outcome);
          return;
        }
      }
      if (description.kind === 'validation') {
        state.additionalErrors = description.validationErrors.map((error: ErrorObject) => ({
          ...error,
        }));
        state.notice = description.message;
      } else if (workflow || uncertainStart || description.kind === 'suspended')
        failure(error, 'submit', outcome);
      else {
        state.notice = description.message;
        state.noticeError = description;
      }
      const dispatched = new CustomEvent('submit-error', {
        detail: [error, { ...description, outcome }],
        bubbles: true,
        composed: true,
        cancelable: true,
      });
      if (!host.dispatchEvent(dispatched) || state.options.errorDisplay === 'none')
        state.notice = '';
    } finally {
      state.busy = false;
      if (pendingRefresh && connected && !uncertainStart) void refresh();
    }
  }
  function change(change: any) {
    if (state.additionalErrors.length)
      state.additionalErrors = state.additionalErrors.filter((error) => {
        let path = error.instancePath;
        if (error.keyword === 'required' && typeof error.params?.missingProperty === 'string')
          path +=
            '/' + String(error.params.missingProperty).replace(/~/g, '~0').replace(/\//g, '~1');
        if (
          error.keyword === 'additionalProperties' &&
          typeof error.params?.additionalProperty === 'string'
        )
          path +=
            '/' + String(error.params.additionalProperty).replace(/~/g, '~0').replace(/\//g, '~1');
        const at = (data: any) =>
          path
            .split('/')
            .slice(1)
            .reduce((node, key) => node?.[key.replace(/~1/g, '/').replace(/~0/g, '~')], data);
        return path && isEqual(at(state.data), at(change.data));
      });
    state.data = change.data;
    state.errors = change.errors ?? [];
    emit('change', { ...change, additionalErrors: state.additionalErrors });
  }
  async function selectTask(taskId: string) {
    state.options.taskId = taskId;
    await refresh();
  }
  async function restart() {
    if (
      state.busy ||
      state.loading ||
      uncertainStart ||
      !(state.options.processDefinitionId || state.options.processDefinitionKey)
    )
      return;
    state.startAccepted = false;
    ++epoch;
    state.loading = true;
    state.step = null;
    state.instanceId = undefined;
    state.options.processInstanceId = undefined;
    state.options.taskId = undefined;
    drafts.clear();
    if (state.options.locationParam) {
      const url = new URL(location.href);
      url.searchParams.delete(state.options.locationParam);
      url.searchParams.delete(state.options.locationParam + '-task');
      history.replaceState(history.state, '', url);
    }
    await refresh();
  }
  function readLocationOnce() {
    if (!readLocation && state.options.locationParam) {
      readLocation = true;
      const params = new URL(location.href).searchParams;
      const linked = params.get(state.options.locationParam);
      if (!state.options.processInstanceId && linked) state.instanceId = linked;
      if (
        linked &&
        linked === (state.options.processInstanceId ?? state.instanceId) &&
        !state.options.taskId &&
        !state.options.taskDefinitionKey
      )
        state.options.taskId = params.get(state.options.locationParam + '-task') ?? undefined;
    }
  }
  function connect() {
    connected = true;
    readLocationOnce();
    void refresh();
  }
  function disconnect() {
    connected = false;
    ++generation;
    abort?.abort();
    state.loading = false;
    if (uncertainStart && !state.instanceId)
      failure(
        new WorkflowError(
          'START_OUTCOME_UNKNOWN',
          'A process start may have been accepted. Reconcile its outcome before starting again.',
        ),
        'start',
        'unknown',
      );
  }
  function bindInstance(id: string | undefined) {
    // Binding echoes must not lift an uncertain-start guard.
    if (uncertainStart) return;
    state.instanceId = id;
  }
  return {
    workflow,
    hostText(key: string, fallback: string, params?: Record<string, unknown>) {
      return workflow
        ? fallback
        : hostedText(
            state.options.locale ?? 'en',
            key,
            fallback,
            hostedCatalogs(state.form?.translations, state.options.translations),
            params,
          );
    },
    displayError(error: ErrorState | null) {
      return !error || workflow
        ? error
        : {
            ...error,
            message: hostedError(
              error,
              state.options.locale ?? 'en',
              hostedCatalogs(state.form?.translations, state.options.translations),
            ),
          };
    },
    noticeText() {
      if (!workflow && state.noticeError?.message === state.notice)
        return hostedError(
          state.noticeError,
          state.options.locale ?? 'en',
          hostedCatalogs(state.form?.translations, state.options.translations),
        );
      const key = Object.keys(hostMessages.en).find(
        (key) => hostMessages.en[key as keyof typeof hostMessages.en] === state.notice,
      );
      return !workflow && key
        ? hostedText(
            state.options.locale ?? 'en',
            key,
            state.notice,
            hostedCatalogs(state.form?.translations, state.options.translations),
          )
        : state.notice;
    },
    optionChanged() {
      ++generation;
      ++epoch;
      abort?.abort();
      if (!uncertainStart) state.startAccepted = false;
      pendingRefresh = true;
    },
    inputError(name: string, error?: unknown) {
      if (error) {
        inputErrors.set(name, error);
        return true;
      }
      return inputErrors.delete(name);
    },
    async reconcileInstance(id: string) {
      if (!id || state.busy) return;
      uncertainStart = false;
      state.startAccepted = false;
      state.instanceId = id;
      state.options.processInstanceId = id;
      state.error = null;
      await refresh();
    },
    dismissNotice() {
      state.notice = '';
    },
    bindInstance,
    fetch: (input: RequestInfo | URL, init?: RequestInit) => client('load').fetch(input, init),
    state,
    refresh,
    restart,
    action,
    change,
    selectTask,
    connect,
    disconnect,
    emit,
  };
}
