import createClient, { type Middleware } from "openapi-fetch";
import type { components, paths } from "./schema";

/**
 * Typed API client (FRONTEND_ARCHITECTURE.md §8). Every request carries the client header required
 * by the backend's CSRF defence and a correlation ID; error responses become {@link ApiError}.
 */

/** Backend origin; inlined at build time (Next.js NEXT_PUBLIC_*). Paths already include /api/v1. */
export const API_ORIGIN = process.env.NEXT_PUBLIC_API_ORIGIN ?? "http://localhost:8080";

export const CLIENT_HEADER = "X-CodeMentor-Client";
export const CORRELATION_HEADER = "X-Correlation-Id";

export type Schemas = components["schemas"];

/** A field-level validation error from Problem Details. */
export interface FieldError {
  field: string;
  code: string;
  message: string;
}

/** RFC 9457 Problem Details with CodeMentor members (API_CONTRACTS.md §2.4). */
export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
  code?: string;
  correlationId?: string;
  retryable?: boolean;
  hint?: string;
  errors?: FieldError[];
}

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly detail: string;
  readonly hint?: string;
  readonly correlationId?: string;
  readonly retryable: boolean;
  readonly fieldErrors: FieldError[];
  /** The full Problem Details body, including code-specific members (e.g. retryAfterSeconds). */
  readonly problem: ProblemDetail & Record<string, unknown>;

  constructor(status: number, problem: ProblemDetail) {
    super(problem.detail ?? problem.title ?? `Request failed (${status})`);
    this.name = "ApiError";
    this.status = status;
    this.code = problem.code ?? (status === 0 ? "NETWORK_ERROR" : "UNKNOWN_ERROR");
    this.detail = problem.detail ?? problem.title ?? "The request failed.";
    this.hint = problem.hint;
    this.correlationId = problem.correlationId;
    this.retryable = problem.retryable ?? (status === 0 || status >= 500);
    this.fieldErrors = problem.errors ?? [];
    this.problem = problem as ProblemDetail & Record<string, unknown>;
  }

  /** The backend could not be reached at all (not running, wrong port, offline). */
  get isNetworkError(): boolean {
    return this.status === 0;
  }
}

export function newCorrelationId(): string {
  return globalThis.crypto.randomUUID();
}

const headersMiddleware: Middleware = {
  onRequest({ request }) {
    request.headers.set(CLIENT_HEADER, "web");
    if (!request.headers.has(CORRELATION_HEADER)) {
      request.headers.set(CORRELATION_HEADER, newCorrelationId());
    }
    return request;
  },
};

export const api = createClient<paths>({
  baseUrl: API_ORIGIN,
  // Resolve fetch at call time (not at module load) so polyfills and test interceptors apply.
  fetch: (request) => globalThis.fetch(request),
});
api.use(headersMiddleware);

/** Converts a failed fetch / non-2xx response into an {@link ApiError}. */
export async function toApiError(
  response: Response | undefined,
  error: unknown,
): Promise<ApiError> {
  if (!response) {
    return new ApiError(0, {
      detail: "Can't reach the CodeMentor backend.",
      hint: "Check that the backend is running on " + API_ORIGIN + ".",
    });
  }
  const problem =
    error && typeof error === "object" ? (error as ProblemDetail) : ({} as ProblemDetail);
  return new ApiError(response.status, {
    ...problem,
    correlationId: problem.correlationId ?? response.headers.get(CORRELATION_HEADER) ?? undefined,
  });
}

/**
 * Unwraps an openapi-fetch result: returns data or throws {@link ApiError}. Network failures
 * (backend down) surface as status 0.
 */
export async function unwrap<T>(
  call: Promise<{ data?: T; error?: unknown; response: Response }>,
): Promise<T> {
  let result: { data?: T; error?: unknown; response: Response };
  try {
    result = await call;
  } catch (e) {
    if (e instanceof DOMException && e.name === "AbortError") {
      throw e;
    }
    throw await toApiError(undefined, e);
  }
  if (result.response.ok) {
    return result.data as T;
  }
  throw await toApiError(result.response, result.error);
}
