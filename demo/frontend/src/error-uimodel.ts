import type { ErrorUimodel } from '@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent';

export const errorUimodel: ErrorUimodel = {
  uischema: {
    type: 'VerticalLayout',
    elements: [
      { type: 'Label', text: 'The workflow needs your attention' },
      {
        type: 'Control',
        scope: '#/properties/error/properties/message',
        options: { readonly: true },
      },
      { type: 'Button', label: 'Check again', action: 'workflow:refresh' },
    ],
  },
};
