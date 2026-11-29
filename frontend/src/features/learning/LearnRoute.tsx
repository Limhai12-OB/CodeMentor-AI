"use client";

import { useParams } from "next/navigation";
import { LearnPage } from "./LearnPage";

/** Reads the route parameter on the client (the page is rendered per project at request time). */
export function LearnRoute() {
  const { projectId } = useParams<{ projectId: string }>();
  return <LearnPage key={projectId} projectId={projectId} />;
}
