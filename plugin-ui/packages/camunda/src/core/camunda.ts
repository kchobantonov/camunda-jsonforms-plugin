import { AppErrorCode, AppException } from './errors';
import { RestClient } from './rest';
import {
  type ProcessDefinition,
  type Resource,
  ResponseException,
  type Task,
  type TaskForm,
  type VariableValue,
} from './types';

const fetchResponse = async (
  client: RestClient,
  url: string,
  errorCode: AppErrorCode,
  checkStatus = true,
): Promise<Response> => {
  const response = await client.fetch(url).catch((e) => {
    throw new AppException(errorCode, e);
  });
  if (checkStatus && !response.ok) {
    throw new AppException(errorCode, new ResponseException(response));
  }
  return response;
};

const fetchJson = async <T>(
  client: RestClient,
  url: string,
  resourceErrorCode: AppErrorCode,
  jsonErrorCode: AppErrorCode,
  checkStatus = true,
): Promise<T> => {
  const response = await fetchResponse(client, url, resourceErrorCode, checkStatus);
  return response.json().catch((e) => {
    throw new AppException(jsonErrorCode, e);
  });
};

export const getTaskFormVariables = async (
  client: RestClient,
  url: string,
  taskId: string,
  variableNames: string[],
): Promise<Record<string, VariableValue>> => {
  return fetchJson(
    client,
    `${url}/task/${encodeURIComponent(
      taskId,
    )}/form-variables?deserializeValues=false&variableNames=${encodeURIComponent(
      variableNames.join(','),
    )}`,
    AppErrorCode.RETRIEVE_TASK_FORM_VARIABLES,
    AppErrorCode.INVALID_TASK_FORM_VARIABLES_RESPONSE,
    false,
  );
};

export const getProcessDefinitionFormVariablesById = async (
  client: RestClient,
  url: string,
  processDefinitionId: string,
  variableNames: string[],
): Promise<Record<string, VariableValue>> => {
  return fetchJson(
    client,
    `${url}/process-definition/${encodeURIComponent(
      processDefinitionId,
    )}/form-variables?deserializeValues=false&variableNames=${encodeURIComponent(
      variableNames.join(','),
    )}`,
    AppErrorCode.RETRIEVE_PROCESS_DEFINITION_FORM_VARIABLES,
    AppErrorCode.INVALID_PROCESS_DEFINITION_FORM_VARIABLES_RESPONSE,
    false,
  );
};

export const getProcessDefinitionFormVariablesByKey = async (
  client: RestClient,
  url: string,
  processDefinitionKey: string,
  variableNames: string[],
  tenantId?: string,
): Promise<Record<string, VariableValue>> => {
  const fetchUrl =
    tenantId && tenantId.length > 0
      ? `${url}/process-definition/key/${encodeURIComponent(
          processDefinitionKey,
        )}/tenant-id/${encodeURIComponent(
          tenantId,
        )}/form-variables?deserializeValues=false&variableNames=${encodeURIComponent(
          variableNames.join(','),
        )}`
      : `${url}/process-definition/key/${encodeURIComponent(
          processDefinitionKey,
        )}/form-variables?deserializeValues=false&variableNames=${encodeURIComponent(
          variableNames.join(','),
        )}`;
  return fetchJson(
    client,
    fetchUrl,
    AppErrorCode.RETRIEVE_PROCESS_DEFINITION_FORM_VARIABLES,
    AppErrorCode.INVALID_PROCESS_DEFINITION_FORM_VARIABLES_RESPONSE,
    false,
  );
};

export const getDeploymentResources = async (
  client: RestClient,
  url: string,
  deploymentId: string,
): Promise<Resource[]> => {
  return fetchJson(
    client,
    `${url}/deployment/${encodeURIComponent(deploymentId)}/resources`,
    AppErrorCode.RETRIEVE_DEPLOYMENT_RESOURCES,
    AppErrorCode.INVALID_DEPLOYMENT_RESOURCES_RESPONSE,
  );
};

export const getDeploymentResourceJsonData = async (
  client: RestClient,
  url: string,
  deploymentId: string,
  resourceId: string,
  resourceErrorCode: AppErrorCode,
  jsonErrorCode: AppErrorCode,
): Promise<Record<string, any>> => {
  return fetchJson(
    client,
    `${url}/deployment/${encodeURIComponent(
      deploymentId,
    )}/resources/${encodeURIComponent(resourceId)}/data`,
    resourceErrorCode,
    jsonErrorCode,
  );
};

export const getDeploymentResourceTextData = async (
  client: RestClient,
  url: string,
  deploymentId: string,
  resourceId: string,
  resourceErrorCode: AppErrorCode,
  jsonErrorCode: AppErrorCode,
): Promise<string> => {
  const response = await fetchResponse(
    client,
    `${url}/deployment/${encodeURIComponent(
      deploymentId,
    )}/resources/${encodeURIComponent(resourceId)}/data`,
    resourceErrorCode,
  );
  return response.text().catch((e) => {
    throw new AppException(jsonErrorCode, e);
  });
};

export const getTask = async (client: RestClient, url: string, taskId: string): Promise<Task> => {
  return fetchJson(
    client,
    `${url}/task/${encodeURIComponent(taskId)}`,
    AppErrorCode.RETRIEVE_TASK,
    AppErrorCode.INVALID_TASK_RESPONSE,
  );
};

export const getTaskForm = async (
  client: RestClient,
  url: string,
  taskId: string,
): Promise<TaskForm> => {
  return fetchJson(
    client,
    `${url}/task/${encodeURIComponent(taskId)}/form`,
    AppErrorCode.RETRIEVE_TASK_FORM,
    AppErrorCode.INVALID_TASK_FORM_RESPONSE,
  );
};

export const getProcessDefinition = async (
  client: RestClient,
  url: string,
  processDefinitionId: string,
): Promise<ProcessDefinition> => {
  return fetchJson(
    client,
    `${url}/process-definition/${encodeURIComponent(processDefinitionId)}`,
    AppErrorCode.RETRIEVE_PROCESS_DEFINITION,
    AppErrorCode.INVALID_PROCESS_DEFINITION_RESPONSE,
  );
};

export const getProcessDefinitionByKey = async (
  client: RestClient,
  url: string,
  processDefinitionKey: string,
  tenantId?: string,
): Promise<ProcessDefinition> => {
  const fetchUrl = tenantId
    ? `${url}/process-definition/key/${encodeURIComponent(
        processDefinitionKey,
      )}/tenant-id/${encodeURIComponent(tenantId)}`
    : `${url}/process-definition/key/${encodeURIComponent(processDefinitionKey)}`;
  return fetchJson(
    client,
    fetchUrl,
    AppErrorCode.RETRIEVE_PROCESS_DEFINITION,
    AppErrorCode.INVALID_PROCESS_DEFINITION_RESPONSE,
  );
};

export const getProcessDefinitionStartFormById = async (
  client: RestClient,
  url: string,
  processDefinitionId: string,
): Promise<TaskForm> => {
  return fetchJson(
    client,
    `${url}/process-definition/${encodeURIComponent(processDefinitionId)}/startForm`,
    AppErrorCode.RETRIEVE_PROCESS_DEFINITION_START_FORM,
    AppErrorCode.INVALID_PROCESS_DEFINITION_START_FORM_RESPONSE,
  );
};

export const getProcessDefinitionStartFormByKey = async (
  client: RestClient,
  url: string,
  processDefinitionKey: string,
  tenantId?: string,
): Promise<TaskForm> => {
  const fetchUrl =
    tenantId && tenantId.length > 0
      ? `${url}/process-definition/key/${encodeURIComponent(
          processDefinitionKey,
        )}/tenant-id/${encodeURIComponent(tenantId)}/startForm`
      : `${url}/process-definition/key/${encodeURIComponent(processDefinitionKey)}/startForm`;

  return fetchJson(
    client,
    fetchUrl,
    AppErrorCode.RETRIEVE_PROCESS_DEFINITION_START_FORM,
    AppErrorCode.INVALID_PROCESS_DEFINITION_START_FORM_RESPONSE,
  );
};

export const getTaskDeployedForm = async (
  client: RestClient,
  url: string,
  taskId: string,
): Promise<Record<string, any>> => {
  return fetchJson(
    client,
    `${url}/task/${encodeURIComponent(taskId)}/deployed-form`,
    AppErrorCode.RETRIEVE_TASK_DEPLOYED_FORM,
    AppErrorCode.INVALID_TASK_DEPLOYED_FORM_RESPONSE,
  );
};

export const getProcessDefinitionDeployedStartFormById = async (
  client: RestClient,
  url: string,
  processDefinitionId: string,
): Promise<Record<string, any>> => {
  return fetchJson(
    client,
    `${url}/process-definition/${encodeURIComponent(processDefinitionId)}/deployed-start-form`,
    AppErrorCode.RETRIEVE_PROCESS_DEFINITION_DEPLOYED_START_FORM,
    AppErrorCode.INVALID_PROCESS_DEFINITION_DEPLOYED_START_FORM_RESPONSE,
  );
};

export const getProcessDefinitionDeployedStartFormByKey = async (
  client: RestClient,
  url: string,
  processDefinitionKey: string,
  tenantId?: string,
): Promise<Record<string, any>> => {
  const fetchUrl = tenantId
    ? `${url}/process-definition/key/${encodeURIComponent(
        processDefinitionKey,
      )}/tenant-id/${encodeURIComponent(tenantId)}/deployed-start-form`
    : `${url}/process-definition/key/${encodeURIComponent(
        processDefinitionKey,
      )}/deployed-start-form`;

  return fetchJson(
    client,
    fetchUrl,
    AppErrorCode.RETRIEVE_PROCESS_DEFINITION_DEPLOYED_START_FORM,
    AppErrorCode.INVALID_PROCESS_DEFINITION_DEPLOYED_START_FORM_RESPONSE,
  );
};
