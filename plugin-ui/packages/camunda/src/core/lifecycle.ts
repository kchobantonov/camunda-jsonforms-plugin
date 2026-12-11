import { AppException } from './errors';
import { RestClient, MutationError, type WriteProgress } from './rest';
import { ResponseException, type CamundaFormConfig, isTaskIdConfig } from './types';
export class WorkflowError extends Error {
  constructor(
    readonly code: string,
    message: string,
    readonly status?: number,
    readonly data?: unknown,
  ) {
    super(message);
    this.name = 'WorkflowError';
  }
}
export async function engineJson(
  client: RestClient,
  url: string,
  init?: RequestInit,
  progress?: WriteProgress,
): Promise<any> {
  const response = await (progress ? client.fetch(url, init, progress) : client.fetch(url, init));
  if (progress?.sent && progress.answer !== response)
    throw new WorkflowError(
      'REPLACED_SUBMISSION_RESPONSE',
      'The submission response was replaced; its outcome must be verified.',
    );
  if (response.redirected)
    throw new WorkflowError(
      'UNEXPECTED_REDIRECT',
      'The engine request was redirected; its outcome must be verified.',
    );
  if (!response.ok) {
    const body = await response.json().catch(() => ({}));
    throw new WorkflowError(
      response.status === 503 ? 'ENGINE_UNAVAILABLE' : 'ENGINE_REQUEST_FAILED',
      body.message ?? response.statusText,
      response.status,
      body,
    );
  }
  return response.status === 204 ? undefined : response.json();
}
export const definitionPath = (config: {
  processDefinitionId?: string;
  processDefinitionKey?: string;
  tenantId?: string;
}) => {
  if (config.processDefinitionId)
    return `/process-definition/${encodeURIComponent(config.processDefinitionId)}`;
  if (config.processDefinitionKey)
    return `/process-definition/key/${encodeURIComponent(config.processDefinitionKey)}${config.tenantId ? `/tenant-id/${encodeURIComponent(config.tenantId)}` : ''}`;
  throw new WorkflowError('INVALID_WORKFLOW_CONFIG', 'Name a process definition or instance.');
};
export async function checkFormState(client: RestClient, config: CamundaFormConfig) {
  if (isTaskIdConfig(config)) {
    const task = await engineJson(
      client,
      `${config.url}/task/${encodeURIComponent(config.taskId)}`,
    );
    if (task.suspended)
      throw new WorkflowError(
        'TASK_SUSPENDED',
        'This task is suspended. Refresh after it is reactivated.',
      );
  } else {
    const definition = await engineJson(client, config.url + definitionPath(config));
    if (definition.suspended)
      throw new WorkflowError(
        'PROCESS_DEFINITION_SUSPENDED',
        'This process definition is suspended. Refresh after it is reactivated.',
      );
  }
}
export function describeError(error: unknown) {
  const outcome = error instanceof MutationError ? error.outcome : undefined;
  if (error instanceof MutationError) error = error.cause;
  const cause = error instanceof AppException ? error.cause : error;
  const status =
    cause instanceof ResponseException
      ? cause.code
      : cause instanceof WorkflowError
        ? cause.status
        : undefined;
  const data: any =
    error instanceof AppException
      ? error.data
      : error instanceof WorkflowError
        ? error.data
        : undefined;
  const code =
    error instanceof WorkflowError
      ? error.code
      : error instanceof AppException
        ? error.code
        : 'NETWORK_ERROR';
  const kind = code.endsWith('_SUSPENDED')
    ? 'suspended'
    : status === 401
      ? 'unauthenticated'
      : status === 403
        ? 'forbidden'
        : status === 503
          ? 'unavailable'
          : status === 400 && Array.isArray(data?.validationErrors)
            ? 'validation'
            : status && status >= 500
              ? 'server'
              : status && status >= 400
                ? 'invalid'
                : cause instanceof TypeError
                  ? 'network'
                  : 'unknown';
  return {
    outcome,
    code,
    kind,
    message: error instanceof Error ? error.message : String(error),
    status,
    validationErrors: data?.validationErrors ?? [],
  };
}
