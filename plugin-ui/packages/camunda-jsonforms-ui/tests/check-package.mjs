import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { createServer } from 'node:http';
import { cpSync, mkdtempSync, readFileSync, readdirSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { resolve, join, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

// Exercise the published contract: install only the tarball in a fresh consumer.
const artifacts = fileURLToPath(new URL('../../../.artifacts/', import.meta.url));
const archives = readdirSync(artifacts).filter((name) => name.endsWith('.tgz'));
assert.equal(archives.length, 1, 'Only the standalone workflow should be packed');
const temporary = mkdtempSync(join(tmpdir(), 'camunda-workflow-consumer-'));
let browser;
let server;
try {
  // Keep the local tarball path short enough for pnpm's encoded store keys.
  const archive = join(temporary, 'package.tgz');
  cpSync(join(artifacts, archives[0]), archive);
  execFileSync(
    'pnpm',
    [
      'add',
      '--dir',
      temporary,
      '--store-dir',
      join(temporary, 'store'),
      '--ignore-scripts',
      '--offline',
      archive,
    ],
    { stdio: 'inherit', env: { ...process.env, CI: 'true' } },
  );
  const packageRoot = join(
    temporary,
    'node_modules/@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent',
  );
  const manifest = JSON.parse(readFileSync(join(packageRoot, 'package.json'), 'utf8'));
  assert(!manifest.dependencies && !manifest.peerDependencies);
  assert.equal(manifest.publishConfig.access, 'public');
  for (const file of [
    manifest.exports['.'].types,
    manifest.exports['./define'].types,
    'LICENSE',
    'licenses/shadcn-svelte.txt',
  ])
    assert(readFileSync(join(packageRoot, file)).length > 0);
  server = createServer((request, response) => {
    const pathname = new URL(request.url, 'http://localhost').pathname;
    if (pathname === '/') {
      response.setHeader('Content-Type', 'text/html');
      response.end(
        `<!doctype html><html><body><script type="module">import {define as defineWorkflow} from '/dist/define.js'; window.autoRegistered = Boolean(customElements.get('camunda-jsonforms-workflow') || customElements.get('camunda-jsonforms-appearance')); defineWorkflow('consumer-workflow', {url:'/consumer-engine'});</script></body></html>`,
      );
      return;
    }
    const file = resolve(packageRoot, '.' + decodeURIComponent(pathname));
    if (!file.startsWith(packageRoot + sep)) {
      response.writeHead(403).end();
      return;
    }
    try {
      response.setHeader(
        'Content-Type',
        file.endsWith('.js') ? 'text/javascript' : 'application/octet-stream',
      );
      response.end(readFileSync(file));
    } catch {
      response.writeHead(404).end();
    }
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  browser = await chromium.launch({ headless: true });
  const page = await browser.newPage();
  const errors = [];
  page.on('pageerror', (error) => errors.push(error.message));
  await page.goto(`http://127.0.0.1:${server.address().port}`);
  await page.waitForFunction(() => customElements.get('consumer-workflow'), undefined, {
    timeout: 45000,
  });
  assert.equal(await page.evaluate(() => window.autoRegistered), false);
  assert(await page.evaluate(() => Boolean(customElements.get('camunda-jsonforms-appearance'))));
  assert.equal(
    await page.evaluate(() => new (customElements.get('consumer-workflow'))().url),
    '/consumer-engine',
  );
  await page.evaluate(async (entry) => {
    await import(entry);
  }, '/dist/camunda-jsonforms-workflow.js');
  assert(await page.evaluate(() => Boolean(customElements.get('camunda-jsonforms-appearance'))));
  assert.equal(
    await page.evaluate(() => Boolean(customElements.get('camunda-jsonforms-form'))),
    false,
  );
  assert.deepEqual(errors, []);
  console.log('Standalone workflow tarball installs and registers without workspace dependencies.');
} finally {
  await browser?.close();
  if (server) await new Promise((resolve) => server.close(resolve));
  rmSync(temporary, { recursive: true, force: true });
}
