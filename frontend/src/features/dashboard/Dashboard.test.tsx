import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { apiUrl, backendDown, server, systemInfoFixture } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { Dashboard } from "./Dashboard";

describe("Dashboard", () => {
  it("shows a loading state, then real installation facts from the backend", async () => {
    const { container } = renderWithProviders(<Dashboard />);
    expect(screen.getAllByLabelText("Loading").length).toBeGreaterThan(0);
    expect(await screen.findByText("pgvector 0.8.7")).toBeInTheDocument();
    expect(screen.getByText(`PostgreSQL ${systemInfoFixture.postgresVersion}`)).toBeInTheDocument();
    expect(screen.getByText(systemInfoFixture.dataDir as string)).toBeInTheDocument();
    expect(screen.getByText("No telemetry or analytics are collected.")).toBeInTheDocument();
    expect(
      screen.getByText("This build makes no outbound network connections."),
    ).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 1 })).toHaveAttribute("data-page-heading");
    await expectNoA11yViolations(container);
  });

  it("shows an error state with retry when the backend is unreachable, and recovers", async () => {
    server.use(backendDown);
    renderWithProviders(<Dashboard />);
    const alerts = await screen.findAllByRole("alert");
    expect(alerts[0]).toHaveTextContent("Can't reach the CodeMentor backend.");

    server.use(http.get(apiUrl("/api/v1/system/info"), () => HttpResponse.json(systemInfoFixture)));
    await userEvent.click(screen.getAllByRole("button", { name: /try again/i })[0]);
    expect(await screen.findByText("pgvector 0.8.7")).toBeInTheDocument();
  });

  it("flags a missing vector extension", async () => {
    server.use(
      http.get(apiUrl("/api/v1/system/info"), () =>
        HttpResponse.json({ ...systemInfoFixture, pgvectorVersion: null }),
      ),
    );
    renderWithProviders(<Dashboard />);
    expect(await screen.findByText("Not installed")).toBeInTheDocument();
  });
});
