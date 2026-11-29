import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { apiUrl, server } from "@/test/msw";
import { ApiError, api, unwrap } from "./client";

describe("api client", () => {
  it("sends the client header and a correlation ID on every request", async () => {
    let seen: Headers | undefined;
    server.use(
      http.post(apiUrl("/api/v1/jobs/:id/cancel"), ({ request }) => {
        seen = request.headers;
        return HttpResponse.json({ id: "x" }, { status: 202 });
      }),
    );
    await unwrap(api.POST("/api/v1/jobs/{jobId}/cancel", { params: { path: { jobId: "x" } } }));
    expect(seen?.get("X-CodeMentor-Client")).toBe("web");
    expect(seen?.get("X-Correlation-Id")).toMatch(/^[0-9a-f-]{36}$/);
  });

  it("maps Problem Details to ApiError", async () => {
    server.use(
      http.get(apiUrl("/api/v1/jobs/:id"), () =>
        HttpResponse.json(
          {
            title: "Job not found",
            status: 404,
            detail: "No job with this ID.",
            code: "JOB_NOT_FOUND",
            correlationId: "cid-1",
            retryable: false,
          },
          { status: 404, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );
    const error = await unwrap(
      api.GET("/api/v1/jobs/{jobId}", { params: { path: { jobId: "x" } } }),
    ).catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    const apiError = error as ApiError;
    expect(apiError.status).toBe(404);
    expect(apiError.code).toBe("JOB_NOT_FOUND");
    expect(apiError.detail).toBe("No job with this ID.");
    expect(apiError.correlationId).toBe("cid-1");
    expect(apiError.retryable).toBe(false);
  });

  it("reports an unreachable backend as a retryable network error", async () => {
    server.use(http.get(apiUrl("/api/v1/system/info"), () => HttpResponse.error()));
    const error = (await unwrap(api.GET("/api/v1/system/info")).catch(
      (e: unknown) => e,
    )) as ApiError;
    expect(error).toBeInstanceOf(ApiError);
    expect(error.isNetworkError).toBe(true);
    expect(error.retryable).toBe(true);
  });

  it("treats 5xx without Problem Details as retryable", async () => {
    server.use(
      http.get(apiUrl("/api/v1/system/info"), () => new HttpResponse("oops", { status: 502 })),
    );
    const error = (await unwrap(api.GET("/api/v1/system/info")).catch(
      (e: unknown) => e,
    )) as ApiError;
    expect(error.status).toBe(502);
    expect(error.retryable).toBe(true);
  });
});
