import { screen } from "@testing-library/react";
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
