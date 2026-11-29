"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { Fragment, Suspense } from "react";
import { AiStatusPill } from "@/features/ai/AiStatusPill";
import { BackendStatusIndicator } from "./BackendStatus";
import { MobileNav } from "./MobileNav";
import { ThemeToggle } from "./ThemeToggle";
import { breadcrumbsFor } from "./navigation";

/** Top bar (UX_SPECIFICATION.md §3.2): drawer trigger, breadcrumbs, status, theme. */
export function TopBar() {
  return (
    <header className="flex h-12 shrink-0 items-center gap-2 border-b border-border bg-surface-1 px-2 sm:px-4">
      <MobileNav />
      <Suspense fallback={<nav aria-label="Breadcrumb" className="min-w-0 flex-1" />}>
        <Breadcrumbs />
      </Suspense>
      <div className="flex items-center gap-1">
        <AiStatusPill />
        <BackendStatusIndicator />
        <ThemeToggle />
      </div>
    </header>
  );
}

/** Breadcrumbs need the URL, so they stream in behind Suspense (Cache Components static shell). */
function Breadcrumbs() {
  const pathname = usePathname();
  const crumbs = breadcrumbsFor(pathname);
  return (
    <nav aria-label="Breadcrumb" className="min-w-0 flex-1">
      <ol className="flex items-center gap-1.5 truncate text-sm">
        {crumbs.map((crumb, i) => {
          const last = i === crumbs.length - 1;
          return (
            <Fragment key={crumb.href}>
              {i > 0 ? (
                <li aria-hidden="true" className="text-foreground-muted">
                  ›
                </li>
              ) : null}
              <li className="truncate">
                {last ? (
                  <span aria-current="page" className="font-medium text-foreground">
                    {crumb.label}
                  </span>
                ) : (
                  <Link
                    href={crumb.href}
                    className="text-foreground-secondary hover:text-foreground"
                  >
                    {crumb.label}
                  </Link>
                )}
              </li>
            </Fragment>
          );
        })}
      </ol>
    </nav>
  );
}
