"use client";

import { useParams, useSearchParams } from "next/navigation";
import { ProjectFiles } from "./ProjectFiles";

/**
 * Reads the route parameter on the client (the page is rendered per project at request time).
 * `?path=…&from=…&to=…` opens a file with a line range marked (links from Search).
 */
export function ProjectFilesRoute() {
  const { projectId } = useParams<{ projectId: string }>();
  const params = useSearchParams();
  const line = (name: string) => {
    const n = Number(params.get(name));
    return Number.isInteger(n) && n > 0 ? n : null;
  };
  const path = params.get("path");
  return (
    <ProjectFiles
      key={`${projectId}:${path ?? ""}:${params.get("from") ?? ""}`}
      projectId={projectId}
      initialPath={path}
      range={{ from: line("from"), to: line("to") }}
    />
  );
}
