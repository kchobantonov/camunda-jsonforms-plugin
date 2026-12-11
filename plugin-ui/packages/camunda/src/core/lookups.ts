import { resolveSchemaPointer } from './schema';
import type { JsonSchema, UISchemaElement } from '@jsonforms/core';
import { engineJson, WorkflowError } from './lifecycle';
import { RestClient } from './rest';

/** Camunda user lookup expressed as ordinary schema choices for the shadcn renderer. */
export async function resolveUserChoices(
  client: RestClient,
  url: string,
  schema: JsonSchema,
  ui?: UISchemaElement,
): Promise<JsonSchema> {
  const scopes: string[] = [];
  function visit(node: any) {
    if (!node || typeof node !== 'object') return;
    if (
      node.type === 'Control' &&
      node.options?.camunda?.users === true &&
      typeof node.scope === 'string'
    )
      scopes.push(node.scope);
    if (Array.isArray(node.elements)) node.elements.forEach(visit);
  }
  visit(ui);
  if (!scopes.length) return schema;
  const users = await engineJson(client, url + '/user');
  if (!Array.isArray(users) || !users.length)
    throw new WorkflowError('EMPTY_USER_LOOKUP', 'No selectable users are available.');
  const result = structuredClone(schema);
  for (const scope of scopes) {
    if (!scope.startsWith('#/properties/')) continue;
    const property = resolveSchemaPointer(result, scope);
    if (property && property.type === 'string')
      property.oneOf = users.map((user) => ({
        const: user.id,
        title: [user.firstName, user.lastName].filter(Boolean).join(' ') || user.id,
      }));
  }
  return result;
}
