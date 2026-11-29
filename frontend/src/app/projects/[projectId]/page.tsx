import type { Metadata } from "next";
import { Suspense } from "react";
import { OverviewRoute } from "@/features/overview/OverviewRoute";

export const metadata: Metadata = { title: "Project overview" };

/** Project Overview (S3), the project's home. Data loads client-side. */
export default function ProjectOverviewPage() {
  return (
    <Suspense>
      <OverviewRoute />
    </Suspense>
  );
}
