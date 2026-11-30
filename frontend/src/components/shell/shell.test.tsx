import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { backendDown, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { AppShell } from "./AppShell";
import { breadcrumbsFor, isActive, PRIMARY_NAV, SECONDARY_NAV } from "./navigation";

const navigation = vi.hoisted(() => ({ pathname: "/" }));
vi.mock("next/navigation", () => ({
  usePathname: () => navigation.pathname,
  useRouter: () => ({ push: vi.fn(), replace: vi.fn(), prefetch: vi.fn() }),
}));

describe("navigation config", () => {
  it("only lists implemented sections (no placeholders)", () => {
    expect(PRIMARY_NAV.map((i) => i.label)).toEqual(["Dashboard", "My Projects"]);
    expect(SECONDARY_NAV.map((i) => i.label)).toEqual(["Settings"]);
  });

  it("builds breadcrumbs for the Code workspace and the tutor", () => {
    expect(breadcrumbsFor("/projects/0190-abc/code").map((c) => c.label)).toEqual([
      "My Projects",
      "Code",
    ]);
    expect(breadcrumbsFor("/projects/0190-abc/tutor").map((c) => c.label)).toEqual([
      "My Projects",
      "Tutor",
    ]);
    expect(breadcrumbsFor("/projects/0190-abc/search").map((c) => c.label)).toEqual([
      "My Projects",
      "Search",
    ]);
    expect(breadcrumbsFor("/import").map((c) => c.label)).toEqual(["Import"]);
  });

  it("matches active items by exact path or prefix", () => {
    expect(isActive(PRIMARY_NAV[0], "/")).toBe(true);
    expect(isActive(PRIMARY_NAV[0], "/settings")).toBe(false);
    expect(isActive(SECONDARY_NAV[0], "/settings/appearance")).toBe(true);
    expect(isActive(SECONDARY_NAV[0], "/settingsx")).toBe(false);
  });

  it("builds breadcrumbs from known routes", () => {
    expect(breadcrumbsFor("/")).toEqual([{ label: "Dashboard", href: "/" }]);
    expect(breadcrumbsFor("/settings/appearance").map((c) => c.label)).toEqual([
      "Settings",
      "Appearance",
    ]);
  });
});

describe("AppShell", () => {
  beforeEach(() => {
    navigation.pathname = "/";
  });

  it("renders skip link, landmarks, active nav item and breadcrumb", async () => {
    const { container } = renderWithProviders(
      <AppShell>
        <h1>Page</h1>
      </AppShell>,
    );
    expect(screen.getByRole("link", { name: "Skip to main content" })).toHaveAttribute(
      "href",
      "#main-content",
    );
    expect(screen.getByRole("main")).toHaveAttribute("id", "main-content");
    expect(screen.getByRole("complementary", { name: "Primary" })).toBeInTheDocument();
    const dashboardLinks = screen.getAllByRole("link", { name: "Dashboard" });
    expect(dashboardLinks.some((l) => l.getAttribute("aria-current") === "page")).toBe(true);
    expect(screen.getByRole("navigation", { name: "Breadcrumb" })).toHaveTextContent("Dashboard");
    await waitFor(() => expect(screen.getAllByText("Backend connected").length).toBeGreaterThan(0));
    await expectNoA11yViolations(container);
  });

  it("collapses the sidebar to an icon rail and remembers the choice", async () => {
    const user = userEvent.setup();
    renderWithProviders(
      <AppShell>
        <h1>Page</h1>
      </AppShell>,
    );
    await user.click(screen.getByRole("button", { name: "Collapse sidebar" }));
    expect(screen.getByRole("complementary", { name: "Primary" })).toHaveAttribute(
      "data-rail",
      "true",
    );
    expect(window.localStorage.getItem("cm.sidebar.collapsed")).toBe("true");
    await user.click(screen.getByRole("button", { name: "Expand sidebar" }));
    expect(screen.getByRole("complementary", { name: "Primary" })).toHaveAttribute(
      "data-rail",
      "false",
    );
  });

  it("shows the backend-unreachable banner with retry when the API is down (E23)", async () => {
    server.use(backendDown);
    renderWithProviders(
      <AppShell>
        <h1>Page</h1>
      </AppShell>,
    );
    const banner = await screen.findByRole("alert");
    expect(banner).toHaveTextContent("Can't reach the CodeMentor backend");
    expect(screen.getByRole("button", { name: /retry now/i })).toBeInTheDocument();
  });

  it("offers dark, light and system themes", async () => {
    const user = userEvent.setup();
    renderWithProviders(
      <AppShell>
        <h1>Page</h1>
      </AppShell>,
    );
    await user.click(screen.getByRole("button", { name: "Change theme" }));
    for (const label of ["Dark", "Light", "System"]) {
      expect(screen.getByRole("menuitemradio", { name: label })).toBeInTheDocument();
    }
    await user.click(screen.getByRole("menuitemradio", { name: "Light" }));
    expect(window.localStorage.getItem("cm.theme")).toBe("light");
  });
});
