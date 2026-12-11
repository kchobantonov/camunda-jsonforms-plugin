import { registerWorkflowElement } from 'camunda-jsonforms-ui';
import type {
  CamundaElement,
  CamundaElementOptions,
} from '../../camunda-jsonforms-ui/types/element';
import { registerAppearanceElement } from 'camunda-jsonforms-ui/appearance';
export { registerAppearanceElement };

/** Register a workflow tag and its shared appearance companion; importing this entry defines neither. */
export function define(
  tagName = 'camunda-jsonforms-workflow',
  defaults: CamundaElementOptions = {},
): new () => CamundaElement {
  const Workflow = registerWorkflowElement(tagName, defaults);
  registerAppearanceElement();
  return Workflow as new () => CamundaElement;
}
