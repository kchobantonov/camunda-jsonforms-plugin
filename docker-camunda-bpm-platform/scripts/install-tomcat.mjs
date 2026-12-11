#!/usr/bin/env node
import {
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  realpathSync,
  unlinkSync,
  writeFileSync,
} from 'node:fs';
import { dirname, join, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { DOMParser, XMLSerializer } from '@xmldom/xmldom';
import { unzipSync } from 'fflate';

const pluginPackage = 'com.github.kchobantonov.camunda.jsonforms.plugin.';
const elements = (node) => Array.from(node.childNodes).filter((child) => child.nodeType === 1);
const children = (node, name) =>
  elements(node).filter(
    (child) => child.localName === name && child.namespaceURI === node.namespaceURI,
  );
const child = (node, name) => children(node, name)[0];
function add(parent, name, text, attributes = {}) {
  const document = parent.ownerDocument;
  const element = document.createElementNS(
    parent.namespaceURI,
    (parent.prefix ? parent.prefix + ':' : '') + name,
  );
  for (const [key, value] of Object.entries(attributes)) element.setAttribute(key, value);
  if (text !== undefined) element.textContent = text;
  parent.appendChild(element);
  return element;
}
function readXml(file) {
  const document = new DOMParser({
    onError(level, message) {
      if (level !== 'warning') throw new Error(`Invalid XML in ${file}: ${message}`);
    },
  }).parseFromString(readFileSync(file, 'utf8'), 'application/xml');
  if (!document.documentElement) throw new Error(`Empty XML document: ${file}`);
  return document;
}
const saveXml = (file, document) =>
  writeFileSync(file, new XMLSerializer().serializeToString(document));

function localeFilter(root, pattern) {
  for (const element of elements(root)) {
    if (
      ['filter', 'filter-mapping'].includes(element.localName) &&
      child(element, 'filter-name')?.textContent === 'jsonforms-locale'
    )
      root.removeChild(element);
  }
  const filter = add(root, 'filter');
  add(filter, 'filter-name', 'jsonforms-locale');
  add(
    filter,
    'filter-class',
    'com.github.kchobantonov.camunda.jsonforms.spring.JsonFormsLocaleFilter',
  );
  const mapping = add(root, 'filter-mapping');
  add(mapping, 'filter-name', 'jsonforms-locale');
  add(mapping, 'url-pattern', pattern);
  root.insertBefore(mapping, root.firstChild);
  root.insertBefore(filter, root.firstChild);
}

/** Enhance the native descriptors while preserving datasource, plugins, auth and comments. */
export function installTomcat(directory, { keycloak = false } = {}) {
  const root = resolve(directory);
  for (const app of ['camunda', 'engine-rest', 'camunda-invoice']) {
    const war = join(root, 'webapps', app + '.war');
    if (!existsSync(war)) continue;
    const destination = join(root, 'webapps', app);
    for (const [name, data] of Object.entries(unzipSync(readFileSync(war)))) {
      const file = resolve(destination, name);
      if (name.includes('\\') || (file !== destination && !file.startsWith(destination + sep)))
        throw new Error(`Invalid WAR entry: ${name}`);
      if (existsSync(file)) continue;
      if (name.endsWith('/')) mkdirSync(file, { recursive: true });
      else {
        mkdirSync(dirname(file), { recursive: true });
        writeFileSync(file, data);
      }
    }
    unlinkSync(war); // Avoid Tomcat subsequently replacing the enhanced exploded application.
  }
  const servlet = join(root, 'lib/servlet-api.jar');
  if (
    existsSync(servlet) &&
    !Object.hasOwn(unzipSync(readFileSync(servlet)), 'jakarta/servlet/Servlet.class')
  )
    throw new Error('JSON Forms requires the Jakarta-based Camunda 7.24 Tomcat image');
  const manifest = join(root, 'jsonforms-libraries.json');
  if (existsSync(manifest)) {
    const libraries = readdirSync(join(root, 'lib'));
    for (const name of JSON.parse(readFileSync(manifest, 'utf8'))) {
      const artifact = name.split(/-(?=\d)/, 1)[0];
      for (const previous of libraries) {
        const suffix = previous.slice(artifact.length);
        if (
          previous !== name &&
          previous.startsWith(artifact) &&
          /^-\d.*\.jar$/.test(suffix) &&
          existsSync(join(root, 'lib', previous))
        )
          unlinkSync(join(root, 'lib', previous));
      }
    }
  }
  const engineFile = join(root, 'conf/bpm-platform.xml');
  const engineDocument = readXml(engineFile);
  const engines = children(engineDocument.documentElement, 'process-engine');
  if (!engines.length)
    throw new Error('Unsupported bpm-platform.xml: no process engine configuration found');
  for (const engine of engines) {
    const plugins = child(engine, 'plugins') ?? add(engine, 'plugins');
    const register = (name) => {
      if (
        !children(plugins, 'plugin').some(
          (item) => child(item, 'class')?.textContent.trim() === pluginPackage + name,
        )
      )
        add(add(plugins, 'plugin'), 'class', pluginPackage + name);
    };
    register('JsonFormsStandalonePlugin');
    if (keycloak) register('JsonFormsStandaloneKeycloakPlugin');
    const properties =
      child(engine, 'properties') ??
      engine.insertBefore(
        engineDocument.createElementNS(engine.namespaceURI, 'properties'),
        plugins,
      );
    if (
      !children(properties, 'property').some(
        (item) => item.getAttribute('name') === 'defaultUserPermissionNameForTask',
      )
    )
      add(properties, 'property', 'TASK_WORK', { name: 'defaultUserPermissionNameForTask' });
  }
  saveXml(engineFile, engineDocument);

  const restFile = join(root, 'webapps/engine-rest/WEB-INF/web.xml');
  const restDocument = readXml(restFile);
  const restRoot = restDocument.documentElement;
  let replaced = false;
  for (const value of Array.from(
    restRoot.getElementsByTagNameNS(restRoot.namespaceURI, 'param-value'),
  )) {
    if (
      /\.(CamundaJaxRsApplication|DefaultApplication|JsonFormsStandaloneRestApplication)$/.test(
        value.textContent.trim(),
      )
    ) {
      value.textContent = pluginPackage + 'JsonFormsStandaloneRestApplication';
      replaced = true;
    }
  }
  if (!replaced)
    throw new Error(
      'Unsupported engine-rest web.xml: no native REST Application registration found',
    );
  localeFilter(restRoot, '/*');
  saveXml(restFile, restDocument);

  const webFile = join(root, 'webapps/camunda/WEB-INF/web.xml');
  const webDocument = readXml(webFile);
  const webRoot = webDocument.documentElement;
  for (const listener of children(webRoot, 'listener')) {
    if (
      child(listener, 'listener-class')?.textContent.endsWith(
        '.JsonFormsStandaloneWebappInitializer',
      )
    )
      webRoot.removeChild(listener);
  }
  const listener = add(webRoot, 'listener');
  add(listener, 'listener-class', pluginPackage + 'JsonFormsStandaloneWebappInitializer');
  webRoot.insertBefore(listener, webRoot.firstChild);
  localeFilter(webRoot, '/api/engine/*');
  saveXml(webFile, webDocument);
}

if (process.argv[1] && realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)) {
  if (!process.argv[2])
    throw new Error('Usage: node install-tomcat.mjs <camunda-directory> [--keycloak]');
  installTomcat(process.argv[2], { keycloak: process.argv.includes('--keycloak') });
}
