"use client";

import { usePathname } from "next/navigation";
import { Suspense, useEffect, useRef, type ReactNode } from "react";
import { focusPageHeading } from "@/components/common/PageHeader";
import { NonLoopbackBanner } from "@/features/ai/NonLoopbackBanner";
import { AppSidebar } from "./AppSidebar";
import { BackendUnreachableBanner } from "./BackendStatus";
import { TopBar } from "./TopBar";

/**
 * Application frame (FRONTEND_ARCHITECTURE.md §3): skip link, sidebar, top bar, global banners and
 * the main region. After client-side navigation, focus moves to the page heading. Parts that need
 * the URL render behind Suspense so every route keeps a static shell (Cache Components).
 */
export function AppShell({ children }: { children: ReactNode }) {
  return (
    // `relative` on the shell and on <main>: absolutely positioned descendants (e.g. `sr-only` text)
    // stay inside the scroll area instead of stretching the document, which would let the whole
    // page, sidebar and top bar included, scroll away.
    <div className="relative flex h-dvh overflow-hidden">
      <a
        href="#main-content"
        className="sr-only z-50 rounded-md bg-primary px-3 py-2 text-primary-foreground focus:not-sr-only focus:fixed focus:top-2 focus:left-2"
      >
        Skip to main content
      </a>
      <Suspense fallback={null}>
        <RouteFocus />
      </Suspense>
      <AppSidebar />
      <div className="flex min-w-0 flex-1 flex-col">
        <TopBar />
        <BackendUnreachableBanner />
        <NonLoopbackBanner />
        <main
          id="main-content"
          tabIndex={-1}
          className="relative flex-1 overflow-y-auto focus:outline-none"
        >
          {children}
        </main>
      </div>
    </div>
  );
}

/**
 * Moves focus to the page heading after client-side navigation. Compares with the previous
 * pathname rather than a "first render" flag: React StrictMode runs effects twice on mount, which
 * would otherwise steal focus from the skip link on page load.
 */
function RouteFocus() {
  const pathname = usePathname();
  const lastPathname = useRef(pathname);
  useEffect(() => {
    if (lastPathname.current === pathname) return;
    lastPathname.current = pathname;
    // The new route may stream in well after the URL changes (slow machines, a first compile in
    // development): keep trying for up to 5 s, but stop as soon as the user moves focus themselves,
    // so we never pull focus away from something they chose.
    const started = performance.now();
    const before = document.activeElement;
    let handle = 0;
    const tryFocus = () => {
      const active = document.activeElement;
      const userMoved =
        active !== before && active !== document.body && active?.id !== "main-content";
      if (userMoved || focusPageHeading()) return;
      if (performance.now() - started < 5000) handle = window.setTimeout(tryFocus, 50);
    };
    handle = window.setTimeout(tryFocus, 0);
    return () => window.clearTimeout(handle);
  }, [pathname]);
  return null;
}
