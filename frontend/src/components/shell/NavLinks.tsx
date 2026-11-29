"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { Suspense } from "react";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { cn } from "@/lib/utils";
import { isActive, type NavItem } from "./navigation";

interface NavLinksProps {
  items: NavItem[];
  /** Labels hidden (icon rail): show tooltips instead. */
  rail?: boolean;
  onNavigate?: () => void;
}

/**
 * Sidebar links with active state (primary-subtle background + left indicator). The links render
 * in the static shell; the active state, which needs the URL, streams in behind Suspense.
 */
export function NavLinks(props: NavLinksProps) {
  return (
    <Suspense fallback={<NavList {...props} pathname={null} />}>
      <ActiveNavList {...props} />
    </Suspense>
  );
}

function ActiveNavList(props: NavLinksProps) {
  return <NavList {...props} pathname={usePathname()} />;
}

function NavList({
  items,
  rail = false,
  onNavigate,
  pathname,
}: NavLinksProps & { pathname: string | null }) {
  return (
    <ul className="flex flex-col gap-0.5">
      {items.map((item) => {
        const active = pathname !== null && isActive(item, pathname);
        const Icon = item.icon;
        const link = (
          <Link
            href={item.href}
            onClick={onNavigate}
            aria-current={active ? "page" : undefined}
            aria-label={rail ? item.label : undefined}
            className={cn(
              "relative flex h-9 items-center gap-3 rounded-md px-2.5 text-sm font-medium transition-colors",
              active
                ? "bg-primary-subtle text-primary before:absolute before:inset-y-1.5 before:left-0 before:w-0.5 before:rounded-full before:bg-primary"
                : "text-foreground-secondary hover:bg-surface-2 hover:text-foreground",
              rail && "justify-center px-0",
            )}
          >
            <Icon className="size-5 shrink-0" aria-hidden="true" />
            {!rail ? <span className="truncate">{item.label}</span> : null}
          </Link>
        );
        return (
          <li key={item.href}>
            {rail ? (
              <Tooltip>
                <TooltipTrigger asChild>{link}</TooltipTrigger>
                <TooltipContent side="right">{item.label}</TooltipContent>
              </Tooltip>
            ) : (
              link
            )}
          </li>
        );
      })}
    </ul>
  );
}
