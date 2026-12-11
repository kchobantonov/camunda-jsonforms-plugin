#!/usr/bin/env node
import {
  cpSync,
  copyFileSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  realpathSync,
  writeFileSync,
} from 'node:fs';
import { basename, dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { zipSync } from 'fflate';

/** Split the shared engine and webapp adapters along Tomcat's classloader boundaries. */
export function prepareOverlay(repository, destination) {
  const root = resolve(repository);
  const output = resolve(destination);
  if (root === output) throw new Error('The overlay output must differ from the source repository');
  const classes = join(root, 'plugin/target/classes');
  const prefix = 'com/github/kchobantonov/camunda/jsonforms/';
  const restClasses = new Set([
    'JsonFormsRestExceptionHandler',
    'JsonFormsValidatorExceptionHandler',
    'JsonFormsStandaloneRestApplication',
    'JsonFormsValidatorExceptionDto',
    'JsonFormsStandaloneWebappInitializer',
    'JsonFormsTasklistConfigServlet',
  ]);
  const cockpitClasses = new Set(['JsonFormsCockpitPlugin', 'JsonFormsCockpitPluginResource']);
  const core = {},
    rest = {},
    cockpit = {};
  function walk(directory) {
    for (const entry of readdirSync(directory, { withFileTypes: true }).sort((a, b) =>
      a.name.localeCompare(b.name),
    )) {
      const file = join(directory, entry.name);
      if (entry.isDirectory()) {
        walk(file);
        continue;
      }
      if (!entry.isFile()) continue;
      const name = relative(classes, file).split('\\').join('/');
      const simple = basename(file, '.class').split('$')[0];
      const data = new Uint8Array(readFileSync(file));
      if (name.startsWith(prefix + 'spring/')) {
        if (simple === 'JsonFormsLocaleFilter') core[name] = data;
        else if (
          [
            'JsonFormsCockpitProperties',
            'JsonFormsTasklistProperties',
            'JsonFormsFrontendProperties',
          ].includes(simple)
        )
          cockpit[name] = data;
      } else if (name.startsWith(prefix + 'plugin/')) {
        if (restClasses.has(simple)) {
          rest[name] = data;
          cockpit[name] = data;
        } else if (cockpitClasses.has(simple)) cockpit[name] = data;
        else if (simple !== 'JsonFormsCamundaJerseyResourceConfig') core[name] = data;
      } else if (name.startsWith('plugin-webapp/') || name.endsWith('CockpitPlugin'))
        cockpit[name] = data;
      else if (name.startsWith('jsv-messages')) core[name] = data;
    }
  }
  walk(classes);
  function jar(entries, name) {
    const file = join(output, name);
    mkdirSync(dirname(file), { recursive: true });
    const files = Object.fromEntries(
      Object.entries(entries).map(([path, data]) => [
        path,
        [data, { mtime: new Date('2000-01-01T00:00:00Z') }],
      ]),
    );
    writeFileSync(file, zipSync(files, { level: 6 }));
  }
  jar(core, 'lib/camunda-jsonforms-engine.jar');
  jar(rest, 'webapps/engine-rest/WEB-INF/lib/camunda-jsonforms-rest.jar');
  jar(cockpit, 'webapps/camunda/WEB-INF/lib/camunda-jsonforms-cockpit.jar');
  const dependencyDirectory = join(root, 'plugin/target/docker-dependencies');
  const dependencies = readdirSync(dependencyDirectory)
    .filter((name) => name.endsWith('.jar') && !name.startsWith('spring-boot-'))
    .sort();
  if (!dependencies.length)
    throw new Error('Missing standalone dependencies: build the Maven docker profile first');
  writeFileSync(
    join(output, 'jsonforms-libraries.json'),
    JSON.stringify(dependencies, null, 2) + '\n',
  );
  for (const name of dependencies)
    copyFileSync(join(dependencyDirectory, name), join(output, 'lib', name));
  const copy = (source, target) =>
    cpSync(join(root, source), join(output, target), { recursive: true });
  copy('plugin/target/classes/META-INF/resources/webjars/camunda', 'webapps/camunda');
  copy(
    'plugin/target/classes/META-INF/resources/webjars/forms',
    'webapps/camunda-invoice/webjars/forms',
  );
  copy(
    'demo/src/main/resources/processes/invoice/forms',
    'webapps/camunda-invoice/WEB-INF/classes/forms',
  );
  copy(
    'docker-camunda-bpm-platform/camunda-invoice/classes',
    'webapps/camunda-invoice/WEB-INF/classes',
  );
  copy('plugin/target/docker-example-classes', 'webapps/camunda-invoice/WEB-INF/classes');
}

if (process.argv[1] && realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)) {
  if (process.argv.length !== 4)
    throw new Error('Usage: node prepare-overlay.mjs <repository> <output>');
  prepareOverlay(process.argv[2], process.argv[3]);
}
