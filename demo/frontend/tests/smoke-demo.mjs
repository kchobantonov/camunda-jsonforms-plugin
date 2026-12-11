import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
const base = (process.env.CAMUNDA_DEMO_URL ?? 'http://localhost:8080').replace(/\/$/, '');
const username = process.env.CAMUNDA_DEMO_USER ?? 'demo';
const password = process.env.CAMUNDA_DEMO_PASSWORD ?? 'demo';
const headers = {
  Authorization: 'Basic ' + Buffer.from(username + ':' + password).toString('base64'),
};
const artifacts = fileURLToPath(new URL('../../target/browser-smoke/', import.meta.url));
mkdirSync(artifacts, { recursive: true });
let pausedInstance;
let tasklistFilter;
const require = createRequire(new URL('../package.json', import.meta.url));
const { chromium } = require('playwright');
const browser = await chromium.launch({ headless: true });
const page = await browser.newPage();
const errors = [];
page.on('pageerror', (error) => {
  errors.push(error.message);
  console.error('Browser error:', error.message);
});
page.on('console', (message) => {
  if (message.type() === 'error') console.error('Browser console:', message.text());
});
try {
  await page.goto(base + '/workflow/?process-definition-key=parallel-review');
  await page.locator('input[name=username]').fill(username);
  await page.locator('input[name=password]').fill(password);
  await page.locator('#connection').getByRole('button', { name: 'Log in', exact: true }).click();
  const form = page.locator('camunda-jsonforms-workflow');
  await form.locator('input').first().fill('Integration smoke request');
  await form.getByRole('button', { name: 'Start request', exact: true }).click();
  await form.locator('.camunda-workflow-tasks button').nth(1).waitFor({ timeout: 20000 });
  console.log(
    'Parallel tasks:',
    await form.locator('.camunda-workflow-tasks button').allTextContents(),
  );
  await page.screenshot({ path: artifacts + 'workflow-parallel.png', fullPage: true });
  const instanceId = new URL(page.url()).searchParams.get('workflow');
  if (!instanceId) throw new Error('Workflow URL did not retain the instance id.');
  await form.locator('input').first().fill('Preserved review draft');
  await form.locator('input').first().blur();
  const suspension = await page.request.put(
    `${base}/engine-rest/process-instance/${encodeURIComponent(instanceId)}/suspended`,
    { headers, data: { suspended: true } },
  );
  if (!suspension.ok()) throw new Error('Cannot suspend the smoke-test instance.');
  pausedInstance = instanceId;
  await page.getByRole('button', { name: 'Refresh current step', exact: true }).click();
  await form.getByText('The workflow needs your attention', { exact: true }).waitFor();
  await page.screenshot({ path: artifacts + 'workflow-suspended.png', fullPage: true });
  const reactivation = await page.request.put(
    `${base}/engine-rest/process-instance/${encodeURIComponent(instanceId)}/suspended`,
    { headers, data: { suspended: false } },
  );
  if (!reactivation.ok()) throw new Error('Cannot reactivate the smoke-test instance.');
  pausedInstance = undefined;
  await form.getByRole('button', { name: 'Check again', exact: true }).click();
  await form.locator('.camunda-workflow-tasks button').nth(1).waitFor();
  await form.getByText('Loading…', { exact: true }).waitFor({ state: 'hidden' });
  if ((await form.locator('input').first().inputValue()) !== 'Preserved review draft')
    throw new Error('Suspension recovery lost the unsent draft.');
  console.log('Custom suspension error page recovered the same instance and draft.');
  await form.locator('input').first().fill('Reviewed request');
  await form.getByRole('button', { name: 'Complete task', exact: true }).click();
  await form.locator('input[type=number]').waitFor();
  await form.locator('input[type=number]').fill('250');
  await form.getByRole('button', { name: 'Complete task', exact: true }).click();
  await form.getByRole('combobox').click();
  await form.getByRole('option').first().click();
  await form.getByRole('button', { name: 'Complete task', exact: true }).click();
  await form.getByText('Process completed.', { exact: true }).waitFor();
  console.log('Workflow reached completion. Browser errors:', errors);
  await page.goto(base + '/camunda/app/cockpit/default/#/login');
  const csrf = (await page.context().cookies()).find((cookie) => cookie.name === 'XSRF-TOKEN');
  const login = await page.request.post(
    base + '/camunda/api/admin/auth/user/default/login/cockpit',
    {
      form: { username, password },
      headers: csrf ? { 'X-XSRF-TOKEN': decodeURIComponent(csrf.value) } : {},
    },
  );
  console.log('Cockpit login', login.status());
  if (!login.ok()) throw new Error('Cockpit login failed: ' + (await login.text()));
  const definitions = await page.request.get(
    base + '/engine-rest/process-definition?key=parallel-review',
    { headers },
  );
  const [definition] = await definitions.json();
  await page.goto(
    base + '/camunda/app/cockpit/default/#/process-definition/' + definition.id + '/runtime',
  );
  await page.getByText('JSON Forms', { exact: true }).click();
  await page.getByRole('button', { name: 'Start an instance', exact: true }).click();
  await page.locator('camunda-jsonforms-form input').first().waitFor({ timeout: 20000 });
  console.log('Cockpit definition tab rendered the start form. Browser errors:', errors);
  if (errors.length) throw new Error('Browser errors: ' + errors.join('; '));
  await page.screenshot({ path: artifacts + 'cockpit-form.png', fullPage: true });
  const tasklistCsrf = (await page.context().cookies()).find(
    (cookie) => cookie.name === 'XSRF-TOKEN',
  );
  const tasklistLogin = await page.request.post(
    base + '/camunda/api/admin/auth/user/default/login/tasklist',
    {
      form: { username, password },
      headers: tasklistCsrf ? { 'X-XSRF-TOKEN': decodeURIComponent(tasklistCsrf.value) } : {},
    },
  );
  if (!tasklistLogin.ok()) throw new Error('Tasklist login failed.');
  await page.goto(base + '/camunda/app/tasklist/default/#/');
  await page.getByText('Start process', { exact: true }).click();
  await page.getByText('Parallel review', { exact: true }).click();
  const tasklistForm = page.locator('camunda-jsonforms-form');
  await tasklistForm.locator('input').first().fill('Tasklist integration request');
  const submitted = page.waitForResponse(
    (response) => response.request().method() === 'POST' && response.url().includes('/submit-form'),
  );
  await tasklistForm.getByRole('button', { name: 'Start request', exact: true }).click();
  const started = await (await submitted).json();
  await tasklistForm.waitFor({ state: 'detached' });
  console.log('Tasklist start form submitted and dismissed through jsonforms.html.');
  let tasks = [];
  for (let attempt = 0; attempt < 40 && !tasks.length; attempt++) {
    const response = await page.request.get(
      base + '/engine-rest/task?processInstanceId=' + encodeURIComponent(started.id),
      { headers },
    );
    tasks = await response.json();
    if (!tasks.length) await page.waitForTimeout(250);
  }
  const review = tasks.find((task) => task.name === 'Review request');
  if (!review) throw new Error('Tasklist fixture did not reach the review task.');
  const assignment = await page.request.post(
    base + '/engine-rest/task/' + encodeURIComponent(review.id) + '/claim',
    { headers, data: { userId: username } },
  );
  if (!assignment.ok()) throw new Error('Cannot claim the smoke-test review task.');
  const filter = await page.request.post(base + '/engine-rest/filter/create', {
    headers,
    data: {
      resourceType: 'Task',
      name: 'Workflow integration ' + started.id,
      owner: username,
      query: { processInstanceId: started.id },
      properties: { priority: 0 },
    },
  });
  if (!filter.ok())
    throw new Error('Cannot create the scoped smoke-test task filter: ' + (await filter.text()));
  tasklistFilter = (await filter.json()).id;
  await page.goto(
    base +
      '/camunda/app/tasklist/default/#/?filter=' +
      encodeURIComponent(tasklistFilter) +
      '&task=' +
      encodeURIComponent(review.id),
  );
  await tasklistForm.locator('input').first().fill('Tasklist review completed');
  await tasklistForm.getByRole('button', { name: 'Complete task', exact: true }).click();
  await tasklistForm.waitFor({ state: 'detached' });
  console.log('Tasklist user task completed and dismissed through jsonforms.html.');
  if (errors.length) throw new Error('Browser errors: ' + errors.join('; '));
} catch (error) {
  console.error('PAGE', await page.locator('body').innerText());
  console.error(
    'FORM',
    await page.evaluate(
      () =>
        document
          .querySelector('camunda-jsonforms-workflow')
          ?.shadowRoot?.querySelector('.camunda-form')?.innerText,
    ),
  );
  throw error;
} finally {
  if (tasklistFilter)
    await page.request
      .delete(base + '/engine-rest/filter/' + encodeURIComponent(tasklistFilter), { headers })
      .catch(() => {});
  if (pausedInstance)
    await page.request
      .put(`${base}/engine-rest/process-instance/${encodeURIComponent(pausedInstance)}/suspended`, {
        headers,
        data: { suspended: false },
      })
      .catch(() => {});
  await browser.close();
}
