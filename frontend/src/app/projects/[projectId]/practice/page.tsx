import type { Metadata } from "next";
import { Suspense } from "react";
import { PracticeRoute } from "@/features/practice/PracticeRoutes";

export const metadata: Metadata = { title: "Practice Lab" };

/** S7 Practice home. Data loads client-side. */
export default function PracticeHomePage() {
  return (
    <Suspense>
      <PracticeRoute />
    </Suspense>
  );
}
