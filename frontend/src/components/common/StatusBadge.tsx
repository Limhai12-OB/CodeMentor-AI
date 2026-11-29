import {
  CircleCheck,
  CircleDashed,
  CircleSlash,
  CircleX,
  LoaderCircle,
  TriangleAlert,
  type LucideIcon,
} from "lucide-react";
import { cn } from "@/lib/utils";

export type StatusKind = "success" | "warning" | "danger" | "info" | "running" | "neutral";

const STYLES: Record<StatusKind, { icon: LucideIcon; className: string; spin?: boolean }> = {
  success: { icon: CircleCheck, className: "bg-success-subtle text-success" },
  warning: { icon: TriangleAlert, className: "bg-warning-subtle text-warning" },
  danger: { icon: CircleX, className: "bg-danger-subtle text-danger" },
  info: { icon: CircleDashed, className: "bg-info-subtle text-info" },
  running: { icon: LoaderCircle, className: "bg-info-subtle text-info", spin: true },
  neutral: { icon: CircleSlash, className: "bg-surface-2 text-foreground-secondary" },
};

interface StatusBadgeProps {
  kind: StatusKind;
  label: string;
  className?: string;
}

/** Status pill: always icon + text, never colour alone (NFR-082). */
export function StatusBadge({ kind, label, className }: StatusBadgeProps) {
  const { icon: Icon, className: style, spin } = STYLES[kind];
  return (
    <span
      className={cn(
        "inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap",
        style,
        className,
      )}
    >
      <Icon className={cn("size-3.5", spin && "animate-spin")} aria-hidden="true" />
      {label}
    </span>
  );
}
