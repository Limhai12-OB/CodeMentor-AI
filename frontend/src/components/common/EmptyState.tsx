import type { LucideIcon } from "lucide-react";
import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

interface EmptyStateProps {
  icon: LucideIcon;
  title: string;
  description: ReactNode;
  /** Primary next action (DESIGN_SYSTEM §3.2): never a placeholder for an unbuilt feature. */
  action?: ReactNode;
  secondary?: ReactNode;
  className?: string;
}

/** Standard empty state: icon, title, one-sentence explanation, next action. */
export function EmptyState({
  icon: Icon,
  title,
  description,
  action,
  secondary,
  className,
}: EmptyStateProps) {
  return (
    <div
      className={cn(
        "flex flex-col items-center justify-center gap-3 rounded-xl border border-border bg-surface-1 px-6 py-12 text-center shadow-card",
        className,
      )}
    >
      <span className="grid size-12 place-items-center rounded-full bg-primary-subtle ring-1 ring-primary/20">
        <Icon className="size-6 text-primary" aria-hidden="true" />
      </span>
      <div className="space-y-1">
        <h2 className="text-lg font-semibold text-foreground">{title}</h2>
        <p className="max-w-prose text-foreground-secondary">{description}</p>
      </div>
      {action ? <div className="mt-1 flex flex-wrap justify-center gap-2">{action}</div> : null}
      {secondary ? <div className="text-sm text-foreground-muted">{secondary}</div> : null}
    </div>
  );
}
