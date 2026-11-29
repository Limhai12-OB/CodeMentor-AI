import type { Metadata } from "next";
import { Suspense } from "react";
import { LearnRoute } from "@/features/learning/LearnRoute";

export const metadata: Metadata = { title: "Learn" };

/** Learning path (S4): onboarding, generation, Learning Map. Data loads client-side. */
export default function ProjectLearnPage() {
  return (
    <Suspense>
      <LearnRoute />
    </Suspense>
  );
}
