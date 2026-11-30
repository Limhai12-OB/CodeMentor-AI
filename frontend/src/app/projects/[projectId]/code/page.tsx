import type { Metadata } from "next";
import { Suspense } from "react";
import { CodeRoute } from "@/features/code/CodeRoute";

export const metadata: Metadata = { title: "Code" };

/** Code Deep Dive (S5): explorer, Monaco viewer, Explain / Chat / Info. Data loads client-side. */
export default function ProjectCodePage() {
  return (
    <Suspense>
      <CodeRoute />
    </Suspense>
  );
}
