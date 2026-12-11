import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { execFileSync } from 'node:child_process';
const version = process.argv[2];
if (!/^\d+\.\d+\.\d+(?:-SNAPSHOT)?$/.test(version ?? ''))
  throw new Error('Usage: node scripts/prepare-release.mjs <x.y.z[-SNAPSHOT]>');
const root = fileURLToPath(new URL('../../', import.meta.url));
const parent = readFileSync(resolve(root, 'pom.xml'), 'utf8');
const current = parent.match(/<version>([^<]+)<\/version>/)[1];
for (const file of [
  'pom.xml',
  'plugin-ui/pom.xml',
  'plugin/pom.xml',
  'demo/pom.xml',
  'coverage/pom.xml',
]) {
  const path = resolve(root, file);
  const source = readFileSync(path, 'utf8');
  let updated = source.replaceAll(`<version>${current}</version>`, `<version>${version}</version>`);
  if (file === 'pom.xml') {
    const tag = version.endsWith('-SNAPSHOT') ? 'HEAD' : `v${version}`;
    updated = updated.replace(/<tag>[^<]+<\/tag>/, `<tag>${tag}</tag>`);
  }
  writeFileSync(path, updated);
}
execFileSync(process.execPath, [resolve(root, 'plugin-ui/scripts/sync-version.mjs'), version], {
  stdio: 'inherit',
});
console.log('Review the version changes, run mvn clean verify, then commit before tagging.');
