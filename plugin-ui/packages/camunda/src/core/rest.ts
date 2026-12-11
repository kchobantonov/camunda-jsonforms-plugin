import { ResponseException, type Emitter } from './types';

export interface FetchInterceptorResponse extends Response {
  request: Request;
}
export type RequestInput = [RequestInfo | URL, RequestInit?];
export interface FetchInterceptor {
  request?(input: RequestInfo | URL, init?: RequestInit): RequestInput | Promise<RequestInput>;
  response?(response: Response): Response | Promise<Response>;
  responseError?(error: any): any;
}
/** Evidence retained before host interceptors transform a mutation response. */
export interface WriteProgress {
  sent?: boolean;
  answer?: Response;
  received?: Response;
}
export type WriteOutcome = 'not-submitted' | 'rejected' | 'unknown';
export function writeOutcome(progress: WriteProgress): WriteOutcome {
  if (!progress.sent) return 'not-submitted';
  const answer = progress.answer;
  return answer &&
    answer === progress.received &&
    !answer.redirected &&
    answer.status >= 400 &&
    answer.status < 500
    ? 'rejected'
    : 'unknown';
}
export class MutationError extends Error {
  constructor(
    readonly cause: unknown,
    readonly outcome: WriteOutcome,
  ) {
    super(cause instanceof Error ? cause.message : String(cause));
  }
}
export class RestClient {
  constructor(
    readonly interceptors: FetchInterceptor[] = [],
    readonly options: {
      locale?: string;
      signal?: AbortSignal;
      emit?: Emitter;
      phase?: 'load' | 'submit';
    } = {},
  ) {}
  private async notifyError(initial: unknown) {
    let error = initial;
    for (const interceptor of [...this.interceptors].reverse()) {
      if (interceptor.responseError) {
        const result = await interceptor.responseError(error);
        if (result !== undefined) error = result;
        if (error instanceof Response) break;
      }
    }
    return error;
  }
  async fetch(
    input: RequestInfo | URL,
    init: RequestInit = {},
    progress?: WriteProgress,
  ): Promise<Response> {
    const headers = new Headers(input instanceof Request ? input.headers : undefined);
    headers.set('Accept-Language', this.options.locale ?? 'en');
    new Headers(init.headers).forEach((value, key) => headers.set(key, value));
    let args: RequestInput = [
      input,
      { ...init, headers, signal: init.signal ?? this.options.signal },
    ];
    for (const interceptor of this.interceptors)
      if (interceptor.request) args = await interceptor.request(...args);
    this.options.emit?.(`${this.options.phase ?? 'load'}-request`, ...args);
    let response: Response;
    try {
      if (progress) progress.sent = true;
      response = await fetch(args[0] instanceof URL ? args[0].toString() : args[0], args[1]);
      if (progress) progress.answer = response;
      for (const interceptor of [...this.interceptors].reverse())
        if (interceptor.response) response = await interceptor.response(response);
    } catch (initial) {
      const recovery = await this.notifyError(initial);
      if (!(recovery instanceof Response)) throw recovery;
      response = recovery;
    }
    if (!response.ok) {
      // Notify auth/error hooks without consuming the body the form API parses.
      const recovery = await this.notifyError(new ResponseException(response.clone()));
      if (recovery instanceof Response) response = recovery;
    }
    if (progress) progress.received = response;
    this.options.emit?.(`${this.options.phase ?? 'load'}-response`, response.clone());
    return response;
  }
}
export class LoadEmitter implements FetchInterceptor {
  constructor(private emit: Emitter) {}
  request = (input: RequestInfo | URL, init?: RequestInit): RequestInput => {
    this.emit('load-request', input, init);
    return [input, init];
  };
  response = (response: Response) => {
    this.emit('load-response', response.clone());
    return response;
  };
}
export class SubmitEmitter implements FetchInterceptor {
  constructor(private emit: Emitter) {}
  request = (input: RequestInfo | URL, init?: RequestInit): RequestInput => {
    this.emit('submit-request', input, init);
    return [input, init];
  };
  response = (response: Response) => {
    this.emit('submit-response', response.clone());
    return response;
  };
}
