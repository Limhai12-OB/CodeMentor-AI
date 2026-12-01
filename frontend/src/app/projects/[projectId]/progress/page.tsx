import type { Metadata } from "next";
import { Suspense } from "react";
import { ProgressRoute } from "@/features/progress/ProgressRoute";

export const metadata: Metadata = { title: "Progress" };

/** S8 Learning Progress. Data loads client-side. */
export default function ProgressPageRoute() {
  return (
    <Suspense>
      <ProgressRoute />
    </Suspense>
  );
}
