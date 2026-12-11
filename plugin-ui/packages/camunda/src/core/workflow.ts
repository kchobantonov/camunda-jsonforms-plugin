import { CamundaFormApi, getParameterByName } from './api';
import { definitionPath, describeError, engineJson, WorkflowError } from './lifecycle';
import { RestClient, MutationError, writeOutcome, type WriteProgress } from './rest';
import type { CamundaFormContext, Task } from './types';
export interface WorkflowConfig {
  url: string;
  processDefinitionId?: string;
  processDefinitionKey?: string;
  tenantId?: string;
  processInstanceId?: string;
  taskId?: string;
  taskDefinitionKey?: string;
  startMode?: 'auto' | 'form' | 'direct';
  businessKey?: string;
  variables?: Record<string, unknown>;
  taskWaitTimeout?: number;
}
export interface WorkflowStep {
  kind: 'start' | 'task' | 'waiting' | 'completed';
  processInstanceId?: string;
  task?: Task;
  tasks?: Task[];
  state?: string;
  form?: CamundaFormContext;
}
export class WorkflowCancelled extends Error {
  constructor() {
    super('Workflow resolution cancelled');
  }
}
const formKey = (key?: string) =>
  Boolean(getParameterByName('deployment', key) || getParameterByName('path', key));
function assertCurrent(signal?: AbortSignal) {
  if (signal?.aborted) throw new WorkflowCancelled();
}
async function delay(ms: number, signal?: AbortSignal) {
  assertCurrent(signal);
  await new Promise<void>((resolve, reject) => {
    const abort = () => {
      clearTimeout(timer);
      reject(new WorkflowCancelled());
    };
    const timer = setTimeout(() => {
      signal?.removeEventListener('abort', abort);
      resolve();
    }, ms);
    signal?.addEventListener('abort', abort, { once: true });
  });
}
const sameDefinition = (instance: any, config: WorkflowConfig) => {
  if (config.processDefinitionId && instance.definitionId !== config.processDefinitionId)
    return false;
  return !(config.tenantId && instance.tenantId !== config.tenantId);
};
async function verifyInstance(client: RestClient, config: WorkflowConfig, instance: any) {
  let matches = sameDefinition(instance, config);
  if (!config.processDefinitionId && config.processDefinitionKey) {
    const definition = await engineJson(
      client,
      `${config.url}/process-definition/${encodeURIComponent(instance.definitionId)}`,
    );
    matches = matches && definition.key === config.processDefinitionKey;
  }
  if (!matches)
    throw new WorkflowError(
      'PROCESS_INSTANCE_NOT_OF_DEFINITION',
      `The process instance ${instance.id} is not an instance of ${config.processDefinitionId ?? config.processDefinitionKey}`,
    );
}
async function supportedTasks(client: RestClient, url: string, tasks: Task[]): Promise<Task[]> {
  const supported: Task[] = [];
  for (const task of tasks) {
    if (!task.formKey)
      task.formKey = (
        await engineJson(client, `${url}/task/${encodeURIComponent(task.id)}/form`)
      ).key;
    if (formKey(task.formKey)) supported.push(task);
  }
  return supported;
}
export async function resolveTaskStep(
  client: RestClient,
  config: WorkflowConfig,
  instanceId: string,
): Promise<WorkflowStep> {
  const signal = client.options.signal;
  const timeout = config.taskWaitTimeout ?? 30000;
  if (!Number.isFinite(timeout) || timeout < 0)
    throw new WorkflowError(
      'INVALID_WORKFLOW_CONFIG',
      'Task wait timeout must be a non-negative number.',
    );
  const deadline = Date.now() + timeout;
  let interval = 250;
  let taskRaces = 0;
  for (;;) {
    assertCurrent(signal);
    let instance: any;
    try {
      instance = await engineJson(
        client,
        `${config.url}/process-instance/${encodeURIComponent(instanceId)}`,
      );
    } catch (error) {
      if (!(error instanceof WorkflowError) || error.status !== 404) throw error;
      let history: any;
      try {
        history = await engineJson(
          client,
          `${config.url}/history/process-instance/${encodeURIComponent(instanceId)}`,
        );
      } catch (historyError) {
        if (
          !(historyError instanceof WorkflowError) ||
          ![401, 403, 404].includes(historyError.status ?? 0)
        )
          throw historyError;
      }
      if (history?.endTime)
        return { kind: 'completed', processInstanceId: instanceId, state: history.state };
      throw new WorkflowError(
        'PROCESS_INSTANCE_UNAVAILABLE',
        'This process instance is unavailable; its completion could not be verified.',
      );
    }
    await verifyInstance(client, config, instance);
    if (instance.suspended)
      throw new WorkflowError(
        'PROCESS_INSTANCE_SUSPENDED',
        'This process instance is suspended. Refresh after it is reactivated.',
      );
    const params = new URLSearchParams({ processInstanceId: instanceId });
    if (config.processDefinitionId) params.set('processDefinitionId', config.processDefinitionId);
    else if (config.processDefinitionKey)
      params.set('processDefinitionKey', config.processDefinitionKey);
    if (config.tenantId) params.set('tenantIdIn', config.tenantId);
    // Include suspended tasks so an individually suspended task cannot look like absent work.
    const all = await engineJson(client, `${config.url}/task?${params}`);
    if (!Array.isArray(all))
      throw new WorkflowError('INVALID_TASKS_RESPONSE', 'Invalid task query response.');
    let supported: Task[];
    try {
      supported = await supportedTasks(client, config.url, all);
    } catch (error) {
      if (describeError(error).status === 404 && taskRaces++ < 2) continue;
      throw error;
    }
    if (
      supported.some((task) => task.id === config.taskId && task.suspended) ||
      (supported.length && supported.every((task) => task.suspended))
    ) {
      throw new WorkflowError(
        'TASK_SUSPENDED',
        'This task is suspended. Refresh after it is reactivated.',
      );
    }
    const tasks = supported
      .filter((task) => !task.suspended)
      .sort(
        (a, b) =>
          (b.priority ?? 0) - (a.priority ?? 0) ||
          (a.created ?? '').localeCompare(b.created ?? '') ||
          (a.taskDefinitionKey ?? '').localeCompare(b.taskDefinitionKey ?? '') ||
          a.id.localeCompare(b.id),
      );
    const task =
      tasks.find((task) => task.id === config.taskId) ??
      tasks.find((task) => task.taskDefinitionKey === config.taskDefinitionKey) ??
      tasks[0];
    if (task) {
      let form: CamundaFormContext;
      try {
        form = await new CamundaFormApi().loadForm(client, {
          url: config.url,
          taskId: task.id,
        });
      } catch (error) {
        // Task queries and form reads are separate requests. An external
        // completion can remove the selected task between them.
        if (describeError(error).status === 404 && taskRaces++ < 2) continue;
        throw error;
      }
      assertCurrent(signal);
      return { kind: 'task', processInstanceId: instanceId, tasks, task, form };
    }
    if (all.length || Date.now() >= deadline)
      return { kind: 'waiting', processInstanceId: instanceId };
    await delay(Math.min(interval, Math.max(0, deadline - Date.now())), signal);
    interval = Math.min(interval * 2, 2000);
  }
}
export function directVariables(variables: Record<string, unknown> = {}) {
  if (!variables || typeof variables !== 'object' || Array.isArray(variables))
    throw new WorkflowError('INVALID_WORKFLOW_CONFIG', 'Initial variables must be an object.');
  return Object.fromEntries(
    Object.entries(variables)
      .filter(([, value]) => value !== undefined)
      .map(([name, value]) => [
        name,
        value &&
        typeof value === 'object' &&
        Object.hasOwn(value, 'value') &&
        Object.hasOwn(value, 'type')
          ? value
          : value === null
            ? { type: 'Null', value: null }
            : typeof value === 'object'
              ? { type: 'Json', value: JSON.stringify(value) }
              : { value },
      ]),
  );
}
export async function resolveWorkflowStart(
  client: RestClient,
  config: WorkflowConfig,
  onStarted?: (instance: any) => void,
  onStartAttempt?: () => void,
): Promise<WorkflowStep> {
  if (config.processInstanceId) return resolveTaskStep(client, config, config.processInstanceId);
  const path = definitionPath(config);
  const definition = await engineJson(client, config.url + path);
  if (definition.suspended)
    throw new WorkflowError(
      'PROCESS_DEFINITION_SUSPENDED',
      'This process definition is suspended. Refresh after it is reactivated.',
    );
  const exact = { ...config, processDefinitionId: definition.id };
  if (config.startMode !== 'direct') {
    const start = await engineJson(client, `${config.url}${definitionPath(exact)}/startForm`);
    if (formKey(start.key)) {
      const form = await new CamundaFormApi().loadForm(client, {
        url: config.url,
        processDefinitionId: definition.id,
      });
      assertCurrent(client.options.signal);
      return { kind: 'start', form };
    }
    if (config.startMode === 'form')
      throw new WorkflowError('NO_START_FORM', 'This process has no JSON Forms start form.');
  }
  const body = JSON.stringify({
    variables: directVariables(config.variables),
    businessKey: config.businessKey,
  });
  assertCurrent(client.options.signal);
  onStartAttempt?.();
  const progress: WriteProgress = {};
  // Cancel reads, never discard an in-flight start's answer by aborting its write.
  const submitClient = new RestClient(client.interceptors, {
    ...client.options,
    signal: undefined,
    phase: 'submit',
  });
  let instance: any;
  try {
    instance = await engineJson(
      submitClient,
      config.url + definitionPath(exact) + '/start',
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body,
      },
      progress,
    );
    if (typeof instance?.id !== 'string' || !instance.id)
      throw new WorkflowError(
        'INVALID_PROCESS_INSTANCE_RESPONSE',
        'The engine did not return a process instance id.',
      );
  } catch (error) {
    throw new MutationError(error, writeOutcome(progress));
  }
  onStarted?.(instance);
  assertCurrent(client.options.signal);
  return resolveTaskStep(client, exact, instance.id);
}
