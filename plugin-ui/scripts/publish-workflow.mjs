import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
const directory = resolve(process.argv[2] ?? '.artifacts');
const archives = readdirSync(directory).filter((file) => file.endsWith('.tgz'));
assert.equal(archives.length, 1, 'Expected exactly one workflow npm tarball');
const archive = resolve(directory, archives[0]);
const manifest = JSON.parse(
  execFileSync('tar', ['-xOf', archive, 'package/package.json'], { encoding: 'utf8' }),
);
assert.equal(manifest.name, '@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent');
assert.match(manifest.version, /^\d+\.\d+\.\d+$/);
assert(!manifest.private && !manifest.dependencies && !manifest.peerDependencies);
const response = await fetch(
  `https://registry.npmjs.org/${encodeURIComponent(manifest.name)}/${manifest.version}`,
);
if (response.ok) {
  const published = await response.json();
  const integrity = 'sha512-' + createHash('sha512').update(readFileSync(archive)).digest('base64');
  assert.equal(
    published.dist.integrity,
    integrity,
    'Existing npm version differs from the verified artifact',
  );
  console.log('Identical npm artifact already published; skipping retry.');
} else {
  assert.equal(response.status, 404, `npm lookup failed: ${response.status}`);
  execFileSync('npm', ['publish', archive, '--access', 'public'], { stdio: 'inherit' });
}
