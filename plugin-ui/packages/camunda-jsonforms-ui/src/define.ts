import { hostMessage } from './host-i18n.js';
import { mount, unmount } from 'svelte';
import FormView from './FormView.svelte';
import { createController, type ElementOptions } from './controller.svelte';
export { TRUST_DYNAMIC_FUNCTIONS } from '@chobantonov/jsonforms-svelte-renderer-common';
export type { ElementOptions, ErrorUimodel, ErrorState } from './controller.svelte';
const properties = [
  'url',
  'taskId',
  'processDefinitionId',
  'processDefinitionKey',
  'processInstanceId',
  'taskDefinitionKey',
  'tenantId',
  'startMode',
  'businessKey',
  'variables',
  'schema',
  'uischema',
  'uischemas',
  'data',
  'config',
  'external',
  'rendererSettings',
  'additionalErrors',
  'readonly',
  'validationMode',
  'locale',
  'mode',
  'dark',
  'theme',
  'designSystem',
  'rtl',
  'customStyle',
  'nonce',
  'translations',
  'interceptors',
  'errorUimodel',
  'taskSelection',
  'taskWaitTimeout',
  'locationParam',
  'restartOnComplete',
  'errorDisplay',
  'errorPlacement',
] as const;
const attributes = Object.fromEntries(
  properties
    .filter((name) => name !== 'interceptors')
    .map((name) => [name.replace(/[A-Z]/g, (letter) => '-' + letter.toLowerCase()), name]),
);
const json = new Set([
  'variables',
  'schema',
  'uischema',
  'uischemas',
  'data',
  'config',
  'external',
  'rendererSettings',
  'additionalErrors',
  'designSystem',
  'translations',
  'errorUimodel',
]);
const booleans = new Set(['readonly', 'dark', 'rtl', 'restartOnComplete']);
const binding = new Set([
  'url',
  'taskId',
  'processDefinitionId',
  'processDefinitionKey',
  'processInstanceId',
  'tenantId',
  'taskDefinitionKey',
  'startMode',
]);
function merge(base: any, next: any): any {
  if (next === null) return undefined;
  if (!next || typeof next !== 'object' || Array.isArray(next))
    return next === undefined ? base : next;
  return Object.fromEntries(
    [...new Set([...Object.keys(base ?? {}), ...Object.keys(next)])].map((key) => [
      key,
      merge(base?.[key], next[key]),
    ]),
  );
}
// Clone registration-owned plain data while retaining callback functions and host objects.
function copyDefaults(value: any): any {
  if (Array.isArray(value)) return value.map(copyDefaults);
  if (value && typeof value === 'object' && Object.getPrototypeOf(value) === Object.prototype)
    return Object.fromEntries(
      Object.entries(value).map(([key, item]) => [key, copyDefaults(item)]),
    );
  return value;
}
export type CamundaElement = HTMLElement &
  ElementOptions & {
    reload(): Promise<void>;
    refresh(): Promise<void>;
    restart(): Promise<void>;
    reconcileInstance(id: string): Promise<void>;
  };
function define(
  tagName: string,
  workflow: boolean,
  defaults: Partial<ElementOptions> = {},
): CustomElementConstructor {
  const existing = customElements.get(tagName);
  if (existing) return existing;
  const registrationDefaults = copyDefaults(defaults);
  class CamundaFormsElement extends HTMLElement {
    static observedAttributes = Object.keys(attributes);
    private controller = createController(this, workflow);
    private component: ReturnType<typeof mount> | undefined;
    private queued = false;
    private slotObserver?: MutationObserver;
    private inputs: Record<string, any> = {};
    private defaults = {
      ...copyDefaults(this.controller.state.options),
      ...copyDefaults(registrationDefaults),
    };
    constructor() {
      super();
      this.attachShadow({ mode: 'open' });
      for (const name of properties) this.setOption(name, undefined);
    }
    connectedCallback() {
      const sanitize = () => {
        this.querySelectorAll('script,iframe,object,embed,applet,canvas,meta,base').forEach(
          (node) => node.remove(),
        );
        this.querySelectorAll('*').forEach((node) => {
          for (const name of node.getAttributeNames()) {
            const attribute = { name, value: node.getAttribute(name) ?? '' };
            if (
              attribute.name.startsWith('on') ||
              (/^(href|src|action)$/i.test(attribute.name) &&
                /^\s*javascript:/i.test(attribute.value))
            )
              node.removeAttribute(attribute.name);
          }
        });
      };
      sanitize();
      this.slotObserver = new MutationObserver(sanitize);
      this.slotObserver.observe(this, { subtree: true, childList: true, attributes: true });
      // Replay properties assigned before customElements.define upgraded this node.
      for (const name of properties)
        if (Object.hasOwn(this, name)) {
          const value = (this as any)[name];
          delete (this as any)[name];
          (this as any)[name] = value;
        }
      this.component = mount(FormView, {
        target: this.shadowRoot!,
        props: { controller: this.controller, host: this },
      });
      this.controller.connect();
    }
    disconnectedCallback() {
      this.slotObserver?.disconnect();
      this.controller.disconnect();
      if (this.component) {
        void unmount(this.component);
        this.component = undefined;
      }
    }
    attributeChangedCallback(attribute: string, _old: string | null, value: string | null) {
      const name = attributes[attribute];
      try {
        const parsed =
          value === null
            ? undefined
            : json.has(name)
              ? JSON.parse(value)
              : booleans.has(name)
                ? value !== 'false'
                : name === 'taskWaitTimeout'
                  ? Number(value)
                  : value || undefined;
        this.setOption(name, parsed);
      } catch (error) {
        this.controller.inputError(name, error);
        this.schedule();
        this.dispatchEvent(
          new CustomEvent('load-error', { detail: [error], bubbles: true, composed: true }),
        );
      }
    }
    private setOption(name: string, value: any) {
      const recovered = this.controller.inputError(name);
      const fallback = copyDefaults((this.defaults as any)[name]);
      const resolved =
        name === 'config' ? merge(fallback, value) : value === undefined ? fallback : value;
      const previous = (this.controller.state.options as any)[name];
      if ((value !== undefined && this.inputs[name] === value) || previous === resolved) {
        this.inputs[name] = value;
        if (recovered) this.schedule();
        return;
      }
      this.inputs[name] = value;
      (this.controller.state.options as any)[name] = resolved;
      if (name === 'processInstanceId') this.controller.bindInstance(resolved);
      if (
        ['processDefinitionId', 'processDefinitionKey', 'tenantId'].includes(name) &&
        previous !== resolved
      )
        this.controller.state.instanceId = this.controller.state.options.processInstanceId;
      if (name === 'dark' && !this.inputs.mode && registrationDefaults.mode === undefined)
        this.controller.state.options.mode = resolved ? 'dark' : 'light';
      // Router echoes the step we just emitted: update config without a second fetch.
      const echo =
        (name === 'processInstanceId' &&
          resolved === this.controller.state.step?.processInstanceId) ||
        (name === 'taskId' && resolved === this.controller.state.step?.task?.id) ||
        (name === 'taskDefinitionKey' &&
          resolved === this.controller.state.step?.task?.taskDefinitionKey);
      if (
        previous !== resolved &&
        !echo &&
        (binding.has(name) || ['schema', 'uischema', 'data', 'uischemas'].includes(name))
      ) {
        if (binding.has(name)) this.controller.optionChanged();
        this.schedule();
      }
    }
    private schedule() {
      if (!this.isConnected || this.queued) return;
      this.queued = true;
      queueMicrotask(() => {
        this.queued = false;
        if (this.isConnected) void this.controller.refresh();
      });
    }
    translateHost(key: string, params?: Record<string, unknown>) {
      return this.controller.hostText(key, hostMessage('en', key, params), params);
    }
    refresh() {
      return this.controller.refresh();
    }
    reload() {
      return this.refresh();
    }
    reconcileInstance(id: string) {
      return this.controller.reconcileInstance(id);
    }
    restart() {
      return this.controller.restart();
    }
  }
  for (const name of properties)
    Object.defineProperty(CamundaFormsElement.prototype, name, {
      configurable: true,
      get() {
        return this.controller.state.options[name];
      },
      set(value) {
        this.setOption(name, value);
      },
    });
  customElements.define(tagName, CamundaFormsElement);
  return CamundaFormsElement;
}
export function registerFormElement() {
  return define('camunda-jsonforms-form', false);
}
export function registerWorkflowElement(
  tagName = 'camunda-jsonforms-workflow',
  defaults: Partial<ElementOptions> = {},
) {
  return define(tagName, true, defaults);
}
declare global {
  interface HTMLElementTagNameMap {
    'camunda-jsonforms-form': CamundaElement;
    'camunda-jsonforms-workflow': CamundaElement;
  }
}
