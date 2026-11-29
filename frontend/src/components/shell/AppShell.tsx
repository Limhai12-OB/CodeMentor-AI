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
    <div className="flex h-dvh overflow-hidden">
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
        <main id="main-content" tabIndex={-1} className="flex-1 overflow-y-auto focus:outline-none">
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
    // The new route may stream in a moment after the URL changes: retry for a few frames.
    let frames = 0;
    let handle = 0;
    const tryFocus = () => {
      if (!focusPageHeading() && frames++ < 30) handle = requestAnimationFrame(tryFocus);
    };
    handle = requestAnimationFrame(tryFocus);
    return () => cancelAnimationFrame(handle);
  }, [pathname]);
  return null;
}
