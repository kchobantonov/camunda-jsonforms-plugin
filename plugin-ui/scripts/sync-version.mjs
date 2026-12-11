import { readdir, readFile, writeFile } from 'node:fs/promises';

// Maven owns release versions. This script only edits manifests; it never publishes.
const version = process.argv[2];
if (!version || process.argv.length !== 3) {
  throw new Error('Usage: node scripts/sync-version.mjs <version>');
}

const packages = new URL('../packages/', import.meta.url);
for (const entry of await readdir(packages, { withFileTypes: true })) {
  if (!entry.isDirectory()) continue;
  const manifest = new URL(`${entry.name}/package.json`, packages);
  let source;
  try {
    source = await readFile(manifest, 'utf8');
  } catch (error) {
    if (error.code === 'ENOENT') continue;
    throw error;
  }
  const pkg = JSON.parse(source);
  if (pkg.version === version) continue;
  pkg.version = version;
  await writeFile(manifest, `${JSON.stringify(pkg, null, 2)}\n`);
  console.log(`${pkg.name}: ${version}`);
}
