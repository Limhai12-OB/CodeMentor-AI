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

  it("shows continue learning, recommendations with reasons, progress and activity (P9-06)", async () => {
    const P = "0190a000-0000-7000-8000-0000000000aa";
    server.use(
      http.get(apiUrl("/api/v1/dashboard"), () =>
        HttpResponse.json({
          continueLearning: {
            projectId: P,
            projectName: "spring-petshop",
            reason: "IN_PROGRESS",
            topicId: "t1",
            topicTitle: "JPA entity relationships",
            moduleTitle: "Persistence",
          },
          recommendations: [
            {
              projectId: P,
              projectName: "spring-petshop",
              recommendation: {
                kind: "REVIEW_WEAK_CONCEPT",
                topicId: "t2",
                title: "Transactions",
                reasons: [
                  {
                    code: "WEAK_CONCEPT",
                    facts: { concept: "spring.tx", band: "NEEDS_REVIEW", answers: 3 },
                  },
                ],
                reasonText:
                  "Review “Transactions”: your last 3 answers on it were mostly incorrect.",
                coachNote: null,
              },
            },
          ],
          progress: [{ projectId: P, projectName: "spring-petshop", completed: 9, total: 24 }],
          recentActivity: [
            {
              projectId: P,
              projectName: "spring-petshop",
              entry: {
                id: "e1",
                type: "QUIZ_ATTEMPTED",
                title: "Quiz on “Spring DI” graded",
                ref: { type: "ATTEMPT", id: "a1" },
                topicId: "t3",
                sessionId: null,
                payload: {},
                createdAt: "2026-12-01T10:00:00Z",
              },
            },
          ],
        }),
      ),
    );
    const { container } = renderWithProviders(<Dashboard />);
    expect(await screen.findByText("JPA entity relationships")).toBeInTheDocument();
    expect(screen.getByText("spring-petshop · Persistence")).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: /Continue: JPA entity relationships/ }),
    ).toHaveAttribute("href", `/projects/${P}/learn/topics/t1`);
    expect(
      screen.getByText("Review “Transactions”: your last 3 answers on it were mostly incorrect."),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /^Transactions \(spring-petshop\)/ })).toHaveAttribute(
      "href",
      `/projects/${P}/learn/topics/t2`,
    );
    // Countable progress only: topics completed, as a labelled bar.
    expect(
      screen.getByRole("progressbar", { name: "spring-petshop: 9 of 24 topics completed" }),
    ).toHaveAttribute("aria-valuenow", "9");
    expect(screen.getByRole("link", { name: "Quiz on “Spring DI” graded" })).toBeInTheDocument();
    await expectNoA11yViolations(container);
  });

  it("offers to generate a learning path when a project has none (E20)", async () => {
    server.use(
      http.get(apiUrl("/api/v1/dashboard"), () =>
        HttpResponse.json({
          continueLearning: {
            projectId: "p1",
            projectName: "next-blog",
            reason: "NO_PATH",
            topicId: null,
            topicTitle: null,
            moduleTitle: null,
          },
          recommendations: [],
          progress: [],
          recentActivity: [],
        }),
      ),
    );
    renderWithProviders(<Dashboard />);
    expect(
      await screen.findByRole("link", { name: "Generate a learning path for next-blog" }),
    ).toHaveAttribute("href", "/projects/p1/learn");
    expect(
      screen.getByText("Recommendations appear once you have a learning path."),
    ).toBeInTheDocument();
    expect(screen.getByText("No learning activity yet.")).toBeInTheDocument();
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
