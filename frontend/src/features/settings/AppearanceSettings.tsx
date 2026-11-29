"use client";

import { useTheme } from "next-themes";
import { PageHeader } from "@/components/common/PageHeader";
import { THEME_OPTIONS, useHydrated } from "@/components/shell/ThemeToggle";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { cn } from "@/lib/utils";

const DESCRIPTIONS: Record<string, string> = {
  dark: "Graphite: the default, tuned for long coding sessions.",
  light: "Paper: high-contrast light theme.",
  system: "Follow your operating system setting.",
};

/** Settings › Appearance (FR-156). The choice is stored in this browser. */
export function AppearanceSettings() {
  const { theme, setTheme } = useTheme();
  const hydrated = useHydrated();

  return (
    <div className="space-y-6">
      <PageHeader title="Appearance" description="Choose how CodeMentor looks on this device." />
      <section aria-labelledby="theme-heading" className="space-y-3">
        <h2 id="theme-heading" className="text-lg font-semibold">
          Theme
        </h2>
        <RadioGroup
          value={hydrated ? (theme ?? "dark") : ""}
          onValueChange={setTheme}
          className="grid gap-3 sm:grid-cols-3"
          aria-labelledby="theme-heading"
        >
          {THEME_OPTIONS.map(({ value, label, icon: Icon }) => {
            const id = `theme-${value}`;
            const selected = hydrated && theme === value;
            return (
              <Label
                key={value}
                htmlFor={id}
                className={cn(
                  "flex cursor-pointer items-start gap-3 rounded-lg border bg-surface-1 p-3 font-normal",
                  selected ? "border-primary" : "border-border hover:border-border-strong",
                )}
              >
                <RadioGroupItem id={id} value={value} className="mt-0.5" />
                <span className="space-y-1">
                  <span className="flex items-center gap-1.5 font-medium text-foreground">
                    <Icon className="size-4" aria-hidden="true" />
                    {label}
                  </span>
                  <span className="block text-sm text-foreground-secondary">
                    {DESCRIPTIONS[value]}
                  </span>
                </span>
              </Label>
            );
          })}
        </RadioGroup>
      </section>
    </div>
  );
}
