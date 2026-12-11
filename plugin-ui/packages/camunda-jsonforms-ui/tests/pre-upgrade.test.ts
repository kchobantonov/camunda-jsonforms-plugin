import { expect, it, vi } from 'vitest';
import { registerFormElement } from '../src/define';
it('replays properties assigned before custom element registration', async () => {
  const form = document.createElement('camunda-jsonforms-form');
  form.schema = { type: 'object', properties: { label: { type: 'string' } } };
  form.uischema = { type: 'Control', scope: '#/properties/label' };
  form.data = { label: 'Configured before upgrade' };
  document.body.append(form);
  registerFormElement();
  await vi.waitFor(() =>
    expect(form.shadowRoot?.querySelector('input')?.value).toBe('Configured before upgrade'),
  );
  form.remove();
});
