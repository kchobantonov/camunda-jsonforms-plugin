#!/usr/bin/env node
import { createRequire } from 'node:module';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

// One-shot driver: the pinned upstream plugin leaves compiler watch handles open
// on newer Node versions. Await every write/close hook before terminating the build.
process.env.NODE_ENV = 'production';
try {
  const source = resolve(process.argv[2] ?? process.cwd());
  process.chdir(source);
  const require = createRequire(resolve(source, 'package.json'));
  const { rollup } = await import(pathToFileURL(require.resolve('rollup')).href);
  const { default: configuration } = await import(
    pathToFileURL(resolve(source, 'rollup.config.mjs')).href
  );
  for (const { output, ...input } of configuration) {
    const bundle = await rollup(input);
    try {
      for (const target of Array.isArray(output) ? output : [output]) await bundle.write(target);
    } finally {
      await bundle.close();
    }
  }
  console.log('Built all pinned history-plugin assets.');
  process.exit(0);
} catch (error) {
  console.error(error);
  process.exit(1);
}
