"use client";

import {
  BarChart3,
  Code2,
  FlaskConical,
  LayoutGrid,
  MessagesSquare,
  Route,
  Search,
  type LucideIcon,
} from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { cn } from "@/lib/utils";

/** Sections of a project that exist today (no placeholders for later phases). */
const SECTIONS: { segment: string; label: string; icon: LucideIcon }[] = [
  { segment: "", label: "Overview", icon: LayoutGrid },
  { segment: "learn", label: "Learn", icon: Route },
  { segment: "practice", label: "Practice", icon: FlaskConical },
  { segment: "progress", label: "Progress", icon: BarChart3 },
  { segment: "code", label: "Code", icon: Code2 },
  { segment: "search", label: "Search", icon: Search },
  { segment: "tutor", label: "Tutor", icon: MessagesSquare },
];

export function ProjectNav({ projectId }: { projectId: string }) {
  const pathname = usePathname();
  return (
    <nav
      aria-label="Project sections"
      className="-mx-1 flex gap-1 overflow-x-auto border-b border-border px-1"
    >
      {SECTIONS.map((s) => {
        const href = s.segment ? `/projects/${projectId}/${s.segment}` : `/projects/${projectId}`;
        const active = pathname === href || (s.segment !== "" && pathname.startsWith(href + "/"));
        const Icon = s.icon;
        return (
          <Link
            key={s.segment}
            href={href}
            aria-current={active ? "page" : undefined}
            className={cn(
              "group relative -mb-px flex shrink-0 items-center gap-2 border-b-2 px-3 pt-1.5 pb-2.5 text-sm transition-colors",
              active
                ? "border-primary font-medium text-foreground"
                : "border-transparent text-foreground-secondary hover:border-border-strong hover:text-foreground",
            )}
          >
            <Icon
              aria-hidden="true"
              className={cn(
                "size-4",
                active ? "text-primary" : "text-foreground-muted group-hover:text-foreground",
              )}
            />
            {s.label}
          </Link>
        );
      })}
    </nav>
  );
}
