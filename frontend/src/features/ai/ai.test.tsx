import { renderHook, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import type { ReactNode } from "react";
import { describe, expect, it } from "vitest";
import { QueryClientProvider } from "@tanstack/react-query";
import { aiStatusFixture, apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders, testQueryClient } from "@/test/render";
import { AiStatusPill } from "./AiStatusPill";
import { NonLoopbackBanner } from "./NonLoopbackBanner";
import { useAiAvailability } from "./useAiAvailability";

/** FR-136 (status), FR-141 (degraded mode), S0 AI status popover. */

const status = (patch: Partial<typeof aiStatusFixture>) =>
  server.use(
    http.get(apiUrl("/api/v1/ai/status"), () =>
      HttpResponse.json({ ...aiStatusFixture, ...patch }),
    ),
  );

function wrapper({ children }: { children: ReactNode }) {
  return <QueryClientProvider client={testQueryClient()}>{children}</QueryClientProvider>;
}

describe("AiStatusPill", () => {
  it("shows ready with version and assigned models in the popover", async () => {
    const { container } = renderWithProviders(<AiStatusPill />);
    const pill = await screen.findByRole("button", { name: /AI ready/ });
    await userEvent.click(pill);
    expect(await screen.findByText("Ollama 0.40.11")).toBeInTheDocument();
    expect(await screen.findByText("Explanations")).toBeInTheDocument();
    expect(screen.getAllByLabelText("Installed").length).toBeGreaterThan(0);
    expect(screen.getByText("No models loaded in memory")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Open AI settings" })).toHaveAttribute(
      "href",
      "/settings/ai",
    );
    await expectNoA11yViolations(container);
  });

  it("shows degraded with fallback and missing models", async () => {
    status({
      state: "DEGRADED",
      missingModels: [
        {
          task: "EXPLANATION",
          model: "qwen3:4b",
          fallbackModel: "llama3.2:3b",
          fallbackAvailable: true,
        },
        {
          task: "ANSWER_EVALUATION",
          model: "qwen2.5:7b",
          fallbackModel: "qwen3:4b",
          fallbackAvailable: false,
        },
      ],
      loadedModels: ["llama3.2:3b"],
    });
    renderWithProviders(<AiStatusPill />);
    await userEvent.click(await screen.findByRole("button", { name: /AI degraded/ }));
    expect(await screen.findByText("Some models missing")).toBeInTheDocument();
    expect(await screen.findByText("llama3.2:3b (fallback)")).toBeInTheDocument();
    expect(screen.getByLabelText("Missing")).toBeInTheDocument();
    expect(screen.getByText("Loaded: llama3.2:3b")).toBeInTheDocument();
  });

  it("explains how to start Ollama when it's unavailable (E5)", async () => {
    status({ state: "UNAVAILABLE", ollamaReachable: false, ollamaVersion: null });
    renderWithProviders(<AiStatusPill />);
    await userEvent.click(await screen.findByRole("button", { name: /AI unavailable/ }));
    expect(await screen.findByText("Ollama isn't running")).toBeInTheDocument();
    expect(screen.getByText("ollama serve")).toBeInTheDocument();
  });

  it("runs a health check from the popover", async () => {
    server.use(
      http.post(apiUrl("/api/v1/ai/health-check"), () =>
        HttpResponse.json({
          ollama: { reachable: true, version: "0.40.11", latencyMs: 4 },
          tasks: [],
          overall: "WARN",
          checkedAt: "2026-11-29T10:00:00Z",
        }),
      ),
    );
    renderWithProviders(<AiStatusPill />);
    await userEvent.click(await screen.findByRole("button", { name: /AI ready/ }));
    await userEvent.click(await screen.findByRole("button", { name: "Run health check" }));
    expect(await screen.findByText("WARN")).toBeInTheDocument();
  });
});

describe("useAiAvailability", () => {
  it("lets tasks run with an installed fallback but not without one", async () => {
    status({
      state: "DEGRADED",
      missingModels: [
        {
          task: "EXPLANATION",
          model: "qwen3:4b",
          fallbackModel: "llama3.2:3b",
          fallbackAvailable: true,
        },
        {
          task: "ANSWER_EVALUATION",
          model: "qwen2.5:7b",
          fallbackModel: null,
          fallbackAvailable: false,
        },
      ],
    });
    const { result } = renderHook(() => useAiAvailability(), { wrapper });
    await waitFor(() => expect(result.current.state).toBe("degraded"));
    expect(result.current.canRun("EXPLANATION")).toBe(true);
    expect(result.current.canRun("TUTOR_CHAT")).toBe(true);
    expect(result.current.canRun("ANSWER_EVALUATION")).toBe(false);
    expect(result.current.reason("ANSWER_EVALUATION")).toContain("qwen2.5:7b isn't installed");
  });

  it("blocks every AI task while Ollama is unreachable", async () => {
    status({ state: "UNAVAILABLE", ollamaReachable: false });
    const { result } = renderHook(() => useAiAvailability(), { wrapper });
    await waitFor(() => expect(result.current.state).toBe("unavailable"));
    expect(result.current.canRun("QUICK_TASK")).toBe(false);
    expect(result.current.reason("QUICK_TASK")).toContain("Ollama isn't running");
  });
});

describe("NonLoopbackBanner", () => {
  it("warns persistently while Ollama is on another computer", async () => {
    status({ isLoopback: false, baseUrl: "http://192.168.1.20:11434" });
    renderWithProviders(<NonLoopbackBanner />);
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Code and prompts are sent to Ollama at http://192.168.1.20:11434",
    );
  });

  it("stays hidden for a local Ollama", async () => {
    renderWithProviders(<NonLoopbackBanner />);
    await waitFor(() => expect(screen.queryByRole("alert")).not.toBeInTheDocument());
  });
});
