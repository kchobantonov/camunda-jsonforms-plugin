import type { CamundaElement, CamundaElementOptions } from './element.js';
export type { CamundaElement, CamundaElementOptions } from './element.js';
export { registerAppearanceElement } from './appearance.js';
/** Register the workflow and appearance companion. First registration wins; elements override defaults. */
export declare function define(
  tagName?: string,
  defaults?: CamundaElementOptions,
): new () => CamundaElement;
