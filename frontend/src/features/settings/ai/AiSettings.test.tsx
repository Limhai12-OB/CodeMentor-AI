import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import {
  apiUrl,
  connectionFixture,
  problem,
  routingFixture,
  runtimeFixture,
  server,
} from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { AiSettings } from "./AiSettings";
import { isLocalUrl } from "./ConnectionSection";

/** S9 AI settings: FR-131 connection, FR-132 models, FR-133 routing, FR-135 health, FR-137/138 resources. */

describe("AiSettings", () => {
  it("renders every section from the backend and is accessible", async () => {
    const { container } = renderWithProviders(<AiSettings />);
    expect(await screen.findByDisplayValue("http://localhost:11434")).toBeInTheDocument();
    const models = screen.getByRole("region", { name: "Installed models" });
    expect(await within(models).findByText("bge-m3:latest")).toBeInTheDocument();
    expect(within(models).getByText("always reasons")).toBeInTheDocument();
    expect(await screen.findByLabelText("Model for Explanations")).toHaveValue("qwen3:4b");
    expect(screen.getByText("No models are loaded.")).toBeInTheDocument();
    expect(screen.getByRole("radio", { name: /Balanced/ })).toBeChecked();
    await expectNoA11yViolations(container);
  });

  it("tests a connection without saving, then saves a local address", async () => {
    let saved: unknown;
    server.use(
      http.post(apiUrl("/api/v1/ai/connection/test"), () =>
        HttpResponse.json({ reachable: true, version: "0.40.11", latencyMs: 12, isLoopback: true }),
      ),
      http.put(apiUrl("/api/v1/ai/connection"), async ({ request }) => {
        saved = { body: await request.json(), ifMatch: request.headers.get("If-Match") };
        return HttpResponse.json({ settings: { ...connectionFixture, version: 2 }, warnings: [] });
      }),
    );
    renderWithProviders(<AiSettings />);
    const input = await screen.findByLabelText("Endpoint");
    await userEvent.clear(input);
    await userEvent.type(input, "http://127.0.0.1:11434");
    await userEvent.click(screen.getByRole("button", { name: "Test connection" }));
    expect(await screen.findByText(/Connected · Ollama 0.40.11 · 12 ms/)).toBeInTheDocument();
    expect(saved).toBeUndefined();
    await userEvent.click(
      within(screen.getByRole("region", { name: "Ollama connection" })).getByRole("button", {
        name: "Save",
      }),
    );
    await waitFor(() =>
      expect(saved).toEqual({
        body: { baseUrl: "http://127.0.0.1:11434", confirmNonLoopback: false },
        ifMatch: '"1"',
      }),
    );
  });

  it("asks for confirmation before using a non-local Ollama", async () => {
    let body: { confirmNonLoopback?: boolean } | undefined;
    server.use(
      http.put(apiUrl("/api/v1/ai/connection"), async ({ request }) => {
        body = (await request.json()) as typeof body;
        return HttpResponse.json({
          settings: { version: 2, baseUrl: "http://192.168.1.20:11434", isLoopback: false },
          warnings: [
            {
              code: "NON_LOOPBACK_URL",
              message: "Code and prompts will be sent to http://192.168.1.20:11434.",
            },
          ],
        });
      }),
    );
    renderWithProviders(<AiSettings />);
    const input = await screen.findByLabelText("Endpoint");
    await userEvent.clear(input);
    await userEvent.type(input, "http://192.168.1.20:11434");
    await userEvent.click(
      within(screen.getByRole("region", { name: "Ollama connection" })).getByRole("button", {
        name: "Save",
      }),
    );
    const dialog = await screen.findByRole("alertdialog");
    expect(dialog).toHaveTextContent("Your code will be sent to 192.168.1.20:11434");
    expect(body).toBeUndefined();
    await userEvent.click(within(dialog).getByRole("button", { name: "Use this address" }));
    await waitFor(() => expect(body?.confirmNonLoopback).toBe(true));
  });

  it("shows invalid-address errors on the field", async () => {
    server.use(
      http.put(apiUrl("/api/v1/ai/connection"), () =>
        problem(
          422,
          "OLLAMA_URL_INVALID",
          "Enter an address like http://localhost:11434 (no user name, password or path).",
        ),
      ),
    );
    renderWithProviders(<AiSettings />);
    const input = await screen.findByLabelText("Endpoint");
    await userEvent.clear(input);
    await userEvent.type(input, "http://localhost:11434/api");
    await userEvent.click(
      within(screen.getByRole("region", { name: "Ollama connection" })).getByRole("button", {
        name: "Save",
      }),
    );
    expect(await screen.findByText(/Enter an address like/)).toBeInTheDocument();
    expect(input).toHaveAttribute("aria-invalid", "true");
  });

  it("offers only compatible installed models per task and saves a change", async () => {
    let saved: unknown;
    server.use(
      http.put(apiUrl("/api/v1/ai/routing/EXPLANATION"), async ({ request }) => {
        saved = await request.json();
        return HttpResponse.json({
          route: { ...routingFixture.routes[1], model: "llama3.2:3b" },
          warnings: [],
        });
      }),
    );
    renderWithProviders(<AiSettings />);
    const select = await screen.findByLabelText("Model for Explanations");
    await waitFor(() => expect(within(select).queryByText("qwen2.5:7b")).toBeInTheDocument());
    expect(within(select).queryByText("bge-m3:latest")).not.toBeInTheDocument();
    const embeddings = screen.getByLabelText("Model for Embeddings");
    expect(
      within(embeddings)
        .getAllByRole("option")
        .map((o) => o.textContent),
    ).toEqual(["bge-m3:latest"]);
    await userEvent.selectOptions(select, "llama3.2:3b");
    await waitFor(() =>
      expect(saved).toMatchObject({
        taskType: "EXPLANATION",
        model: "llama3.2:3b",
        fallbackModel: "llama3.2:3b",
      }),
    );
  });

  it("shows missing models with the install command (E6)", async () => {
    server.use(
      http.get(apiUrl("/api/v1/ai/routing"), () =>
        HttpResponse.json({
          ...routingFixture,
          routes: routingFixture.routes.map((r) =>
            r.taskType === "ANSWER_EVALUATION" ? { ...r, model: "qwen3:8b", status: "MISSING" } : r,
          ),
        }),
      ),
    );
    renderWithProviders(<AiSettings />);
    expect(await screen.findByText("Not installed")).toBeInTheDocument();
    expect(screen.getByText("ollama pull qwen3:8b")).toBeInTheDocument();
    expect(screen.getByLabelText("Model for Answer evaluation")).toHaveValue("qwen3:8b");
  });

  it("explains re-indexing before changing the embedding model", async () => {
    server.use(
      http.get(apiUrl("/api/v1/ai/models"), async () => {
        const { modelsFixture } = await import("@/test/msw");
        return HttpResponse.json([
          ...modelsFixture,
          {
            ...modelsFixture[3],
            name: "nomic-embed-text:latest",
            embeddingDim: 768,
            assignedTo: [],
          },
        ]);
      }),
      http.put(apiUrl("/api/v1/ai/routing/EMBEDDING"), () =>
        HttpResponse.json({
          route: {
            ...routingFixture.routes[4],
            model: "nomic-embed-text:latest",
            embeddingDim: 768,
          },
          warnings: [
            {
              code: "REINDEX_REQUIRED",
              message:
                "Project indexes built with bge-m3:latest must be rebuilt for semantic search.",
            },
          ],
        }),
      ),
    );
    renderWithProviders(<AiSettings />);
    const select = await screen.findByLabelText("Model for Embeddings");
    await waitFor(() =>
      expect(within(select).queryByText("nomic-embed-text:latest")).toBeInTheDocument(),
    );
    await userEvent.selectOptions(select, "nomic-embed-text:latest");
    const dialog = await screen.findByRole("alertdialog");
    expect(dialog).toHaveTextContent("re-indexed with nomic-embed-text:latest");
    await userEvent.click(within(dialog).getByRole("button", { name: "Change and re-index" }));
    expect(await screen.findByText(/must be rebuilt for semantic search/)).toBeInTheDocument();
  });

  it("shows how to start Ollama when models can't be listed (E5)", async () => {
    server.use(
      http.get(apiUrl("/api/v1/ai/models"), () =>
        problem(503, "AI_UNAVAILABLE", "Ollama isn't reachable."),
      ),
    );
    renderWithProviders(<AiSettings />);
    expect(await screen.findByText("Ollama isn't running")).toBeInTheDocument();
    expect(screen.getAllByText("ollama serve").length).toBeGreaterThan(0);
  });

  it("runs the health check and shows results with hints", async () => {
    server.use(
      http.post(apiUrl("/api/v1/ai/health-check"), () =>
        HttpResponse.json({
          ollama: { reachable: true, version: "0.40.11", latencyMs: 3 },
          tasks: [
            {
              task: "EXPLANATION",
              label: "Explanations",
              model: "qwen3:4b",
              installed: true,
              probe: { ok: true, totalMs: 2400 },
              warnings: ["This model always reasons before answering, which adds latency."],
            },
            {
              task: "QUICK_TASK",
              label: "Quick tasks",
              model: "llama3.2:3b",
              installed: false,
              probe: { ok: false, error: { code: "MODEL_NOT_INSTALLED" } },
              warnings: [],
              hint: "ollama pull llama3.2:3b",
            },
          ],
          overall: "FAIL",
          checkedAt: "2026-11-29T10:00:00Z",
        }),
      ),
    );
    renderWithProviders(<AiSettings />);
    const section = await screen.findByRole("region", { name: "Health check" });
    await userEvent.click(within(section).getByRole("button", { name: "Run health check" }));
    expect(await within(section).findByText("FAIL")).toBeInTheDocument();
    expect(within(section).getByText("OK · 2.4 s")).toBeInTheDocument();
    expect(within(section).getByText(/always reasons/)).toBeInTheDocument();
    expect(within(section).getByText("ollama pull llama3.2:3b")).toBeInTheDocument();
  });

  it("saves resource settings and shows the backend's warnings", async () => {
    let body:
      | { maxConcurrentGenerations?: number; memoryMode?: string; coachNotesEnabled?: boolean }
      | undefined;
    server.use(
      http.put(apiUrl("/api/v1/ai/runtime"), async ({ request }) => {
        body = (await request.json()) as typeof body;
        return HttpResponse.json({
          settings: {
            ...runtimeFixture,
            version: 2,
            maxConcurrentGenerations: 2,
            memoryMode: "LOW_MEMORY",
          },
          warnings: [
            {
              code: "HIGH_CONCURRENCY",
              message:
                "Running several generations at once can exceed the memory of a 16 GB machine.",
            },
          ],
        });
      }),
    );
    renderWithProviders(<AiSettings />);
    const section = await screen.findByRole("region", { name: "Resources" });
    await userEvent.click(await within(section).findByRole("radio", { name: /Low memory/ }));
    await userEvent.selectOptions(within(section).getByLabelText("Concurrent generations"), "2");
    // Coach notes are off by default (ASSESSMENT_ENGINE §7.2) and can be turned on here.
    const coach = within(section).getByRole("checkbox", { name: /Coach notes on recommendations/ });
    expect(coach).not.toBeChecked();
    await userEvent.click(coach);
    expect(
      within(section).getByText(/can exceed the memory of a 16 GB computer/),
    ).toBeInTheDocument();
    await userEvent.click(within(section).getByRole("button", { name: "Save" }));
    expect(await screen.findByText(/can exceed the memory of a 16 GB machine/)).toBeInTheDocument();
    expect(body).toMatchObject({
      memoryMode: "LOW_MEMORY",
      maxConcurrentGenerations: 2,
      coachNotesEnabled: true,
    });
  });

  it("reports a settings conflict from another tab", async () => {
    server.use(
      http.put(apiUrl("/api/v1/ai/runtime"), () =>
        problem(
          412,
          "SETTINGS_VERSION_CONFLICT",
          "These settings were changed in another tab or window.",
        ),
      ),
    );
    renderWithProviders(<AiSettings />);
    const section = await screen.findByRole("region", { name: "Resources" });
    await userEvent.click(await within(section).findByRole("button", { name: "Save" }));
    expect(
      await within(section).findByText(/changed in another tab. Reload the page/),
    ).toBeInTheDocument();
  });

  it("unloads a loaded model", async () => {
    let loaded = [
      {
        name: "qwen3:4b",
        sizeBytes: 3_900_000_000,
        sizeVramBytes: 3_900_000_000,
        expiresAt: "2099-01-01T00:00:00Z",
        contextLength: 8192,
      },
    ];
    server.use(
      http.get(apiUrl("/api/v1/ai/models/loaded"), () => HttpResponse.json(loaded)),
      http.post(apiUrl("/api/v1/ai/models/qwen3:4b/unload"), () => {
        loaded = [];
        return new HttpResponse(null, { status: 204 });
      }),
    );
    renderWithProviders(<AiSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Unload qwen3:4b" }));
    expect(await screen.findByText("No models are loaded.")).toBeInTheDocument();
  });
});

describe("isLocalUrl", () => {
  it("matches the backend's definition of this computer", () => {
    expect(isLocalUrl("http://localhost:11434")).toBe(true);
    expect(isLocalUrl("http://127.0.0.2:11434")).toBe(true);
    expect(isLocalUrl("http://[::1]:11434")).toBe(true);
    expect(isLocalUrl("http://host.docker.internal:11434")).toBe(true);
    expect(isLocalUrl("http://192.168.1.20:11434")).toBe(false);
    expect(isLocalUrl("http://localhost.evil.com:11434")).toBe(false);
    expect(isLocalUrl("not a url")).toBe(false);
  });
});
