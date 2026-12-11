import type { CamundaElement } from '@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent';
import { errorUimodel } from './error-uimodel';
interface ProcessInfo {
  key: string;
  name: string;
  secured: boolean;
  startForm: boolean;
}
interface Session {
  userId: string | null;
  csrfToken: string;
  processes: ProcessInfo[];
}
function element<T extends HTMLElement>(selector: string): T {
  const node = document.querySelector<T>(selector);
  if (!node) throw new Error('Missing demo element ' + selector);
  return node;
}
const status = element('#status');
const applicationRoot = new URL('../', location.href);
const api = new URL('engine-rest', applicationRoot).pathname;
const params = new URLSearchParams(location.search);
const key = params.get('process-definition-key');
let session: Session;
let workflow: CamundaElement | undefined;
let selected: ProcessInfo | undefined;
function syncPageAppearance() {
  requestAnimationFrame(() => {
    const surface = workflow?.shadowRoot?.querySelector('.camunda-form');
    if (!surface) return;
    const styles = getComputedStyle(surface);
    const root = document.documentElement.style;
    root.setProperty('--page', styles.backgroundColor);
    root.setProperty('--ink', styles.color);
    root.setProperty('--muted', `hsl(${styles.getPropertyValue('--muted-foreground')})`);
    root.setProperty('--border', `hsl(${styles.getPropertyValue('--border')})`);
  });
}
matchMedia('(prefers-color-scheme: dark)').addEventListener('change', syncPageAppearance);
async function sessionRequest(path: string, body?: unknown): Promise<Session> {
  const response = await fetch(new URL('workflow/api/' + path, applicationRoot), {
    credentials: 'same-origin',
    method: body === undefined ? 'GET' : 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...(session?.csrfToken ? { 'X-Workflow-CSRF': session.csrfToken } : {}),
    },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  });
  if (!response.ok)
    throw new Error(
      response.status === 401
        ? 'The username or password is incorrect.'
        : `Unable to ${path} (${response.status}).`,
    );
  return response.json();
}
function show(section: string) {
  for (const id of ['menu', 'connection', 'workspace']) element('#' + id).hidden = id !== section;
}
function updateSession() {
  element('#who').textContent = session.userId ? 'Logged in as ' + session.userId : 'Not logged in';
  element('#logout').hidden = !session.userId;
  element('#login-open').hidden = Boolean(session.userId);
}
function login(reason = 'Log in to continue with a secured workflow.') {
  show('connection');
  element('#login-reason').textContent = reason;
  status.textContent = '';
}
function log(type: string, detail: Record<string, unknown>) {
  const events = element('#events');
  events.textContent = [
    `${new Date().toLocaleTimeString()} ${type} ${JSON.stringify(detail)}`,
    events.textContent ?? '',
  ]
    .join('\n')
    .split('\n')
    .slice(0, 30)
    .join('\n');
}
function selectedView() {
  if (!selected) {
    show('menu');
    status.textContent = '';
    return;
  }
  element('#process-name').textContent = selected.name;
  if (selected.secured && !session.userId) {
    login();
    return;
  }
  show('workspace');
  if (workflow) {
    void workflow.refresh();
    return;
  }
  workflow = document.createElement('camunda-jsonforms-workflow') as CamundaElement;
  workflow.id = 'wf';
  workflow.startMode = selected.startForm ? 'form' : 'auto';
  workflow.processDefinitionKey = selected.key;
  workflow.addEventListener('step-change', (event) => {
    const step = (event as CustomEvent).detail;
    status.textContent = step.processInstanceId
      ? `Instance ${step.processInstanceId}: ${step.kind}`
      : 'Start form — no process instance has been created.';
    log('step-change', {
      kind: step.kind,
      processInstanceId: step.processInstanceId,
      taskId: step.task?.id,
    });
  });
  workflow.addEventListener('workflow-error', (event) => {
    const error = (event as CustomEvent).detail;
    status.textContent = error.message;
    log('workflow-error', { code: error.code, phase: error.phase });
    if (error.kind === 'unauthenticated' || (error.kind === 'forbidden' && !session.userId))
      login('Your session needs authentication. Log in to resume this workflow.');
  });
  element('#workflow').replaceChildren(workflow);
  const appearance = element('camunda-jsonforms-appearance');
  appearance.setAttribute('for', 'wf');
  appearance.addEventListener('appearance-change', (event) => {
    document.documentElement.dataset.mode = (event as CustomEvent).detail.mode;
    document.documentElement.lang = (event as CustomEvent).detail.locale;
    syncPageAppearance();
  });
}
try {
  const { define: defineWorkflow } = (await import(
    /* @vite-ignore */ new URL('./component/define.js', location.href).href
  )) as typeof import('@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent/define');
  defineWorkflow('camunda-jsonforms-workflow', {
    url: api,
    locationParam: 'workflow',
    errorUimodel,
    interceptors: [
      {
        request(input, init) {
          const headers = new Headers(input instanceof Request ? input.headers : undefined);
          new Headers(init?.headers).forEach((value, key) => headers.set(key, value));
          headers.set('X-Workflow-CSRF', session.csrfToken);
          return [input, { ...init, headers, credentials: 'same-origin' }];
        },
      },
    ],
  });
  await Promise.all([
    customElements.whenDefined('camunda-jsonforms-workflow'),
    customElements.whenDefined('camunda-jsonforms-appearance'),
  ]);
  session = await sessionRequest('session');
  updateSession();
  const list = element('#processes');
  for (const process of session.processes) {
    const link = document.createElement('a');
    link.className = 'process';
    link.href = '?process-definition-key=' + encodeURIComponent(process.key);
    const title = document.createElement('h2');
    title.textContent = process.name;
    const code = document.createElement('code');
    code.className = 'hint';
    code.textContent = process.key;
    const detail = document.createElement('p');
    detail.textContent = process.secured ? 'Login required' : 'Public · no login';
    link.append(title, code, detail);
    list.append(link);
  }
  selected = session.processes.find((process) => process.key === key);
  if (key && !selected) {
    status.textContent = 'This workflow is not part of the demo.';
    show('menu');
  } else selectedView();
  element('#login-open').onclick = () => login();
  element<HTMLFormElement>('#connection').onsubmit = async (event) => {
    event.preventDefault();
    const form = event.currentTarget as HTMLFormElement;
    const button = form.querySelector('button')!;
    button.disabled = true;
    const data = new FormData(form);
    try {
      session = await sessionRequest('login', {
        username: data.get('username'),
        password: data.get('password'),
      });
      form.reset();
      element('#login-error').textContent = '';
      updateSession();
      selectedView();
    } catch (error) {
      element('#login-error').textContent = (error as Error).message;
    } finally {
      button.disabled = false;
    }
  };
  element('#logout').onclick = async () => {
    try {
      session = await sessionRequest('logout', {});
      updateSession();
      if (selected?.secured) {
        workflow?.remove();
        workflow = undefined;
      }
      selectedView();
    } catch (error) {
      status.textContent = (error as Error).message;
    }
  };
  element('#refresh').onclick = () => void workflow?.refresh();
  element('#restart').onclick = () => void workflow?.restart();
  element('#clear-events').onclick = () => {
    element('#events').textContent = '';
  };
} catch (error) {
  status.textContent = 'Unable to load the workflow demo. Reload the page to try again.';
  console.error(error);
}
