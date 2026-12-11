/** Resolve a local schema reference or UI scope, decoding JSON Pointer tokens. */
export const resolveSchemaPointer = (root: any, pointer: string): any =>
  pointer
    .slice(2)
    .split('/')
    .reduce((node: any, key: string) => node?.[key.replace(/~1/g, '/').replace(/~0/g, '~')], root);

function mayContainWriteOnly(schema: any): boolean {
  if (!schema || typeof schema !== 'object') return false;
  if (schema.writeOnly === true || schema.$ref || schema.$dynamicRef || schema.$recursiveRef)
    return true;
  return Object.values(schema).some(mayContainWriteOnly);
}

/**
 * Defensive client read filtering. All possible alternatives are redacted conservatively;
 * the server remains authoritative for data-dependent annotation evaluation.
 */
export function redactWriteOnly(value: any, schema: any, root = schema, depth = 0): any {
  if (depth > 128) return undefined;
  if (!schema || typeof schema !== 'object') return value;
  if (
    (schema !== root && schema.$id && mayContainWriteOnly(schema)) ||
    schema.writeOnly === true ||
    schema.$dynamicRef ||
    schema.$recursiveRef
  )
    return undefined;
  if (schema.$ref) {
    if (schema.$ref !== '#' && !schema.$ref.startsWith('#/')) return undefined;
    const target = schema.$ref === '#' ? root : resolveSchemaPointer(root, schema.$ref);
    if (!target) return undefined;
    value = redactWriteOnly(value, target, root, depth + 1);
  }
  if (value === undefined) return undefined;
  for (const branch of [
    ...(schema.allOf ?? []),
    ...(schema.anyOf ?? []),
    ...(schema.oneOf ?? []),
    schema.if,
    schema.then,
    schema.else,
  ].filter(Boolean)) {
    value = redactWriteOnly(value, branch, root, depth + 1);
    if (value === undefined) return undefined;
  }
  // Unsupported applicators can hide an annotation: withhold rather than guessing.
  if (mayContainWriteOnly(schema.unevaluatedProperties)) return undefined;
  if (mayContainWriteOnly(schema.unevaluatedItems)) return undefined;
  if (
    [schema.dependentSchemas, schema.dependencies, schema.not, schema.contains].some(
      mayContainWriteOnly,
    )
  )
    return undefined;
  if (Array.isArray(value)) {
    return value
      .map((entry, index) =>
        redactWriteOnly(
          entry,
          schema.prefixItems?.[index] ??
            (Array.isArray(schema.items)
              ? (schema.items[index] ?? schema.additionalItems)
              : schema.items),
          root,
          depth + 1,
        ),
      )
      .filter((entry) => entry !== undefined);
  }
  if (value && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value).flatMap(([name, entry]) => {
        const definitions = [schema.properties?.[name]];
        for (const [pattern, rule] of Object.entries(schema.patternProperties ?? {})) {
          try {
            if (new RegExp(pattern).test(name)) definitions.push(rule);
          } catch {
            return [];
          }
        }
        if (definitions.every((rule) => rule === undefined))
          definitions.push(schema.additionalProperties);
        let safe = entry;
        for (const rule of definitions) safe = redactWriteOnly(safe, rule, root, depth + 1);
        return safe === undefined ? [] : [[name, safe]];
      }),
    );
  }
  return value;
}
