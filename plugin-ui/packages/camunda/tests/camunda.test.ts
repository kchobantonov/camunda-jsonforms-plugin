import { describe, expect, it, vi } from 'vitest';
import {
  getDeploymentResourceJsonData,
  getDeploymentResourceTextData,
  getProcessDefinitionByKey,
  getProcessDefinitionDeployedStartFormByKey,
  getProcessDefinitionFormVariablesByKey,
  getProcessDefinitionStartFormByKey,
} from '../src/core/camunda';
import { AppErrorCode } from '../src/core/errors';
import type { RestClient } from '../src/core/rest';
import { ResponseException } from '../src/core/types';

const cases = [
  {
    name: 'process definition',
    load: (client: RestClient) => getProcessDefinitionByKey(client, '/engine', 'loan/key', 'a b'),
    path: '/engine/process-definition/key/loan%2Fkey/tenant-id/a%20b',
    retrieve: AppErrorCode.RETRIEVE_PROCESS_DEFINITION,
    invalid: AppErrorCode.INVALID_PROCESS_DEFINITION_RESPONSE,
  },
  {
    name: 'start form',
    load: (client: RestClient) =>
      getProcessDefinitionStartFormByKey(client, '/engine', 'loan/key', 'a b'),
    path: '/engine/process-definition/key/loan%2Fkey/tenant-id/a%20b/startForm',
    retrieve: AppErrorCode.RETRIEVE_PROCESS_DEFINITION_START_FORM,
    invalid: AppErrorCode.INVALID_PROCESS_DEFINITION_START_FORM_RESPONSE,
  },
  {
    name: 'deployed start form',
    load: (client: RestClient) =>
      getProcessDefinitionDeployedStartFormByKey(client, '/engine', 'loan/key', 'a b'),
    path: '/engine/process-definition/key/loan%2Fkey/tenant-id/a%20b/deployed-start-form',
    retrieve: AppErrorCode.RETRIEVE_PROCESS_DEFINITION_DEPLOYED_START_FORM,
    invalid: AppErrorCode.INVALID_PROCESS_DEFINITION_DEPLOYED_START_FORM_RESPONSE,
  },
  {
    name: 'deployment JSON',
    load: (client: RestClient) =>
      getDeploymentResourceJsonData(
        client,
        '/engine',
        'deploy/id',
        'schema/id',
        AppErrorCode.RETRIEVE_JSONFORMS_SCHEMA,
        AppErrorCode.INVALID_JSONFORMS_SCHEMA,
      ),
    path: '/engine/deployment/deploy%2Fid/resources/schema%2Fid/data',
    retrieve: AppErrorCode.RETRIEVE_JSONFORMS_SCHEMA,
    invalid: AppErrorCode.INVALID_JSONFORMS_SCHEMA,
  },
];

describe.each(cases)('$name response handling', ({ load, path, retrieve, invalid }) => {
  const clientFor = (fetch: ReturnType<typeof vi.fn>) => ({ fetch }) as unknown as RestClient;

  it('keeps encoded request paths and parses the response', async () => {
    const fetch = vi.fn(async () => Response.json({ id: 'result' }));
    await expect(load(clientFor(fetch))).resolves.toEqual({ id: 'result' });
    expect(fetch).toHaveBeenCalledExactlyOnceWith(path);
  });

  it('keeps the retrieval error and its network cause', async () => {
    const cause = new TypeError('offline');
    const fetch = vi.fn().mockRejectedValue(cause);
    await expect(load(clientFor(fetch))).rejects.toMatchObject({ code: retrieve, cause });
  });

  it('rejects HTTP errors before parsing their body', async () => {
    const response = new Response('not JSON', { status: 403 });
    const fetch = vi.fn().mockResolvedValue(response);
    await expect(load(clientFor(fetch))).rejects.toMatchObject({
      code: retrieve,
      cause: expect.any(ResponseException),
    });
    expect(response.bodyUsed).toBe(false);
  });

  it('keeps the invalid JSON error code', async () => {
    const fetch = vi.fn(async () => new Response('not JSON'));
    await expect(load(clientFor(fetch))).rejects.toMatchObject({
      code: invalid,
      cause: expect.any(SyntaxError),
    });
  });
});

it('preserves form-variable parsing of HTTP error bodies', async () => {
  const fetch = vi.fn(async () => Response.json({ message: 'denied' }, { status: 403 }));
  await expect(
    getProcessDefinitionFormVariablesByKey({ fetch } as unknown as RestClient, '/engine', 'loan', [
      'a,b',
    ]),
  ).resolves.toEqual({ message: 'denied' });
  expect(fetch).toHaveBeenCalledExactlyOnceWith(
    '/engine/process-definition/key/loan/form-variables?deserializeValues=false&variableNames=a%2Cb',
  );
});

it('reads deployment text without JSON parsing', async () => {
  const fetch = vi.fn(async () => new Response('export default {};'));
  await expect(
    getDeploymentResourceTextData(
      { fetch } as unknown as RestClient,
      '/engine',
      'deployment',
      'actions.js',
      AppErrorCode.RETRIEVE_JSONFORMS_SCHEMA,
      AppErrorCode.INVALID_JSONFORMS_SCHEMA,
    ),
  ).resolves.toBe('export default {};');
});
