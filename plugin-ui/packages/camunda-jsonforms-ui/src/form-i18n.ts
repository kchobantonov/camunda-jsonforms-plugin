import { createCatalogTranslator } from '@chobantonov/jsonforms-svelte-renderer-common';
import { createTranslator } from '@jsonforms/core';

export function createFormTranslator(
  ...args: Parameters<typeof createCatalogTranslator>
): ReturnType<typeof createCatalogTranslator> {
  const translate = createCatalogTranslator(...args);
  const absent = '\u0000optional-validation-translation\u0000';
  return createTranslator((key, fallback, values) => {
    // JSON Forms probes field, keyword and raw AJV messages before using its
    // built-in fallback. Missing entries in these probes are expected.
    const optional = fallback === undefined && (values?.error || values?.errors);
    const result = translate(key, optional ? absent : fallback, values);
    return optional && result === absent ? undefined : result;
  });
}
