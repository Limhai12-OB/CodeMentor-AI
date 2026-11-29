import { Sparkles } from "lucide-react";
import { cn } from "@/lib/utils";

interface AiLabelProps {
  model: string;
  fallback?: boolean;
  className?: string;
}

/** Marks AI-generated content and names the model (NFR-062, DESIGN_SYSTEM §3.3). */
export function AiLabel({ model, fallback, className }: AiLabelProps) {
  return (
    <span className={cn("inline-flex items-center gap-1 text-xs font-medium text-ai", className)}>
      <Sparkles className="size-3.5" aria-hidden="true" />
      <span>
        AI-generated · {model}
        {fallback ? " (fallback model)" : ""}
      </span>
    </span>
  );
}
