/**
 * Camunda uses a 10px document root; shadow DOM does not isolate rem units.
 * Tailwind 4 also relies on non-inherited registered custom-property defaults.
 * Browsers do not consistently register @property declarations in shadow styles,
 * so initialize their compiled defaults locally in the base layer. Utilities and
 * states keep precedence, and no styles or property registrations escape the host.
 */
export function isolatedStyles(css: string): string {
  const defaults = new Map<string, string>();
  for (const [, name, body] of css.matchAll(/@property\s+(--tw-[\w-]+)\s*\{([^}]*)\}/g)) {
    const initial = body.match(/initial-value\s*:\s*([^;}]+)/)?.[1]?.trim();
    if (initial && /inherits\s*:\s*false/.test(body)) defaults.set(name, initial);
  }
  const reset = defaults.size
    ? `\n@layer base { :host, *, ::before, ::after, ::backdrop, ::file-selector-button {${[...defaults].map(([name, value]) => `${name}:${value};`).join('')}}}`
    : '';
  return (css + reset).replace(
    /(^|[\s:(,])(-?(?:\d*\.)?\d+)rem\b/g,
    (_match, prefix, value) => `${prefix}${Number(value) * 16}px`,
  );
}
