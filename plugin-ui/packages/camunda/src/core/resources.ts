/** Editor-compatible form definitions are selected explicitly; no sibling manifest discovery. */
export const isFormDefinition = (location: string) => location.endsWith('.form.json');
const parts = new Set(['schema', 'uischema', 'data', 'uischemas', 'config', 'i18n', 'uidata']);
export const formResourceReference = (definition: string, reference: unknown): string => {
  if (
    typeof reference !== 'string' ||
    !reference.trim() ||
    reference.startsWith('/') ||
    reference.includes('\\') ||
    reference.includes(':') ||
    !reference.endsWith('.json') ||
    reference.split('/').includes('..')
  )
    throw new Error('Form resources must be relative JSON paths within the definition directory');
  return (
    definition.slice(0, definition.lastIndexOf('/') + 1) +
    reference
      .split('/')
      .filter((part) => part && part !== '.')
      .join('/')
  );
};
export async function resolveFormDefinition(
  location: string,
  document: any,
  read: (name: string) => Promise<any>,
) {
  if (!document || typeof document !== 'object' || Array.isArray(document))
    throw new Error('A form definition must be an object');
  if (Object.hasOwn(document, 'translations'))
    throw new Error('Use i18n in .form.json definitions');
  const { resources, ...model } = document;
  if (resources !== undefined) {
    if (!resources || typeof resources !== 'object' || Array.isArray(resources))
      throw new Error('Form resources must be an object');
    const assigned = new Set([location]);
    for (const [part, reference] of Object.entries(resources)) {
      if (!parts.has(part)) throw new Error(`Unknown form resource: ${part}`);
      if (Object.hasOwn(model, part)) throw new Error(`${part} cannot be inline and referenced`);
      const name = formResourceReference(location, reference);
      if (assigned.has(name)) throw new Error('Each form part must use a different file');
      assigned.add(name);
      model[part] = await read(name);
    }
  }
  if (model.schema === undefined) throw new Error('A Camunda form definition needs a schema');
  if (
    typeof model.schema !== 'boolean' &&
    (!model.schema || typeof model.schema !== 'object' || Array.isArray(model.schema))
  )
    throw new Error('Form schema must be an object or boolean');
  for (const part of ['config', 'i18n'])
    if (
      model[part] !== undefined &&
      (!model[part] || typeof model[part] !== 'object' || Array.isArray(model[part]))
    )
      throw new Error(`${part} must be an object`);
  if (model.uischemas !== undefined && !Array.isArray(model.uischemas))
    throw new Error('uischemas must be an array');
  return model;
}
