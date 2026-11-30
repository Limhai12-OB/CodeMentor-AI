import type { Metadata } from "next";
import { Suspense } from "react";
import { AttemptResultsRoute } from "@/features/practice/PracticeRoutes";

export const metadata: Metadata = { title: "Quiz results" };

/** S7b Attempt results. Data loads client-side. */
export default function AttemptResultsPage() {
  return (
    <Suspense>
      <AttemptResultsRoute />
    </Suspense>
  );
}
