#!/usr/bin/env node
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';

// Bounded checks for an enhanced image exposed through a local Docker port mapping.
const base = (process.argv[2] ?? 'http://localhost:8080').replace(/\/$/, '');
assert(
  ['localhost', '127.0.0.1', '[::1]'].includes(new URL(base).hostname),
  'Use a local Docker port mapping',
);
const cookies = new Map();
async function request(path, body, { method, form = false } = {}) {
  const headers = { Accept: 'application/json' };
  if (cookies.size)
    headers.Cookie = [...cookies].map(([name, value]) => `${name}=${value}`).join('; ');
  for (const [name, value] of cookies)
    if (name.includes('XSRF')) headers['X-XSRF-TOKEN'] = decodeURIComponent(value);
  if (body !== undefined)
    headers['Content-Type'] = form ? 'application/x-www-form-urlencoded' : 'application/json';
  const response = await fetch(base + path, {
    method: method ?? (body === undefined ? 'GET' : 'POST'),
    headers,
    body: body === undefined ? undefined : form ? new URLSearchParams(body) : JSON.stringify(body),
    signal: AbortSignal.timeout(30000),
  });
  for (const cookie of response.headers.getSetCookie()) {
    const pair = cookie.split(';', 1)[0];
    const index = pair.indexOf('=');
    cookies.set(pair.slice(0, index), pair.slice(index + 1));
  }
  const text = await response.text();
  let value;
  try {
    value = JSON.parse(text);
  } catch {
    value = text;
  }
  return { status: response.status, value };
}
assert.equal((await request('/camunda/app/cockpit/default/')).status, 200);
assert.equal(
  (
    await request(
      '/camunda/api/admin/auth/user/default/login/cockpit',
      {
        username: process.env.CAMUNDA_TEST_USER ?? 'demo',
        password: process.env.CAMUNDA_TEST_PASSWORD ?? 'demo',
      },
      { form: true },
    )
  ).status,
  200,
);
assert.equal((await request('/camunda/api/cockpit/plugin/jsonforms/config')).status, 200);
assert.equal(
  (
    await request(
      '/camunda/api/admin/auth/user/default/login/tasklist',
      {
        username: process.env.CAMUNDA_TEST_USER ?? 'demo',
        password: process.env.CAMUNDA_TEST_PASSWORD ?? 'demo',
      },
      { form: true },
    )
  ).status,
  200,
);
const tasklistConfig = await request('/camunda/app/tasklist/scripts/jsonforms/config.json');
assert.equal(tasklistConfig.status, 200);
assert.equal(typeof tasklistConfig.value, 'object');
if (process.env.JSONFORMS_TASKLIST_CONFIG)
  assert.deepEqual(tasklistConfig.value, JSON.parse(process.env.JSONFORMS_TASKLIST_CONFIG));
const script = await request('/camunda/api/cockpit/plugin/jsonforms/static/app/plugin.js');
assert.equal(script.status, 200);
assert(script.value.includes("defaults.mode ?? 'light'"));
assert.equal((await request('/camunda-invoice/webjars/forms/jsonforms.html')).status, 200);
for (const root of ['/engine-rest', '/camunda/api/engine/engine/default']) {
  const result = await request(root + '/process-definition/key/invoice/submit-form', {
    variables: {},
  });
  assert.equal(result.status, 400);
  assert(result.value.validationErrors.length);
}
const variables = Object.fromEntries(
  Object.entries({
    creditor: 'JSON Forms Smoke',
    amount: 25,
    invoiceCategory: 'Misc',
    invoiceNumber: 'SMOKE-' + randomUUID(),
  }).map(([name, value]) => [name, { value }]),
);
variables.invoiceDocument = {
  type: 'File',
  value: Buffer.from('example invoice').toString('base64'),
  valueInfo: { filename: 'example.txt', mimeType: 'text/plain' },
};
const started = await request('/engine-rest/process-definition/key/invoice/submit-form', {
  variables,
});
assert.equal(started.status, 200, JSON.stringify(started.value));
const instance = started.value.id;
try {
  const result = await request('/engine-rest/task?processInstanceId=' + instance);
  assert.equal(result.status, 200);
  assert.equal(result.value.length, 1);
  const task = result.value[0].id;
  for (const root of ['/engine-rest', '/camunda/api/engine/engine/default']) {
    for (const action of ['complete', 'resolve', 'bpmnError', 'bpmnEscalation']) {
      const result = await request(`${root}/task/${task}/${action}`, {
        variables: { unexpected: { value: true } },
        errorCode: 'SMOKE',
        escalationCode: 'SMOKE',
      });
      assert.equal(result.status, 400, `${root} ${action}`);
      if (action === 'resolve') assert.match(result.value.message, /pending delegated/);
      else assert(result.value.validationErrors.length);
    }
  }
  assert.equal((await request(`/engine-rest/task/${task}/deployed-form`)).status, 200);
  assert.equal(
    (
      await request(`/engine-rest/task/${task}/complete`, {
        variables: { approved: { value: true } },
      })
    ).status,
    204,
  );
  if (process.argv.includes('--audit')) {
    const history = await request(
      '/engine-rest/history/variable-instance?taskIdIn=' +
        task +
        '&variableName=__jsonformsSubmission',
    );
    assert.equal(history.status, 200);
    assert.equal(history.value.length, 1);
    const snapshot = JSON.parse(history.value[0].value);
    assert.equal(snapshot.version, 2);
    assert.equal(snapshot.variableTypes.approved, 'boolean');
    const value = await request(
      '/engine-rest/history/variable-instance/' + snapshot.variableInstanceIds.approved,
    );
    assert.equal(value.value.value, true);
  }
} finally {
  assert.equal(
    (await request('/engine-rest/process-instance/' + instance, undefined, { method: 'DELETE' }))
      .status,
    204,
  );
}
console.log(
  'Passed: login, light-mode Cockpit assets, deployed forms, guarded task actions, file submission, completion and cleanup.',
);
