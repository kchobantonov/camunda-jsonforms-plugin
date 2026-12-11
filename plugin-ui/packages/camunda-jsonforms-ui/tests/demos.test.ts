import { afterEach, expect, it, vi } from 'vitest';
import { registerFormElement } from '../src/define';
const schemas = import.meta.glob('../../../../demo/src/main/resources/processes/**/*.schema.json', {
  eager: true,
  import: 'default',
});
const views = import.meta.glob('../../../../demo/src/main/resources/processes/**/*.uischema.json', {
  eager: true,
  import: 'default',
});
const registries = import.meta.glob(
  '../../../../demo/src/main/resources/processes/**/*.uischemas.json',
  { eager: true, import: 'default' },
);
const cases = Object.entries(views).filter(
  ([path]) => schemas[path.replace('.uischema.json', '.schema.json')],
);
afterEach(() => document.body.replaceChildren());
it.each(cases)('renders migrated demo %s with the shadcn renderer family', async (path, view) => {
  registerFormElement();
  const form = document.createElement('camunda-jsonforms-form');
  const diagnostics: any[] = [];
  form.addEventListener('diagnostic', (event) =>
    diagnostics.push((event as CustomEvent).detail[0]),
  );
  form.schema = structuredClone(schemas[path.replace('.uischema.json', '.schema.json')]);
  form.uischema = structuredClone(view);
  form.uischemas = structuredClone(
    registries[path.replace('.uischema.json', '.uischemas.json')] ?? [],
  ) as any;
  form.config = { jsonformsExtended: { security: { allowScriptEvaluation: true } } };
  form.data = {};
  document.body.append(form);
  await vi.waitFor(
    () => expect(form.shadowRoot?.querySelector('input,textarea,button')).toBeTruthy(),
    { timeout: 10000 },
  );
  expect(diagnostics.filter((diagnostic) => diagnostic.severity === 'error')).toEqual([]);
});

it('uploads the Loan picture as a data URI using its UI-schema file option', async () => {
  registerFormElement();
  const schema: any = Object.entries(schemas).find(([path]) =>
    path.endsWith('/Loan/RequestLoan.schema.json'),
  )![1];
  const view: any = Object.entries(views).find(([path]) =>
    path.endsWith('/Loan/RequestLoan.uischema.json'),
  )![1];
  const findPicture = (ui: any): any =>
    ui.scope?.endsWith('/picture') ? ui : ui.elements?.map(findPicture).find(Boolean);
  const pictureControl = findPicture(view);
  expect(pictureControl.options.format).toBe('file');
  expect(schema.properties.loanRequest.properties.picture.contentEncoding).toBeUndefined();
  const form = document.createElement('camunda-jsonforms-form');
  form.schema = {
    type: 'object',
    properties: {
      loanRequest: {
        type: 'object',
        properties: { picture: schema.properties.loanRequest.properties.picture },
      },
    },
  };
  form.uischema = { type: 'VerticalLayout', elements: [pictureControl] };
  form.data = {};
  document.body.append(form);
  await vi.waitFor(() => expect(form.shadowRoot?.querySelector('input[type="file"]')).toBeTruthy());
  const input = form.shadowRoot!.querySelector<HTMLInputElement>('input[type="file"]')!;
  expect(input.accept).toBe('image/png');
  let changed: any;
  form.addEventListener('change', (event) => {
    changed = (event as CustomEvent).detail[0].data;
  });
  const transfer = new DataTransfer();
  transfer.items.add(
    new File([new Uint8Array([137, 80, 78, 71])], 'picture.png', { type: 'image/png' }),
  );
  input.files = transfer.files;
  input.dispatchEvent(new Event('change', { bubbles: true }));
  await vi.waitFor(() =>
    expect(changed?.loanRequest?.picture).toBe('data:image/png;base64,iVBORw=='),
  );
});
