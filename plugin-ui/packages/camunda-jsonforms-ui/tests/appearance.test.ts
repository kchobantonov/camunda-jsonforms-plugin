import { afterEach, expect, it, vi } from 'vitest';
import { registerFormElement } from '../src/define';
afterEach(() => document.body.replaceChildren());
it.each(['light', 'dark'] as const)(
  'keeps shadcn borders and focus rings in %s mode under Camunda sizing',
  async (mode) => {
    registerFormElement();
    const old = document.documentElement.style.fontSize;
    document.documentElement.style.fontSize = '10px';
    try {
      const outside = document.createElement('input');
      document.body.append(outside);
      const outsideBorder = getComputedStyle(outside).border;
      const form = document.createElement('camunda-jsonforms-form');
      form.mode = mode;
      form.schema = {
        type: 'object',
        properties: { label: { type: 'string', title: 'Label', description: 'A visible label' } },
      };
      form.uischema = { type: 'Control', scope: '#/properties/label' };
      document.body.append(form);
      await vi.waitFor(() => expect(form.shadowRoot?.querySelector('input')).toBeTruthy());
      const input = form.shadowRoot!.querySelector('input')!;
      const group = input.closest('[data-slot="input-group"]') ?? input;
      const style = getComputedStyle(group);
      expect(style.borderTopStyle).toBe('solid');
      expect(parseFloat(style.borderTopWidth)).toBeGreaterThanOrEqual(1);
      expect(style.borderTopColor).not.toBe('rgba(0, 0, 0, 0)');
      expect(parseFloat(getComputedStyle(input).fontSize)).toBeGreaterThanOrEqual(14);
      input.focus();
      await vi.waitFor(() => expect(getComputedStyle(group).boxShadow).not.toBe('none'));
      expect(getComputedStyle(outside).border).toBe(outsideBorder);
      expect(getComputedStyle(outside).getPropertyValue('--tw-border-style')).toBe('');
    } finally {
      document.documentElement.style.fontSize = old;
    }
  },
);
it('delays required messages until blur by default and honors an explicit override', async () => {
  registerFormElement();
  const form = document.createElement('camunda-jsonforms-form');
  form.schema = {
    type: 'object',
    properties: { label: { type: 'string', title: 'Label', description: 'A required label' } },
    required: ['label'],
  };
  form.uischema = { type: 'Control', scope: '#/properties/label' };
  document.body.append(form);
  await vi.waitFor(() => expect(form.shadowRoot?.querySelector('input')).toBeTruthy());
  expect(form.shadowRoot?.querySelector('.camunda-form')?.textContent).not.toContain(
    'required property',
  );
  const input = form.shadowRoot!.querySelector('input')!;
  input.focus();
  await vi.waitFor(() => expect(form.shadowRoot?.activeElement).toBe(input));
  input.blur();
  await vi.waitFor(() =>
    expect(form.shadowRoot?.querySelector('.camunda-form')?.textContent).toContain(
      'required property',
    ),
  );
  const other = document.createElement('camunda-jsonforms-form');
  other.schema = form.schema;
  other.uischema = form.uischema;
  other.config = { enableFilterErrorsBeforeTouch: false };
  document.body.append(other);
  await vi.waitFor(() =>
    expect(other.shadowRoot?.querySelector('.camunda-form')?.textContent).toContain(
      'required property',
    ),
  );
});
