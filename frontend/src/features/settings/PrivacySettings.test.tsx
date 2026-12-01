import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { apiUrl, server, systemInfoFixture } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { PrivacySettings } from "./PrivacySettings";

/** S9a / FR-140: privacy statements come from the backend's live facts. */
describe("PrivacySettings", () => {
  it("lists storage, telemetry and the real network destinations", async () => {
    server.use(
      http.get(apiUrl("/api/v1/system/info"), () =>
        HttpResponse.json({
          ...systemInfoFixture,
          networkDestinations: [
            {
              host: "localhost:11434",
              purpose: "Local AI inference (Ollama)",
              when: "AI features, model discovery and health checks",
              local: true,
            },
          ],
        }),
      ),
    );
    const { container } = renderWithProviders(<PrivacySettings />);
    expect(await screen.findByText(systemInfoFixture.dataDir as string)).toBeInTheDocument();
    expect(screen.getByText(/collects no telemetry/)).toBeInTheDocument();
    expect(screen.getByText("localhost:11434")).toBeInTheDocument();
    expect(screen.getByText("this computer")).toBeInTheDocument();
    expect(screen.getByText(/best-effort basis/)).toBeInTheDocument();
    expect(screen.getByText(/full-disk encryption/)).toBeInTheDocument();
    await expectNoA11yViolations(container);
  });

  it("flags a destination on another computer", async () => {
    server.use(
      http.get(apiUrl("/api/v1/system/info"), () =>
        HttpResponse.json({
          ...systemInfoFixture,
          networkDestinations: [
            {
              host: "192.168.1.20:11434",
              purpose: "Local AI inference (Ollama)",
              when: "AI features",
              local: false,
            },
          ],
        }),
      ),
    );
    renderWithProviders(<PrivacySettings />);
    expect(await screen.findByText("another computer")).toBeInTheDocument();
  });
});

describe("Privacy › data per project and caches (P10-14)", () => {
  it("lists each project's size and clears the caches only after confirming", async () => {
    let cleared: unknown = null;
    server.use(
      http.get(apiUrl("/api/v1/projects"), () =>
        HttpResponse.json({
          items: [{ id: "p1", name: "spring-petshop", diskUsageBytes: 3_145_728 }],
          page: 0,
          size: 100,
          totalItems: 1,
          totalPages: 1,
        }),
      ),
      http.get(apiUrl("/api/v1/system/caches"), () =>
        HttpResponse.json({
          embeddingEntries: 120,
          embeddingBytes: 524_288,
          analysisEntries: 40,
          analysisBytes: 65_536,
        }),
      ),
      http.post(apiUrl("/api/v1/system/caches/clear"), async ({ request }) => {
        cleared = await request.json();
        return HttpResponse.json({
          embeddingEntries: 0,
          embeddingBytes: 0,
          analysisEntries: 0,
          analysisBytes: 0,
        });
      }),
    );
    renderWithProviders(<PrivacySettings />);
    expect(await screen.findByText("spring-petshop")).toBeInTheDocument();
    expect(screen.getByText("3 MB")).toBeInTheDocument();
    expect(await screen.findByText(/Embeddings: 120/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Clear caches…" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(cleared).toBeNull();
    await userEvent.click(within(dialog).getByRole("button", { name: "Clear caches" }));
    expect(await screen.findByText("Caches cleared.")).toBeInTheDocument();
    expect(cleared).toEqual({ confirm: true });
    expect(screen.getByText(/Embeddings: 0/)).toBeInTheDocument();
  });
});
