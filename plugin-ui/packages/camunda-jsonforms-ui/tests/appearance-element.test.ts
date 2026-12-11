import { afterEach, expect, it, vi } from 'vitest';
import { registerFormElement } from '../src/define';
import { registerAppearanceElement } from '../src/appearance.svelte';
import type { AppearanceElement } from '../types/appearance';

afterEach(() => {
  document.body.replaceChildren();
  localStorage.removeItem('appearance-test');
  vi.unstubAllGlobals();
});
it('applies live appearance, preserves an edited form, and supports storage, reset and embedding', async () => {
  registerFormElement();
  registerAppearanceElement();
  const fetch = vi.fn();
  vi.stubGlobal('fetch', fetch);
  const form = document.createElement('camunda-jsonforms-form');
  form.id = 'appearance-target';
  form.mode = 'light';
  form.schema = { type: 'object', properties: { name: { type: 'string' } } };
  form.data = { name: 'Draft' };
  form.config = {
    restrict: true,
    jsonformsExtended: { security: { allowScriptEvaluation: false } },
  };
  document.body.append(form);
  await vi.waitFor(() => expect(form.shadowRoot?.querySelector('input')?.value).toBe('Draft'));
  const input = form.shadowRoot!.querySelector('input')!;
  input.value = 'Edited draft';
  input.dispatchEvent(new Event('input', { bubbles: true }));
  input.blur();
  const appearance = document.createElement('camunda-jsonforms-appearance') as AppearanceElement;
  appearance.setAttribute('for', form.id);
  appearance.setAttribute('storage-key', 'appearance-test');
  document.body.append(appearance);
  await vi.waitFor(() => expect(appearance.shadowRoot?.querySelector('#mode')).toBeTruthy());
  const mode = appearance.shadowRoot!.querySelector<HTMLSelectElement>('#mode')!;
  mode.value = 'dark';
  mode.dispatchEvent(new Event('change', { bubbles: true }));
  await vi.waitFor(() => expect(form.mode).toBe('dark'));
  expect(form.shadowRoot!.querySelector('input')).toBe(input);
  expect(input.value).toBe('Edited draft');
  expect(form.config!.restrict).toBe(true);
  expect(form.config!.jsonformsExtended.security.allowScriptEvaluation).toBe(false);
  expect(fetch).not.toHaveBeenCalled();
  expect(JSON.parse(localStorage.getItem('appearance-test')!).mode).toBe('dark');
  const embed = appearance.shadowRoot!.querySelector<HTMLTextAreaElement>('#embed')!.value;
  expect(embed).toContain('camunda-jsonforms-workflow');
  expect(embed).toContain("mode='dark'");
  appearance.reset();
  await vi.waitFor(() => expect(form.mode).toBe('light'));
  expect(fetch).not.toHaveBeenCalled();
});
it('can rebind to another form and leaves both targets independent', async () => {
  registerFormElement();
  registerAppearanceElement();
  const first = document.createElement('camunda-jsonforms-form');
  first.id = 'first';
  first.mode = 'light';
  const second = document.createElement('camunda-jsonforms-form');
  second.id = 'second';
  second.mode = 'dark';
  document.body.append(first, second);
  const appearance = document.createElement('camunda-jsonforms-appearance') as AppearanceElement;
  appearance.setAttribute('for', 'first');
  document.body.append(appearance);
  await vi.waitFor(() => expect(appearance.target?.id).toBe('first'));
  appearance.setAttribute('for', 'second');
  await vi.waitFor(() => expect(appearance.target?.id).toBe('second'));
  appearance.value = { mode: 'system' };
  expect(second.mode).toBe('system');
  expect(first.mode).toBe('light');
});
