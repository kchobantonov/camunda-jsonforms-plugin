/** Plain model configuration is merged under host settings without granting script trust. */
export function mergeConfiguration(base: any, override: any): any {
  if (override === null) return undefined;
  if (!override || typeof override !== 'object' || Array.isArray(override))
    return override === undefined ? base : override;
  return Object.fromEntries(
    [...new Set([...Object.keys(base ?? {}), ...Object.keys(override)])]
      .filter((key) => !['__proto__', 'constructor', 'prototype'].includes(key))
      .map((key) => [key, mergeConfiguration(base?.[key], override[key])]),
  );
}
export function formConfiguration(model: any, settings: any, host: any) {
  const config = mergeConfiguration({}, mergeConfiguration(settings, model));
  // File content can configure presentation but cannot opt the host into executable templates.
  if (config?.jsonformsExtended?.security) {
    config.jsonformsExtended = { ...config.jsonformsExtended, security: undefined };
  }
  return mergeConfiguration(config, host);
}

import { isVisible } from '@jsonforms/core';
import type { ErrorObject } from 'ajv';
/** Errors without a visible control still need a useful explanation. */
export function unplacedErrors(errors: ErrorObject[], ui: any, data: any, ajv: any): ErrorObject[] {
  const controls: string[] = [];
  function visit(element: any, shown = true) {
    if (!element || typeof element !== 'object') return;
    if (element.rule && !element.rule.condition?.validate && !element.$dynamic) {
      try {
        shown = shown && isVisible(element, data, '', ajv, {});
      } catch {
        /* Unknown rules stay visible. */
      }
    }
    if (shown && element.type === 'Control' && typeof element.scope === 'string') {
      const tokens = element.scope.slice(2).split('/');
      const path: string[] = [];
      for (let index = 0; index < tokens.length; index++) {
        if (tokens[index] === 'properties' && index + 1 < tokens.length) path.push(tokens[++index]);
      }
      if (path.length) controls.push('/' + path.join('/'));
    }
    for (const child of element.elements ?? []) visit(child, shown);
  }
  visit(ui);
  return errors.filter((error) => {
    const property =
      error.keyword === 'required'
        ? error.params?.missingProperty
        : error.keyword === 'additionalProperties'
          ? error.params?.additionalProperty
          : undefined;
    const path =
      error.instancePath +
      (typeof property === 'string' ? '/' + property.replace(/~/g, '~0').replace(/\//g, '~1') : '');
    return !controls.some((control) => path === control || path.startsWith(control + '/'));
  });
}
