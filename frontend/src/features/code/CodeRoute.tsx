"use client";

import { useParams } from "next/navigation";
import { CodeWorkspace } from "./CodeWorkspace";

/** Reads the route parameter on the client (the page is rendered per project at request time). */
export function CodeRoute() {
  const { projectId } = useParams<{ projectId: string }>();
  return <CodeWorkspace key={projectId} projectId={projectId} />;
}
