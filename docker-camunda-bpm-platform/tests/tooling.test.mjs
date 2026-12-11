import assert from 'node:assert/strict';
import { afterEach, test } from 'node:test';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { DOMParser } from '@xmldom/xmldom';
import { zipSync, unzipSync } from 'fflate';
import { installTomcat } from '../scripts/install-tomcat.mjs';
import { prepareOverlay } from '../scripts/prepare-overlay.mjs';

const temporary = [];
const directory = () => {
  const path = mkdtempSync(join(tmpdir(), 'jsonforms-docker-'));
  temporary.push(path);
  return path;
};
afterEach(() => {
  for (const path of temporary.splice(0)) rmSync(path, { recursive: true, force: true });
});
function write(root, path, value) {
  const file = join(root, path);
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, value);
}
const parse = (file) =>
  new DOMParser().parseFromString(readFileSync(file, 'utf8'), 'application/xml');
const names = (document, tag) =>
  Array.from(document.getElementsByTagNameNS('*', tag)).map((node) => node.textContent);
function fixture() {
  const root = directory();
  write(
    root,
    'conf/bpm-platform.xml',
    `<?xml version="1.0"?><bpm-platform xmlns="http://www.camunda.org/schema/1.0/BpmPlatform">
    <!-- preserve native settings --><process-engine name="default"><datasource>java:jdbc/ProcessEngine</datasource>
    <plugins><plugin><class>NativeEnginePlugin</class></plugin></plugins></process-engine></bpm-platform>`,
  );
  write(
    root,
    'webapps/engine-rest/WEB-INF/web.xml',
    `<web-app xmlns="https://jakarta.ee/xml/ns/jakartaee">
    <!-- existing auth configuration --><filter><filter-name>native-auth</filter-name><filter-class>NativeAuth</filter-class></filter>
    <servlet><init-param><param-name>jakarta.ws.rs.Application</param-name><param-value>org.camunda.bpm.engine.rest.impl.application.DefaultApplication</param-value></init-param></servlet></web-app>`,
  );
  write(
    root,
    'webapps/camunda/WEB-INF/web.xml',
    '<web-app xmlns="https://jakarta.ee/xml/ns/jakartaee"><listener><listener-class>NativeWebappListener</listener-class></listener></web-app>',
  );
  write(
    root,
    'lib/servlet-api.jar',
    zipSync({ 'jakarta/servlet/Servlet.class': new Uint8Array([1]) }),
  );
  return root;
}

test('native settings and authentication survive idempotent standalone registration', () => {
  const root = fixture();
  installTomcat(root, { keycloak: true });
  const paths = [
    'conf/bpm-platform.xml',
    'webapps/engine-rest/WEB-INF/web.xml',
    'webapps/camunda/WEB-INF/web.xml',
  ];
  const before = paths.map((path) => readFileSync(join(root, path), 'utf8'));
  installTomcat(root, { keycloak: true });
  assert.deepEqual(
    paths.map((path) => readFileSync(join(root, path), 'utf8')),
    before,
  );
  const engine = parse(join(root, paths[0]));
  assert.deepEqual(names(engine, 'datasource'), ['java:jdbc/ProcessEngine']);
  assert.equal(
    names(engine, 'class').filter((name) => name.endsWith('.JsonFormsStandalonePlugin')).length,
    1,
  );
  assert.equal(
    names(engine, 'class').filter((name) => name.endsWith('.JsonFormsStandaloneKeycloakPlugin'))
      .length,
    1,
  );
  assert(names(engine, 'class').includes('NativeEnginePlugin'));
  assert(names(parse(join(root, paths[1])), 'filter-class').includes('NativeAuth'));
  assert(names(parse(join(root, paths[2])), 'listener-class').includes('NativeWebappListener'));
  assert(before[0].includes('preserve native settings'));
  assert(before[1].includes('existing auth configuration'));
});

test('WAR expansion keeps overlay assets and removes superseded shared libraries', () => {
  const root = fixture();
  write(root, 'webapps/camunda/app/cockpit/scripts/config.js', 'overlay');
  write(
    root,
    'webapps/camunda.war',
    zipSync({
      'native.txt': new TextEncoder().encode('native'),
      'app/cockpit/scripts/config.js': new TextEncoder().encode('old'),
    }),
  );
  write(root, 'jsonforms-libraries.json', JSON.stringify(['jackson-core-2.18.3.jar']));
  write(root, 'lib/jackson-core-2.18.3.jar', 'selected');
  write(root, 'lib/jackson-core-2.15.4.jar', 'old');
  installTomcat(root);
  assert.equal(
    readFileSync(join(root, 'webapps/camunda/app/cockpit/scripts/config.js'), 'utf8'),
    'overlay',
  );
  assert.equal(readFileSync(join(root, 'webapps/camunda/native.txt'), 'utf8'), 'native');
  assert(!existsSync(join(root, 'webapps/camunda.war')));
  assert(!existsSync(join(root, 'lib/jackson-core-2.15.4.jar')));
  assert(existsSync(join(root, 'lib/jackson-core-2.18.3.jar')));
});

test('unsupported javax servlet distributions fail explicitly', () => {
  const root = fixture();
  write(
    root,
    'lib/servlet-api.jar',
    zipSync({ 'javax/servlet/Servlet.class': new Uint8Array([1]) }),
  );
  assert.throws(() => installTomcat(root), /Jakarta-based/);
});

test('generated JARs separate shared engine code from webapp-only classes and services', () => {
  const root = directory(),
    output = directory();
  const pkg = 'plugin/target/classes/com/github/kchobantonov/camunda/jsonforms/';
  for (const name of [
    'JsonFormsStandalonePlugin',
    'JsonFormsFormService',
    'JsonFormsSubmissionSnapshot',
    'JsonFormsRestExceptionHandler',
    'JsonFormsValidatorExceptionDto',
    'JsonFormsStandaloneRestApplication',
    'JsonFormsCockpitPlugin',
    'JsonFormsCockpitPluginResource',
    'JsonFormsCamundaJerseyResourceConfig',
  ]) {
    write(root, pkg + 'plugin/' + name + '.class', 'class-data');
  }
  for (const name of [
    'JsonFormsPluginConfig',
    'JsonFormsLocaleFilter',
    'JsonFormsCockpitProperties',
  ])
    write(root, pkg + 'spring/' + name + '.class', 'class-data');
  write(
    root,
    'plugin/target/classes/META-INF/services/org.camunda.bpm.cockpit.plugin.spi.CockpitPlugin',
    'provider',
  );
  write(
    root,
    'plugin/target/classes/META-INF/resources/webjars/camunda/app/tasklist/scripts/component.js',
    'component',
  );
  write(root, 'plugin/target/classes/META-INF/resources/webjars/forms/jsonforms.html', 'template');
  write(root, 'plugin/target/docker-dependencies/json-schema-validator-2.0.8.jar', 'schema');
  write(root, 'plugin/target/docker-dependencies/spring-boot-3.4.5.jar', 'omit');
  write(
    root,
    'plugin/target/docker-example-classes/org/camunda/bpm/example/invoice/InvoiceProcessApplication.class',
    'invoice',
  );
  write(root, 'demo/src/main/resources/processes/invoice/forms/start.schema.json', '{}');
  write(root, 'docker-camunda-bpm-platform/camunda-invoice/classes/invoice.bpmn', 'bpmn');
  prepareOverlay(root, output);
  const core = Object.keys(
    unzipSync(readFileSync(join(output, 'lib/camunda-jsonforms-engine.jar'))),
  );
  const rest = Object.keys(
    unzipSync(
      readFileSync(join(output, 'webapps/engine-rest/WEB-INF/lib/camunda-jsonforms-rest.jar')),
    ),
  );
  const cockpit = Object.keys(
    unzipSync(
      readFileSync(join(output, 'webapps/camunda/WEB-INF/lib/camunda-jsonforms-cockpit.jar')),
    ),
  );
  assert(core.some((name) => name.endsWith('/JsonFormsStandalonePlugin.class')));
  assert(!core.some((name) => /RestExceptionHandler|ExceptionDto|CockpitPlugin/.test(name)));
  assert(rest.some((name) => name.endsWith('/JsonFormsValidatorExceptionDto.class')));
  assert(cockpit.some((name) => name.endsWith('/JsonFormsRestExceptionHandler.class')));
  assert(cockpit.includes('META-INF/services/org.camunda.bpm.cockpit.plugin.spi.CockpitPlugin'));
  assert(!core.some((name) => name.endsWith('/JsonFormsPluginConfig.class')));
  assert(!existsSync(join(output, 'lib/spring-boot-3.4.5.jar')));
});
