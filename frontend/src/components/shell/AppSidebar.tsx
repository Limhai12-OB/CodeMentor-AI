"use client";

import { PanelLeftClose, PanelLeftOpen } from "lucide-react";
import Link from "next/link";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { BrandMark } from "./BrandMark";
import { NavLinks } from "./NavLinks";
import { PRIMARY_NAV, SECONDARY_NAV } from "./navigation";
import { useMediaQuery } from "./useMediaQuery";
import { useSidebarPreference } from "./useSidebarPreference";

/**
 * Desktop sidebar (UX_SPECIFICATION.md §3.1, §8): hidden below 1024 px (drawer instead), icon rail
 * from 1024 px, expanded from 1280 px unless the user collapsed it.
 */
export function AppSidebar() {
  const [collapsed, setCollapsed] = useSidebarPreference();
  const isXl = useMediaQuery("(min-width: 1280px)");
  const rail = !isXl || collapsed;

  return (
    <aside
      aria-label="Primary"
      data-rail={rail}
      className={cn(
        "hidden shrink-0 flex-col border-r border-border bg-sidebar transition-[width] duration-200 ease-(--ease-standard) lg:flex",
        rail ? "w-14" : "w-60",
      )}
    >
      <div
        className={cn(
          "flex h-12 items-center border-b border-border",
          rail ? "justify-center" : "justify-between px-3",
        )}
      >
        <Link
          href="/"
          className="flex items-center gap-2 rounded-md font-semibold text-foreground"
          aria-label="CodeMentor home"
        >
          <BrandMark />
          {!rail ? <span>CodeMentor</span> : null}
        </Link>
        {isXl && !rail ? (
          <Button
            variant="ghost"
            size="icon-sm"
            aria-label="Collapse sidebar"
            onClick={() => setCollapsed(true)}
          >
            <PanelLeftClose aria-hidden="true" />
          </Button>
        ) : null}
      </div>

      <nav aria-label="Main" className="flex flex-1 flex-col justify-between gap-4 p-2">
        <NavLinks items={PRIMARY_NAV} rail={rail} />
        <div className="flex flex-col gap-2">
          <NavLinks items={SECONDARY_NAV} rail={rail} />
          {isXl && rail ? (
            <Button
              variant="ghost"
              size="icon"
              className="self-center"
              aria-label="Expand sidebar"
              onClick={() => setCollapsed(false)}
            >
              <PanelLeftOpen aria-hidden="true" />
            </Button>
          ) : null}
        </div>
      </nav>
    </aside>
  );
}
