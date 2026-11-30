import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { ProjectsPage } from "./ProjectsPage";

/** S1a My Projects (FR-016, FR-019; AC-IMP-11). The file tree and viewer tests moved to features/code (S5). */

const ID = "0190a000-0000-7000-8000-000000000001";
const project = {
  id: ID,
  name: "petshop",
  sourceType: "ZIP",
  status: "READY",
  primaryLanguages: ["java"],
  sizeBytes: 1000,
  diskUsageBytes: 4096,
  createdAt: "2026-11-29T10:00:00Z",
  lastOpenedAt: null,
  learning: null,
  activeJob: null,
};
const page = (items: unknown[]) =>
  HttpResponse.json({ items, page: 0, size: 100, totalItems: items.length, totalPages: 1 });

describe("ProjectsPage", () => {
  it("shows the empty state when there are no projects (E1)", async () => {
    renderWithProviders(<ProjectsPage />);
    expect(await screen.findByText("Import your first project")).toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: /Import/ })[0]).toHaveAttribute("href", "/import");
  });

  it("lists projects and deletes only after typing the name (AC-IMP-11)", async () => {
    let deleted: string | null = null;
    server.use(
      http.get(apiUrl("/api/v1/projects"), () => page(deleted ? [] : [project])),
      http.delete(apiUrl(`/api/v1/projects/${ID}`), ({ request }) => {
        deleted = new URL(request.url).searchParams.get("confirmName");
        return new HttpResponse(null, { status: 204 });
      }),
    );
    const { container } = renderWithProviders(<ProjectsPage />);
    const row = (await screen.findByRole("link", { name: "petshop" })).closest("tr") as HTMLElement;
    expect(within(row).getByText("Ready")).toBeInTheDocument();
    expect(within(row).getByText("java")).toBeInTheDocument();
    await expectNoA11yViolations(container);
    await userEvent.click(within(row).getByRole("button", { name: "Actions for petshop" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Delete" }));
    const dialog = await screen.findByRole("alertdialog");
    const confirm = within(dialog).getByRole("button", { name: "Delete project" });
    expect(confirm).toBeDisabled();
    await userEvent.type(within(dialog).getByRole("textbox"), "petshop");
    await userEvent.click(confirm);
    await waitFor(() => expect(deleted).toBe("petshop"));
    expect(await screen.findByText("Import your first project")).toBeInTheDocument();
  });
});
