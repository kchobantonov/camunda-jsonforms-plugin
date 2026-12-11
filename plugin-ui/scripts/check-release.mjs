import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
const root = new URL('../../', import.meta.url);
const version = process.argv[2];
assert.match(version ?? '', /^\d+\.\d+\.\d+$/, 'Release version must be x.y.z');
for (const file of [
  'pom.xml',
  'plugin-ui/pom.xml',
  'plugin/pom.xml',
  'demo/pom.xml',
  'coverage/pom.xml',
]) {
  const source = readFileSync(new URL(file, root), 'utf8');
  assert.equal(source.match(/<version>([^<]+)<\/version>/)[1], version, file);
  if (file === 'pom.xml')
    assert(source.includes(`<tag>v${version}</tag>`), 'SCM tag must match the release');
  assert(!/<version>[^<]*-SNAPSHOT<\/version>/.test(source), `${file}: snapshot dependency`);
}
const packages = new URL('plugin-ui/packages/', root);
for (const directory of readdirSync(packages)) {
  const manifest = JSON.parse(readFileSync(new URL(`${directory}/package.json`, packages), 'utf8'));
  assert.equal(manifest.version, version, fileURLToPath(new URL(directory, packages)));
}
console.log(`Release ${version}: Maven and frontend versions agree.`);
