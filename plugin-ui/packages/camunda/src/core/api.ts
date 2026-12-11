import { redactWriteOnly } from './schema';
import type { WriteProgress } from './rest';
import { isFormDefinition, resolveFormDefinition } from './resources';
import { resolveUserChoices } from './lookups';
import type {
  JsonFormsUISchemaRegistryEntry,
  JsonSchema,
  JsonSchema7,
  UISchemaElement,
} from '@jsonforms/core';
import forOwn from 'lodash/forOwn';
import {
  getDeploymentResourceJsonData,
  getDeploymentResources,
  getDeploymentResourceTextData,
  getProcessDefinition,
  getProcessDefinitionByKey,
  getProcessDefinitionDeployedStartFormById,
  getProcessDefinitionDeployedStartFormByKey,
  getProcessDefinitionFormVariablesById,
  getProcessDefinitionFormVariablesByKey,
  getProcessDefinitionStartFormById,
  getProcessDefinitionStartFormByKey,
  getTask,
  getTaskDeployedForm,
  getTaskForm,
  getTaskFormVariables,
} from './camunda';
import { AppErrorCode, AppException } from './errors';
import { RestClient } from './rest';
import {
  type Action,
  type CamundaFormConfig,
  type CamundaFormContext,
  CAMUNDA_FORM_KEY_QUERY_PARAM_DEPLOYMENT,
  CAMUNDA_FORM_KEY_QUERY_PARAM_PATH,
  isProcessDefinitionIdConfig,
  isProcessDefinitionKeyConfig,
  isTaskIdConfig,
  RESOURCE_I18N_SUFFIX,
  RESOURCE_SCHEMA_SUFFIX,
  RESOURCE_UISCHEMA_SUFFIX,
  ResponseException,
  type TaskForm,
  type VariableValue,
  RESOURCE_UISCHEMAS_SUFFIX,
  RESOURCE_UIDATA_SUFFIX,
} from './types';
const parseAndTransformUISchemaRegistryEntries = (text: string) => JSON.parse(text);

import {
  attachCamundaVariable,
  decodeCamundaVariable,
  resolveVariableDescriptor,
  encodeButtonVariables,
} from './variables';

export const getParameterByName = (name: string, url: string | undefined): string | null => {
  if (!url) return null;

  const parts = url.split('?');
  if (parts.length > 1) {
    const params = new URLSearchParams('?' + parts[1]);

    return params.get(name);
  }

  return null;
};

export class CamundaFormApi {
  private toCamudaPath(action: Action) {
    switch (action) {
      case 'camunda:submit':
        return 'submit-form';
      case 'camunda:submit-without-data':
        return 'submit-form';
      case 'camunda:complete':
        return 'complete';
      case 'camunda:complete-without-data':
        return 'complete';
      case 'camunda:resolve':
        return 'resolve';
      case 'camunda:resolve-without-data':
        return 'resolve';
      case 'camunda:error':
      case 'camunda:error-without-data':
        return 'bpmnError';
      case 'camunda:escalation':
      case 'camunda:escalation-without-data':
        return 'bpmnEscalation';
    }
  }

  async submitForm(
    client: RestClient,
    schema: JsonSchema,
    data: Record<string, any>,
    context: CamundaFormContext,
    action: Action,
    payload?: Record<string, any>,
    progress: WriteProgress = {},
  ) {
    if (!payload) {
      payload = {};
    }

    payload = {
      ...payload,
      variables: encodeButtonVariables(schema, payload.variables ?? {}),
    };

    const includeDataVariables = !action.endsWith('-without-data');

    if (includeDataVariables) {
      const dataVariables = {};
      if (schema && schema.properties) {
        forOwn(schema.properties, function (_value: any, key: string) {
          if (Object.prototype.hasOwnProperty.call(data, key)) {
            attachCamundaVariable(
              dataVariables,
              key,
              schema.properties![key],
              data[key] === undefined ? null : data[key],
            );
          } else if (isTaskIdConfig(context.camundaFormConfig) && context.data?.[key] != null) {
            attachCamundaVariable(dataVariables, key, schema.properties![key], null);
          }
        });
      }

      // the variables from button have presedence
      payload.variables = payload.variables
        ? {
            ...dataVariables,
            ...payload.variables,
          }
        : dataVariables;
    }

    const url = this.submitFormUrl(context, action);

    const headers = {
      Accept: 'application/json',
      'Content-Type': 'application/json',
    };

    const response = await client.fetch(
      url,
      {
        body: JSON.stringify(payload),
        headers,
        method: 'post',
      },
      progress,
    );

    if (progress.sent && progress.answer !== response)
      throw new Error('The submission response was replaced; verify its outcome before retrying.');
    if (response.redirected)
      throw new Error('The submission was redirected; verify its outcome before retrying.');
    if (!response.ok) {
      let errorMessage = response.statusText;
      let errorAsJson: any = undefined;
      try {
        errorAsJson = await response.json();
        if (errorAsJson.message) {
          errorMessage = errorAsJson.message;
        }
      } catch {
        // ignore
      }
      throw new AppException(
        AppErrorCode.SUBMIT_FORM,
        new ResponseException(response),
        {
          message: errorMessage,
        },
        errorAsJson,
      );
    }
    return response;
  }

  submitFormUrl(context: CamundaFormContext, action: Action): string {
    if (isTaskIdConfig(context.camundaFormConfig)) {
      return `${context.camundaFormConfig.url}/task/${encodeURIComponent(
        context.camundaFormConfig.taskId,
      )}/${encodeURIComponent(this.toCamudaPath(action))}`;
    }

    if (isProcessDefinitionIdConfig(context.camundaFormConfig)) {
      const actionPath = this.toCamudaPath(action);
      if (actionPath !== 'submit-form') {
        throw new AppException(AppErrorCode.UNSUPPORTED_ACTION, undefined, {
          action: action,
        });
      }
      return `${context.camundaFormConfig.url}/process-definition/${encodeURIComponent(
        context.camundaFormConfig.processDefinitionId,
      )}/${encodeURIComponent(actionPath)}`;
    }

    if (isProcessDefinitionKeyConfig(context.camundaFormConfig)) {
      const actionPath = this.toCamudaPath(action);
      if (actionPath !== 'submit-form') {
        throw new AppException(AppErrorCode.UNSUPPORTED_ACTION, undefined, {
          action: action,
        });
      }
      if (context.camundaFormConfig.tenantId) {
        return `${context.camundaFormConfig.url}/process-definition/key/${encodeURIComponent(
          context.camundaFormConfig.processDefinitionKey,
        )}/tenant-id/${encodeURIComponent(
          context.camundaFormConfig.tenantId,
        )}/${encodeURIComponent(actionPath)}`;
      }

      return `${context.camundaFormConfig.url}/process-definition/key/${encodeURIComponent(
        context.camundaFormConfig.processDefinitionKey,
      )}/${encodeURIComponent(actionPath)}`;
    }

    throw new AppException(AppErrorCode.INVALID_CAMUNDA_FORM_CONFIG);
  }

  async loadForm(
    client: RestClient,
    camundaFormConfig: CamundaFormConfig,
  ): Promise<CamundaFormContext> {
    const result: Partial<CamundaFormContext> = {
      camundaFormConfig: camundaFormConfig,
    };

    if (isTaskIdConfig(camundaFormConfig)) {
      const taskForm = await getTaskForm(client, camundaFormConfig.url, camundaFormConfig.taskId);
      if (!taskForm.key) {
        throw new AppException(AppErrorCode.INVALID_TASK_FORM_RESPONSE);
      }
      result.taskForm = taskForm;
    } else {
      if (isProcessDefinitionIdConfig(camundaFormConfig)) {
        const taskForm = await getProcessDefinitionStartFormById(
          client,
          camundaFormConfig.url,
          camundaFormConfig.processDefinitionId,
        );
        if (!taskForm.key) {
          throw new AppException(AppErrorCode.INVALID_TASK_FORM_RESPONSE);
        }
        result.taskForm = taskForm;
      } else if (isProcessDefinitionKeyConfig(camundaFormConfig)) {
        const taskForm = await getProcessDefinitionStartFormByKey(
          client,
          camundaFormConfig.url,
          camundaFormConfig.processDefinitionKey,
          camundaFormConfig.tenantId,
        );
        if (!taskForm.key) {
          throw new AppException(AppErrorCode.INVALID_TASK_FORM_RESPONSE);
        }
        result.taskForm = taskForm;
      } else {
        throw new AppException(AppErrorCode.INVALID_CAMUNDA_FORM_CONFIG);
      }
    }

    const {
      schema: loadedSchema,
      schemaUrl,
      uischema,
      i18n,
      uischemas,
      uidata,
      config,
      data: initialData,
    } = await this.loadResources(client, result.taskForm, camundaFormConfig);
    const schema = await resolveUserChoices(client, camundaFormConfig.url, loadedSchema, uischema);
    if (i18n) {
      result.translations = i18n;
    }

    forOwn(schema?.properties, (property) => resolveVariableDescriptor(property));

    const data: any = {};
    for (const [name, value] of Object.entries(initialData ?? {})) {
      if (schema?.properties?.[name] && !(schema.properties[name] as JsonSchema7).writeOnly)
        data[name] = value;
    }

    const variableNames: string[] = [];

    if (schema && schema.properties) {
      forOwn(schema.properties, function (_value: any, key: string) {
        if ((schema.properties![key] as JsonSchema7).writeOnly !== true) {
          variableNames.push(key);
        }
      });
    }

    if (isTaskIdConfig(camundaFormConfig)) {
      const variableObject = await getTaskFormVariables(
        client,
        camundaFormConfig.url,
        camundaFormConfig.taskId,
        variableNames,
      );

      result.variables = variableObject;
    } else if (isProcessDefinitionIdConfig(camundaFormConfig)) {
      const variableObject = await getProcessDefinitionFormVariablesById(
        client,
        camundaFormConfig.url,
        camundaFormConfig.processDefinitionId,
        variableNames,
      );
      result.variables = variableObject;
    } else if (isProcessDefinitionKeyConfig(camundaFormConfig)) {
      const variableObject = await getProcessDefinitionFormVariablesByKey(
        client,
        camundaFormConfig.url,
        camundaFormConfig.processDefinitionKey,
        variableNames,
        camundaFormConfig.tenantId,
      );
      result.variables = variableObject;
    }

    forOwn(result.variables, function (value: VariableValue, key: string) {
      const property = schema?.properties?.[key];
      if (!property || (property as JsonSchema7).writeOnly) return;
      const decoded = decodeCamundaVariable(value, property, schema);
      if (decoded !== undefined) data[key] = decoded;
      else delete data[key];
    });

    const safeData = redactWriteOnly(data, schema) ?? {};
    const safeVariables: Record<string, VariableValue> = {};
    for (const [name, original] of Object.entries(result.variables ?? {})) {
      const property = schema?.properties?.[name];
      if (!property) continue;
      const raw = decodeCamundaVariable(original, property, schema);
      const safe = redactWriteOnly(raw ?? null, property, schema);
      if (safe === undefined || (raw !== undefined && !Object.hasOwn(safeData, name))) continue;
      safeVariables[name] =
        raw !== undefined && ['Json', 'Object'].includes(original.type)
          ? {
              ...original,
              value:
                typeof original.value === 'string'
                  ? JSON.stringify(safeData[name])
                  : safeData[name],
            }
          : original;
    }
    result.variables = safeVariables;
    result.config = config;
    result.schema = schema;
    result.schemaUrl = schemaUrl;
    result.uischema = uischema;
    result.data = safeData;
    result.uischemas = uischemas;
    result.uidata = uidata ?? {};

    return result as CamundaFormContext;
  }

  private async loadResources(
    client: RestClient,
    taskForm: TaskForm,
    camundaFormConfig: CamundaFormConfig,
  ) {
    const deploymentLocation = getParameterByName(
      CAMUNDA_FORM_KEY_QUERY_PARAM_DEPLOYMENT,
      taskForm.key,
    );
    const pathLocation = getParameterByName(CAMUNDA_FORM_KEY_QUERY_PARAM_PATH, taskForm.key);

    if (pathLocation && deploymentLocation)
      throw new Error('A form key must select path or deployment, not both');
    const resourceLocation = pathLocation ?? deploymentLocation;
    if (resourceLocation) {
      try {
        return await this.loadResourcesFromDeployedForm(
          client,
          resourceLocation,
          camundaFormConfig,
        );
      } catch (error) {
        if (client.options?.signal?.aborted || isFormDefinition(resourceLocation)) throw error;
        const status =
          (error as AppException).cause instanceof ResponseException
            ? ((error as AppException).cause as ResponseException).code
            : undefined;
        if (![404, 405, 501, 502, 503, 504].includes(status ?? 0)) throw error;
      }
    }
    if (pathLocation) {
      if (!this.validPathLocation(pathLocation)) {
        throw new AppException(AppErrorCode.INVALID_CAMUNDA_FORM_KEY_PATH_PARAM, undefined, {
          formKey: taskForm.key,
          CAMUNDA_FORM_KEY_QUERY_PARAM_PATH: pathLocation,
        });
      }
      // path should already start with /
      const contextPath =
        taskForm.contextPath && taskForm.contextPath !== '/' ? taskForm.contextPath : '';

      let resourcePath = contextPath + pathLocation;
      try {
        resourcePath = new URL(resourcePath, camundaFormConfig.url).toString();
      } catch {
        // ignore if the camundaFormConfig.url is relative URL
      }
      return this.loadResourcesFromPath(client, resourcePath);
    } else if (deploymentLocation) {
      if (!this.validDeploymentLocation(deploymentLocation)) {
        throw new AppException(AppErrorCode.INVALID_CAMUNDA_FORM_KEY_DEPLOYMENT_PARAM, undefined, {
          formKey: taskForm.key,
          CAMUNDA_FORM_KEY_QUERY_PARAM_DEPLOYMENT: deploymentLocation,
        });
      }

      // load the resources by looking into the deployed resources
      const deploymentId = await this.getDeploymentId(client, camundaFormConfig);
      return this.loadResourcesFromDeployment(
        client,
        deploymentLocation,
        deploymentId,
        camundaFormConfig,
      );
    } else {
      throw new AppException(AppErrorCode.INVALID_CAMUNDA_FORM_KEY, undefined, {
        formKey: taskForm.key,
      });
    }
  }

  private validDeploymentLocation(location?: string | null) {
    return location !== undefined && location !== null && location.trim().length > 0;
  }

  private validPathLocation(location?: string | null) {
    return (
      location !== undefined &&
      location !== null &&
      location.startsWith('/') &&
      location.trim().length > 1
    );
  }

  private async getDeploymentId(client: RestClient, camundaFormConfig: CamundaFormConfig) {
    // last check directly for resources
    let deploymentId: string | undefined = undefined;
    if (isTaskIdConfig(camundaFormConfig)) {
      const task = await getTask(client, camundaFormConfig.url, camundaFormConfig.taskId);
      if (!task.processDefinitionId) {
        throw new AppException(AppErrorCode.INVALID_TASK_RESPONSE);
      }
      const processDefinition = await getProcessDefinition(
        client,
        camundaFormConfig.url,
        task.processDefinitionId,
      );
      if (!processDefinition.deploymentId) {
        throw new AppException(AppErrorCode.INVALID_PROCESS_DEFINITION_RESPONSE);
      }
      deploymentId = processDefinition.deploymentId;
    } else if (isProcessDefinitionIdConfig(camundaFormConfig)) {
      const processDefinition = await getProcessDefinition(
        client,
        camundaFormConfig.url,
        camundaFormConfig.processDefinitionId,
      );
      if (!processDefinition.deploymentId) {
        throw new AppException(AppErrorCode.INVALID_PROCESS_DEFINITION_RESPONSE);
      }
      deploymentId = processDefinition.deploymentId;
    } else if (isProcessDefinitionKeyConfig(camundaFormConfig)) {
      const processDefinition = await getProcessDefinitionByKey(
        client,
        camundaFormConfig.url,
        camundaFormConfig.processDefinitionKey,
        camundaFormConfig.tenantId,
      );
      if (!processDefinition.deploymentId) {
        throw new AppException(AppErrorCode.INVALID_PROCESS_DEFINITION_RESPONSE);
      }
      deploymentId = processDefinition.deploymentId;
    } else {
      throw new AppException(AppErrorCode.INVALID_CAMUNDA_FORM_CONFIG);
    }

    return deploymentId;
  }

  private async loadResourcesFromDeployedForm(
    client: RestClient,
    deploymentLocation: string,
    camundaFormConfig: CamundaFormConfig,
  ) {
    let resources: Record<string, any> | undefined = undefined;
    if (isTaskIdConfig(camundaFormConfig)) {
      resources = await getTaskDeployedForm(
        client,
        camundaFormConfig.url,
        camundaFormConfig.taskId,
      );
    } else if (isProcessDefinitionIdConfig(camundaFormConfig)) {
      resources = await getProcessDefinitionDeployedStartFormById(
        client,
        camundaFormConfig.url,
        camundaFormConfig.processDefinitionId,
      );
    } else if (isProcessDefinitionKeyConfig(camundaFormConfig)) {
      resources = await getProcessDefinitionDeployedStartFormByKey(
        client,
        camundaFormConfig.url,
        camundaFormConfig.processDefinitionKey,
        camundaFormConfig.tenantId,
      );
    } else {
      throw new AppException(AppErrorCode.INVALID_CAMUNDA_FORM_CONFIG);
    }

    if (isFormDefinition(deploymentLocation)) {
      return {
        ...(await resolveFormDefinition(deploymentLocation, resources, async () => {
          throw new Error('Server returned an unresolved form definition');
        })),
        schemaUrl: `${camundaFormConfig.url}/${encodeURIComponent(deploymentLocation)}`,
      };
    }
    const schema = resources[`${deploymentLocation + RESOURCE_SCHEMA_SUFFIX}`];
    const uischema = resources[`${deploymentLocation + RESOURCE_UISCHEMA_SUFFIX}`];
    const i18n = resources[`${deploymentLocation + RESOURCE_I18N_SUFFIX}`];
    const uischemas = resources[`${deploymentLocation + RESOURCE_UISCHEMAS_SUFFIX}`];
    const uidata = resources[`${deploymentLocation + RESOURCE_UIDATA_SUFFIX}`];

    const schemaUrl = `${camundaFormConfig.url}/${encodeURIComponent(
      deploymentLocation + RESOURCE_SCHEMA_SUFFIX,
    )}`;

    if (!schema) {
      throw new AppException(AppErrorCode.MISSING_JSONFORMS_SCHEMA);
    }
    if (!uischema) {
      throw new AppException(AppErrorCode.MISSING_JSONFORMS_UISCHEMA);
    }

    return {
      schema,
      schemaUrl,
      uischema,
      i18n,
      uischemas,
      uidata,
      config: undefined,
      data: undefined,
    };
  }

  private async loadResourcesFromPath(client: RestClient, pathLocation: string) {
    const schemaUrl = `${pathLocation}${RESOURCE_SCHEMA_SUFFIX}`;
    const schemaResponse = await client.fetch(schemaUrl).catch((e) => {
      throw new AppException(AppErrorCode.RETRIEVE_JSONFORMS_SCHEMA, e);
    });
    if (!schemaResponse.ok) {
      throw new AppException(
        AppErrorCode.RETRIEVE_JSONFORMS_SCHEMA,
        new ResponseException(schemaResponse),
      );
    }
    const schema = (await schemaResponse.json().catch((e) => {
      throw new AppException(AppErrorCode.INVALID_JSONFORMS_SCHEMA, e);
    })) as JsonSchema;

    let uischema: UISchemaElement | null = null;
    let i18n: Record<string, any> | null = null;
    let uischemas: JsonFormsUISchemaRegistryEntry[] | null = null;
    let uidata: Record<string, any> | null = null;

    const uischemaResponse = await client
      .fetch(`${pathLocation}${RESOURCE_UISCHEMA_SUFFIX}`)
      .catch((e) => {
        throw new AppException(AppErrorCode.RETRIEVE_JSONFORMS_UISCHEMA, e);
      });
    if (uischemaResponse.ok) {
      uischema = await uischemaResponse.json().catch((e) => {
        throw new AppException(AppErrorCode.INVALID_JSONFORMS_UISCHEMA, e);
      });
    }

    const i18nResponse = await client.fetch(`${pathLocation}${RESOURCE_I18N_SUFFIX}`).catch((e) => {
      throw new AppException(AppErrorCode.RETRIEVE_JSONFORMS_I18N, e);
    });
    if (i18nResponse.ok) {
      i18n = await i18nResponse.json().catch((e) => {
        throw new AppException(AppErrorCode.INVALID_JSONFORMS_I18N, e);
      });
    }

    const uischemasResponse = await client
      .fetch(`${pathLocation}${RESOURCE_UISCHEMAS_SUFFIX}`)
      .catch((e) => {
        throw new AppException(AppErrorCode.RETRIEVE_JSONFORMS_UISCHEMAS, e);
      });
    if (uischemasResponse.ok) {
      const uischemasJsonText = await uischemasResponse.text().catch((e) => {
        throw new AppException(AppErrorCode.INVALID_JSONFORMS_UISCHEMAS, e);
      });
      try {
        uischemas = parseAndTransformUISchemaRegistryEntries(uischemasJsonText);
      } catch (e) {
        throw new AppException(AppErrorCode.INVALID_JSONFORMS_UISCHEMAS, e as Error);
      }
    }

    const uidataResponse = await client
      .fetch(`${pathLocation}${RESOURCE_UIDATA_SUFFIX}`)
      .catch((e) => {
        throw new AppException(AppErrorCode.RETRIEVE_JSONFORMS_UIDATA, e);
      });
    if (uidataResponse.ok) {
      uidata = await uidataResponse.json().catch((e) => {
        throw new AppException(AppErrorCode.INVALID_JSONFORMS_UIDATA, e);
      });
    }

    return {
      schema,
      schemaUrl,
      uischema,
      i18n,
      uischemas,
      uidata,
      config: undefined,
      data: undefined,
    };
  }

  private async loadResourcesFromDeployment(
    client: RestClient,
    deploymentLocation: string,
    deploymentId: string,
    camundaFormConfig: CamundaFormConfig,
  ) {
    const resources = await getDeploymentResources(client, camundaFormConfig.url, deploymentId);

    const formSchemaResource = resources.find(
      (i) => i.name === deploymentLocation + RESOURCE_SCHEMA_SUFFIX,
    );
    const formUiResource = resources.find(
      (i) => i.name === deploymentLocation + RESOURCE_UISCHEMA_SUFFIX,
    );
    const i18nResource = resources.find(
      (i) => i.name === deploymentLocation + RESOURCE_I18N_SUFFIX,
    );
    const uischemasResource = resources.find(
      (i) => i.name === deploymentLocation + RESOURCE_UISCHEMAS_SUFFIX,
    );
    const uidataResource = resources.find(
      (i) => i.name === deploymentLocation + RESOURCE_UIDATA_SUFFIX,
    );

    if (formSchemaResource == null) {
      throw new AppException(AppErrorCode.MISSING_JSONFORMS_SCHEMA);
    }

    if (formUiResource == null) {
      throw new AppException(AppErrorCode.MISSING_JSONFORMS_UISCHEMA);
    }

    const schema = (await getDeploymentResourceJsonData(
      client,
      camundaFormConfig.url,
      deploymentId,
      formSchemaResource.id,
      AppErrorCode.RETRIEVE_JSONFORMS_SCHEMA,
      AppErrorCode.INVALID_JSONFORMS_SCHEMA,
    )) as JsonSchema;

    const schemaUrl = `${camundaFormConfig.url}/deployment/${encodeURIComponent(
      deploymentId,
    )}/resources/${encodeURIComponent(formSchemaResource.id)}/data`;

    const uischema = (await getDeploymentResourceJsonData(
      client,
      camundaFormConfig.url,
      deploymentId,
      formUiResource.id,
      AppErrorCode.RETRIEVE_JSONFORMS_UISCHEMA,

      AppErrorCode.INVALID_JSONFORMS_UISCHEMA,
    )) as UISchemaElement;

    let i18n: Record<string, any> | null = null;
    if (i18nResource) {
      i18n = await getDeploymentResourceJsonData(
        client,
        camundaFormConfig.url,
        deploymentId,
        i18nResource.id,
        AppErrorCode.RETRIEVE_JSONFORMS_I18N,

        AppErrorCode.INVALID_JSONFORMS_I18N,
      );
    }

    let uischemas: JsonFormsUISchemaRegistryEntry[] | null = null;
    if (uischemasResource) {
      const uischemasJsonText = await getDeploymentResourceTextData(
        client,
        camundaFormConfig.url,
        deploymentId,
        uischemasResource.id,
        AppErrorCode.RETRIEVE_JSONFORMS_UISCHEMAS,
        AppErrorCode.INVALID_JSONFORMS_UISCHEMAS,
      );
      try {
        uischemas = parseAndTransformUISchemaRegistryEntries(uischemasJsonText);
      } catch (e) {
        throw new AppException(AppErrorCode.INVALID_JSONFORMS_UISCHEMAS, e as Error);
      }
    }

    let uidata: Record<string, any> | null = null;
    if (uidataResource) {
      uidata = await getDeploymentResourceJsonData(
        client,
        camundaFormConfig.url,
        deploymentId,
        uidataResource.id,
        AppErrorCode.RETRIEVE_JSONFORMS_UIDATA,

        AppErrorCode.INVALID_JSONFORMS_UIDATA,
      );
    }

    return {
      schema,
      schemaUrl,
      uischema,
      i18n,
      uischemas,
      uidata,
      config: undefined,
      data: undefined,
    };
  }
}
