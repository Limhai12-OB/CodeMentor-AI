"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { cn } from "@/lib/utils";

/** Settings sections (SCREEN_SPECIFICATION.md S9). */
const SECTIONS = [
  { href: "/settings/ai", label: "AI & models" },
  { href: "/settings/privacy", label: "Privacy & data" },
  { href: "/settings/appearance", label: "Appearance" },
  { href: "/settings/about", label: "About" },
];

export function SettingsNav() {
  const pathname = usePathname();
  return (
    <nav aria-label="Settings" className="md:w-48 md:shrink-0">
      <ul className="flex gap-1 md:flex-col">
        {SECTIONS.map((s) => {
          const active = pathname === s.href;
          return (
            <li key={s.href}>
              <Link
                href={s.href}
                aria-current={active ? "page" : undefined}
                className={cn(
                  "block rounded-md px-3 py-1.5 text-sm font-medium",
                  active
                    ? "bg-primary-subtle text-primary"
                    : "text-foreground-secondary hover:bg-surface-2 hover:text-foreground",
                )}
              >
                {s.label}
              </Link>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}
