"use client";

import { useParams } from "next/navigation";
import { ProjectFiles } from "./ProjectFiles";

/** Reads the route parameter on the client (the page is rendered per project at request time). */
export function ProjectFilesRoute() {
  const { projectId } = useParams<{ projectId: string }>();
  return <ProjectFiles key={projectId} projectId={projectId} />;
}
