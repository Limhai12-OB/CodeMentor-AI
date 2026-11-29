import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

/** Marks the page's main heading; focus moves to the visible one after navigation. */
export const PAGE_HEADING_ATTR = "data-page-heading";

/**
 * Focuses the visible page heading. With Cache Components, previously visited routes stay in the
 * DOM (hidden), so the first match is not necessarily the current page.
 */
export function focusPageHeading(): boolean {
  const headings = document.querySelectorAll<HTMLElement>(`[${PAGE_HEADING_ATTR}]`);
  for (const heading of headings) {
    const visible =
      typeof heading.checkVisibility === "function"
        ? heading.checkVisibility()
        : heading.offsetParent !== null;
    if (visible) {
      heading.focus();
      return true;
    }
  }
  return false;
}

interface PageHeaderProps {
  title: ReactNode;
  description?: ReactNode;
  actions?: ReactNode;
  className?: string;
}

/**
 * Page title block. The `h1` is programmatically focusable so focus moves to it after client-side
 * navigation (UX_SPECIFICATION.md §9), announcing the new page to screen-reader users.
 */
export function PageHeader({ title, description, actions, className }: PageHeaderProps) {
  return (
    <header className={cn("flex flex-wrap items-start justify-between gap-4", className)}>
      <div className="min-w-0 space-y-1">
        <h1
          {...{ [PAGE_HEADING_ATTR]: "" }}
          tabIndex={-1}
          className="text-2xl font-semibold tracking-tight text-foreground focus:outline-none"
        >
          {title}
        </h1>
        {description ? (
          <p className="max-w-prose text-foreground-secondary">{description}</p>
        ) : null}
      </div>
      {actions ? <div className="flex shrink-0 items-center gap-2">{actions}</div> : null}
    </header>
  );
}
