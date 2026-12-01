import { expect, test } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/** S1 Dashboard with learning data (P9-06), in a real browser with axe at every viewport. */

const P = "0190a000-0000-7000-8000-0000000000aa";

test("the dashboard shows what to continue, why, progress and recent activity", async ({
  page,
}) => {
  await mockBackendUp(page);
  await page.route("**/api/v1/dashboard", (r) =>
    r.fulfill({
      json: {
        continueLearning: {
          projectId: P,
          projectName: "spring-petshop",
          reason: "NEXT_TOPIC",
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
              reasons: [{ code: "WEAK_CONCEPT", facts: { answers: 3 } }],
              reasonText: "Review “Transactions”: your last 3 answers on it were mostly incorrect.",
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
              type: "LESSON_COMPLETED",
              title: "Finished the lesson “Spring DI”",
              ref: { type: "LESSON", id: "l1" },
              topicId: "t3",
              sessionId: null,
              payload: {},
              createdAt: new Date().toISOString(),
            },
          },
        ],
      },
    }),
  );
  await page.goto("/");
  await expect(page.getByText("JPA entity relationships", { exact: true })).toBeVisible();
  await expect(page.getByRole("link", { name: /Start: JPA entity relationships/ })).toBeVisible();
  await expect(
    page.getByText("Review “Transactions”: your last 3 answers on it were mostly incorrect."),
  ).toBeVisible();
  await expect(
    page.getByRole("progressbar", { name: "spring-petshop: 9 of 24 topics completed" }),
  ).toBeVisible();
  await expect(page.getByRole("link", { name: "Finished the lesson “Spring DI”" })).toBeVisible();
  await expectAccessible(page);
});
