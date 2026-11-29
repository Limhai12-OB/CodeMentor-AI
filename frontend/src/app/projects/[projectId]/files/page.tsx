import type { Metadata } from "next";
import { Suspense } from "react";
import { ProjectFilesRoute } from "@/features/projects/ProjectFilesRoute";

export const metadata: Metadata = { title: "Project files" };

/** Project IDs exist only in the local database: rendered per request, data loads client-side. */
export default function ProjectFilesPage() {
  return (
    <Suspense>
      <ProjectFilesRoute />
    </Suspense>
  );
}
