import { expect, test } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/** S8 Learning Progress in a real browser (mocked API): bands, details, history, reset; axe at all viewports. */

const ID = "0190a000-0000-7000-8000-0000000000ee";
const T = "0190a000-0000-7000-8000-0000000000e1";

test("progress shows bands with evidence, recommendations and history, and resets with confirmation", async ({
  page,
}) => {
  await mockBackendUp(page);
  await page.route(`**/api/v1/projects/${ID}`, (r) =>
    r.fulfill({ json: { id: ID, name: "spring-petshop", status: "READY" } }),
  );
  await page.route(`**/api/v1/projects/${ID}/progress`, (r) =>
    r.fulfill({
      json: {
        pathId: "p1",
        overall: { completed: 3, total: 8, percent: 38 },
        modules: [{ moduleId: "m1", title: "Persistence", completed: 3, total: 8 }],
        quizzesTaken: 2,
        lastActivityAt: "2026-12-01T10:00:00Z",
        timeThisWeekSeconds: 600,
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/progress/mastery`, (r) =>
    r.fulfill({
      json: {
        concepts: [
          {
            key: "spring.tx",
            label: "Transactions",
            band: "DEVELOPING",
            estimate: 0.6,
            evidenceCount: 3,
            aiEvaluatedCount: 1,
            disputedExcluded: 0,
            lastEvidenceAt: "2026-12-01T10:00:00Z",
            topicIds: [T],
          },
        ],
        thresholds: { strong: 0.8, needsReview: 0.5, minEvidence: 2 },
        disclaimer: "Estimated from your quiz answers. AI-evaluated answers can be wrong.",
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/recommendations`, (r) =>
    r.fulfill({
      json: [
        {
          kind: "NEXT_TOPIC",
          topicId: T,
          title: "Queries",
          reasons: [{ code: "NEXT_IN_PATH", facts: {} }],
          reasonText: "Continue with “Queries”: it's next in your path.",
          coachNote: null,
        },
      ],
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/attempts?*`, (r) =>
    r.fulfill({ json: { items: [], page: 0, size: 5, totalItems: 0, totalPages: 0 } }),
  );
  await page.route(`**/api/v1/projects/${ID}/progress/history?*`, (r) =>
    r.fulfill({
      json: {
        items: [
          {
            id: "h1",
            type: "LESSON_COMPLETED",
            title: "Finished the lesson “Entities”",
            ref: { type: "LESSON", id: "l1" },
            topicId: T,
            sessionId: null,
            payload: {},
            createdAt: new Date().toISOString(),
          },
        ],
        nextCursor: null,
      },
    }),
  );
  let resetBody: unknown = null;
  await page.route(`**/api/v1/projects/${ID}/progress/reset`, async (r) => {
    resetBody = r.request().postDataJSON();
    await r.fulfill({ status: 204 });
  });

  await page.goto(`/projects/${ID}/progress`);
  await expect(
    page.getByRole("heading", { level: 1, name: "spring-petshop, Progress" }),
  ).toBeVisible();
  await expect(page.getByRole("progressbar", { name: "3 of 8 topics completed" })).toBeVisible();
  await expect(page.getByRole("region", { name: "Developing" })).toContainText("Transactions");
  await expect(page.getByText("Continue with “Queries”: it's next in your path.")).toBeVisible();
  await expect(page.getByRole("link", { name: "Finished the lesson “Entities”" })).toBeVisible();
  await expect(page.getByText("No practice yet")).toBeVisible();
  await expectAccessible(page);

  await page.getByRole("button", { name: "Details: Transactions" }).click();
  await expect(page.getByText("Estimate (approximate): 0.6 of 1")).toBeVisible();
  // Let the popover's open animation finish so axe measures the final colours.
  await expect(page.locator('[data-slot="popover-content"][data-state="open"]')).toHaveCSS(
    "opacity",
    "1",
  );
  await expectAccessible(page);
  await page.keyboard.press("Escape");

  await page.getByRole("button", { name: "More progress actions" }).click();
  await page.getByRole("menuitem", { name: /Reset progress/ }).click();
  const dialog = page.getByRole("alertdialog");
  await dialog.getByRole("textbox").fill("spring-petshop");
  await dialog.getByRole("button", { name: "Reset progress" }).click();
  await expect(page.getByText(/Progress was reset/)).toBeVisible();
  expect(resetBody).toEqual({ confirmName: "spring-petshop" });
});
