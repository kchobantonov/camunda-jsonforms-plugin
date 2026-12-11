import {
  cpSync,
  existsSync,
  mkdtempSync,
  mkdirSync,
  readFileSync,
  rmSync,
  writeFileSync,
} from 'node:fs';
import { packDirectory } from './archive.mjs';
import { tmpdir } from 'node:os';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const output = resolve(root, '.artifacts');
rmSync(output, { recursive: true, force: true });
mkdirSync(output, { recursive: true });
// Only the standalone workflow is an npm product; the form ships in the plugin JAR.
for (const name of ['camunda-jsonforms-workflow']) {
  const source = resolve(root, 'packages', name);
  if (!existsSync(resolve(source, 'dist/' + name + '.js')))
    throw new Error('Run pnpm build before packing.');
  const temporary = mkdtempSync(resolve(tmpdir(), 'camunda-ui-pack-'));
  const staging = resolve(temporary, 'package');
  mkdirSync(staging);
  try {
    const original = JSON.parse(readFileSync(resolve(source, 'package.json'), 'utf8'));
    const manifest = Object.fromEntries(
      ['name', 'version', 'type', 'exports', 'repository', 'publishConfig'].map((key) => [
        key,
        original[key],
      ]),
    );
    Object.assign(manifest, {
      description: 'Camunda JSON Forms Svelte shadcn web components',
      license: 'Apache-2.0',
      files: ['dist', 'README.md', 'LICENSE', 'licenses'],
      sideEffects: true,
    });
    writeFileSync(resolve(staging, 'package.json'), JSON.stringify(manifest, null, 2) + '\n');
    cpSync(resolve(source, 'dist'), resolve(staging, 'dist'), { recursive: true });
    cpSync(resolve(source, 'README.md'), resolve(staging, 'README.md'));
    cpSync(resolve(root, '../LICENSE'), resolve(staging, 'LICENSE'));
    mkdirSync(resolve(staging, 'licenses'));
    for (const [name, file] of [
      ['shadcn-svelte', 'LICENSE'],
      ['jsonforms-svelte-ui', 'LICENSE.jsonforms-svelte'],
      ['stepper', 'stepper/LICENSE'],
      ['tags-input', 'tags-input/LICENSE'],
      ['color-picker', 'color-picker/LICENSE'],
    ])
      cpSync(
        resolve(root, 'packages/camunda-jsonforms-ui/src/lib/components/ui', file),
        resolve(staging, 'licenses', name + '.txt'),
      );
    packDirectory(
      staging,
      resolve(
        output,
        `${original.name.replace(/^@/, '').replaceAll('/', '-')}-${original.version}.tgz`,
      ),
    );
    console.log(`Packed standalone npm distribution in ${output}`);
  } finally {
    rmSync(temporary, { recursive: true, force: true });
  }
}
