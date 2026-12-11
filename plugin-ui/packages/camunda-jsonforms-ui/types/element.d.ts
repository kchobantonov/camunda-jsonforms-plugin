export interface ErrorUimodel {
  schema?: Record<string, unknown> | boolean;
  uischema: Record<string, unknown>;
  translations?: Record<string, unknown>;
}
export interface CamundaElementOptions {
  url?: string;
  taskId?: string;
  processDefinitionId?: string;
  processDefinitionKey?: string;
  tenantId?: string;
  processInstanceId?: string;
  taskDefinitionKey?: string;
  startMode?: 'auto' | 'form' | 'direct';
  businessKey?: string;
  variables?: Record<string, unknown>;
  schema?: Record<string, unknown> | boolean;
  uischema?: Record<string, unknown>;
  data?: unknown;
  config?: Record<string, unknown>;
  external?: Record<string, unknown>;
  rendererSettings?: Record<string, unknown>;
  additionalErrors?: Array<{
    keyword: string;
    instancePath: string;
    schemaPath: string;
    params: Record<string, unknown>;
    message?: string;
  }>;
  uischemas?: Array<Record<string, unknown>>;
  translations?: Record<string, unknown>;
  dark?: boolean;
  locale?: string;
  mode?: 'light' | 'dark' | 'system';
  theme?: string;
  designSystem?: Record<string, unknown>;
  customStyle?: string;
  nonce?: string;
  readonly?: boolean;
  rtl?: boolean;
  validationMode?: 'ValidateAndShow' | 'ValidateAndHide' | 'NoValidation';
  errorUimodel?: ErrorUimodel;
  errorDisplay?: 'inline' | 'none';
  errorPlacement?: 'top' | 'bottom';
  taskSelection?: 'choose' | 'first';
  taskWaitTimeout?: number;
  locationParam?: string;
  restartOnComplete?: boolean;
  interceptors?: Array<{
    request?(
      input: RequestInfo | URL,
      init?: RequestInit,
    ): [RequestInfo | URL, RequestInit?] | Promise<[RequestInfo | URL, RequestInit?]>;
    response?(response: Response): Response | Promise<Response>;
    responseError?(error: unknown): unknown;
  }>;
}
export type CamundaElement = HTMLElement &
  CamundaElementOptions & {
    translateHost(key: string, params?: Record<string, unknown>): string;
    refresh(): Promise<void>;
    reload(): Promise<void>;
    restart(): Promise<void>;
    reconcileInstance(id: string): Promise<void>;
  };
