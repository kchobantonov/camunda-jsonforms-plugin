import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
const require = createRequire(import.meta.url);
const { chromium } = require('playwright');
const base = (process.env.CAMUNDA_DEMO_URL ?? 'http://localhost:8080').replace(/\/$/, '');
const username = process.env.CAMUNDA_DEMO_USER ?? 'demo';
const password = process.env.CAMUNDA_DEMO_PASSWORD ?? 'demo';
const headers = {
  Authorization: 'Basic ' + Buffer.from(username + ':' + password).toString('base64'),
};
const artifacts = fileURLToPath(new URL('../../target/browser-smoke/', import.meta.url));
mkdirSync(artifacts, { recursive: true });
const browser = await chromium.launch({ headless: true });
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } });
const errors = [];
page.on('pageerror', (error) => errors.push(error.message));
const instances = new Set();
async function choose(key) {
  await page.goto(base + '/workflow/?process-definition-key=' + key);
}
async function login() {
  await page.locator('input[name=username]').fill(username);
  await page.locator('input[name=password]').fill(password);
  await page.locator('#connection button').click();
}
async function instance() {
  await page.waitForFunction(() => new URL(location.href).searchParams.has('workflow'));
  const id = new URL(page.url()).searchParams.get('workflow');
  instances.add(id);
  return id;
}
try {
  await page.goto(base + '/workflow/');
  await page.locator('#processes a').nth(3).waitFor();
  if ((await page.locator('#processes a').count()) !== 4)
    throw new Error('Four workflow choices were not rendered.');
  await page.screenshot({ path: artifacts + 'workflow-menu.png', fullPage: true });
  await choose('public-parallel-review');
  const form = page.locator('camunda-jsonforms-workflow');
  await form.getByRole('button', { name: 'Start request', exact: true }).waitFor();
  await form.locator('input').first().fill('Appearance draft');
  const requests = [];
  page.on('request', (request) => {
    if (request.url().includes('/engine-rest/')) requests.push(request.url());
  });
  const appearance = page.locator('camunda-jsonforms-appearance');
  await appearance.getByLabel('Mode', { exact: true }).selectOption('dark');
  await page.waitForTimeout(100);
  if (requests.length) throw new Error('Changing appearance made engine requests.');
  if ((await form.locator('input').first().inputValue()) !== 'Appearance draft')
    throw new Error('Appearance change lost the draft.');
  await page.screenshot({ path: artifacts + 'workflow-appearance.png', fullPage: true });
  await appearance.getByLabel('Mode', { exact: true }).selectOption('light');
  await choose('public-parallel-review-task-first');
  await form.getByRole('tab', { name: 'Review request', exact: true }).waitFor({ timeout: 30000 });
  const publicId = await instance();
  await form.locator('input').first().fill('My unsent review draft');
  const taskResponse = await page.request.get(
    base + '/engine-rest/task?processInstanceId=' + encodeURIComponent(publicId),
    { headers },
  );
  const review = (await taskResponse.json()).find((task) => task.taskDefinitionKey === 'review');
  const complete = await page.request.post(
    base + '/engine-rest/task/' + review.id + '/submit-form',
    { headers, data: { variables: { reviewNotes: { value: 'Completed elsewhere' } } } },
  );
  if (!complete.ok()) throw new Error('External completion failed: ' + (await complete.text()));
  await form.getByRole('button', { name: 'Complete task', exact: true }).click();
  await form.getByRole('button', { name: 'Dismiss notification', exact: true }).waitFor();
  await form.getByRole('button', { name: 'Dismiss notification', exact: true }).click();
  if (await form.locator('.camunda-workflow-notice').count())
    throw new Error('Notice did not dismiss.');
  await form.locator('input[type=number]').waitFor();
  await choose('parallel-review-task-first');
  await page.locator('#connection').waitFor();
  if (await form.count()) throw new Error('Secured process mounted before login.');
  await page.screenshot({ path: artifacts + 'workflow-login.png', fullPage: true });
  await login();
  await form.getByRole('tab', { name: 'Review request', exact: true }).waitFor({ timeout: 30000 });
  await instance();
  await page.locator('#logout').click();
  await page.locator('#connection').waitFor();
  if (await form.count()) throw new Error('Logout retained the protected form.');
  await choose('parallel-review');
  await login();
  await form.getByRole('button', { name: 'Start request', exact: true }).waitFor();
  if (new URL(page.url()).searchParams.has('workflow'))
    throw new Error('A start-form selection started a process before submission.');
  if (errors.length) throw new Error(errors.join('\n'));
  console.log(
    'Four workflow choices, login/logout, task-first starts, live appearance, and alert dismissal passed.',
  );
} finally {
  for (const id of instances)
    await page.request
      .delete(base + '/engine-rest/process-instance/' + encodeURIComponent(id), { headers })
      .catch(() => {});
  await browser.close();
}
