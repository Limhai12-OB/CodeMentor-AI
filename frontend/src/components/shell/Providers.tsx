"use client";

import { QueryClientProvider } from "@tanstack/react-query";
import { ThemeProvider } from "next-themes";
import { useState, type ReactNode } from "react";
import { TooltipProvider } from "@/components/ui/tooltip";
import { createQueryClient } from "@/lib/query/client";

/** Client-side providers: theme (dark default), server-state cache, tooltips. */
export function Providers({ children }: { children: ReactNode }) {
  const [queryClient] = useState(createQueryClient);
  return (
    <ThemeProvider
      attribute="class"
      defaultTheme="dark"
      enableSystem
      disableTransitionOnChange
      storageKey="cm.theme"
    >
      <QueryClientProvider client={queryClient}>
        <TooltipProvider delayDuration={400}>{children}</TooltipProvider>
      </QueryClientProvider>
    </ThemeProvider>
  );
}
