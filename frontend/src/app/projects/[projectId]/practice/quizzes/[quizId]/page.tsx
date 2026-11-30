import type { Metadata } from "next";
import { Suspense } from "react";
import { QuizRunnerRoute } from "@/features/practice/PracticeRoutes";

export const metadata: Metadata = { title: "Quiz" };

/** S7a Quiz runner. Data loads client-side. */
export default function QuizRunnerPage() {
  return (
    <Suspense>
      <QuizRunnerRoute />
    </Suspense>
  );
}
