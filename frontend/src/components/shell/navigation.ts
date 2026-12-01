import { FolderKanban, LayoutDashboard, Settings, type LucideIcon } from "lucide-react";

export interface NavItem {
  label: string;
  href: string;
  icon: LucideIcon;
  /** Pathname prefix that marks this item active (defaults to exact `href`). */
  matchPrefix?: string;
}

/**
 * Primary navigation (UX_SPECIFICATION.md §3). Only sections that are implemented appear here; the
 * remaining global sections (My Projects, Learning Paths, Lessons, Practice Lab, Progress) are
 * added by the phases that build them, never as placeholders (MVP_SCOPE §1.4).
 */
export const PRIMARY_NAV: NavItem[] = [
  { label: "Dashboard", href: "/", icon: LayoutDashboard },
  { label: "My Projects", href: "/projects", icon: FolderKanban, matchPrefix: "/projects" },
];

export const SECONDARY_NAV: NavItem[] = [
  { label: "Settings", href: "/settings/ai", icon: Settings, matchPrefix: "/settings" },
];

/** Breadcrumb labels per route segment path. */
const ROUTE_TITLES: Record<string, string> = {
  "/": "Dashboard",
  "/import": "Import",
  "/projects": "My Projects",
  "/settings": "Settings",
  "/settings/ai": "AI & models",
  "/settings/privacy": "Privacy & data",
  "/settings/appearance": "Appearance",
  "/settings/about": "About",
  "/dev/gallery": "Component gallery",
};

export interface Crumb {
  label: string;
  href: string;
}

export function breadcrumbsFor(pathname: string): Crumb[] {
  if (pathname === "/") return [{ label: "Dashboard", href: "/" }];
  const segments = pathname.split("/").filter(Boolean);
  const crumbs: Crumb[] = [];
  let path = "";
  for (const segment of segments) {
    path += `/${segment}`;
    const label = ROUTE_TITLES[path];
    if (label) crumbs.push({ label, href: path });
  }
  if (/^\/projects\/[^/]+$/.test(pathname) && pathname !== "/projects")
    crumbs.push({ label: "Overview", href: pathname });
  if (/^\/projects\/[^/]+\/code$/.test(pathname)) crumbs.push({ label: "Code", href: pathname });
  if (/^\/projects\/[^/]+\/tutor$/.test(pathname)) crumbs.push({ label: "Tutor", href: pathname });
  if (/^\/projects\/[^/]+\/search$/.test(pathname))
    crumbs.push({ label: "Search", href: pathname });
  if (/^\/projects\/[^/]+\/learn$/.test(pathname)) crumbs.push({ label: "Learn", href: pathname });
  const practice = /^(\/projects\/[^/]+\/practice)(\/.*)?$/.exec(pathname);
  if (practice) {
    crumbs.push({ label: "Practice", href: practice[1] });
    if (/\/quizzes\/[^/]+$/.test(pathname)) crumbs.push({ label: "Quiz", href: pathname });
    if (/\/attempts\/[^/]+$/.test(pathname)) crumbs.push({ label: "Results", href: pathname });
  }
  if (/^\/projects\/[^/]+\/progress$/.test(pathname))
    crumbs.push({ label: "Progress", href: pathname });
  return crumbs;
}

export function isActive(item: NavItem, pathname: string): boolean {
  if (item.matchPrefix)
    return pathname === item.matchPrefix || pathname.startsWith(item.matchPrefix + "/");
  return pathname === item.href;
}
