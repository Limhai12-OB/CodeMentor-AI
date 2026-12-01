import * as React from "react";
import { cn } from "cn";

/**
 * Native `<select>` styled like Input: fully keyboard and screen-reader accessible without a
 * custom listbox, and reliable in tests.
 */
function NativeSelect({ className, ...props }: React.ComponentProps<"select">) {
  return (
    <select
      data-slot="native-select"
      className={cn(
        // appearance-none + our own chevron: the browser's arrow looks different on every OS.
        "cm-select h-9 w-full min-w-0 cursor-pointer appearance-none rounded-lg border border-input bg-surface-1 py-1 pr-9 pl-3 text-sm text-foreground transition-colors outline-none hover:border-border-strong focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 disabled:cursor-not-allowed disabled:opacity-50 aria-invalid:border-destructive",
        className,
      )}
      {...props}
    />
  );
}

export { NativeSelect };
