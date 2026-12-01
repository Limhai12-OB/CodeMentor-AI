"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { cn } from "@/lib/utils";

/** Sections of a project that exist today (no placeholders for later phases). */
const SECTIONS = [
  { segment: "", label: "Overview" },
  { segment: "learn", label: "Learn" },
  { segment: "practice", label: "Practice" },
  { segment: "progress", label: "Progress" },
  { segment: "code", label: "Code" },
  { segment: "search", label: "Search" },
  { segment: "tutor", label: "Tutor" },
];

export function ProjectNav({ projectId }: { projectId: string }) {
  const pathname = usePathname();
  return (
    <nav aria-label="Project sections" className="flex gap-1 border-b border-border">
      {SECTIONS.map((s) => {
        const href = s.segment ? `/projects/${projectId}/${s.segment}` : `/projects/${projectId}`;
        const active = pathname === href || (s.segment !== "" && pathname.startsWith(href + "/"));
        return (
          <Link
            key={s.segment}
            href={href}
            aria-current={active ? "page" : undefined}
            className={cn(
              "-mb-px border-b-2 px-3 py-2 text-sm",
              active
                ? "border-primary font-medium text-foreground"
                : "border-transparent text-foreground-secondary hover:text-foreground",
            )}
          >
            {s.label}
          </Link>
        );
      })}
    </nav>
  );
}
