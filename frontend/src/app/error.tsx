"use client";

import { ErrorState } from "@/components/common/ErrorState";
import { PAGE_HEADING_ATTR } from "@/components/common/PageHeader";

/** Route-level error boundary: keeps the shell usable and offers a retry. */
export default function RouteError({ error, reset }: { error: Error; reset: () => void }) {
  return (
    <div className="mx-auto w-full max-w-[1200px] px-4 py-6 sm:px-6">
      <h1 {...{ [PAGE_HEADING_ATTR]: "" }} tabIndex={-1} className="sr-only">
        Error
      </h1>
      <ErrorState title="This page couldn't be displayed" error={error} onRetry={reset} />
    </div>
  );
}
