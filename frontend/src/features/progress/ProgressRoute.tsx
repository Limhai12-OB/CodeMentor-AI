"use client";

import { useParams } from "next/navigation";
import { ProgressPage } from "./ProgressPage";

/** Route parameters are read on the client (pages render per project at request time). */
export function ProgressRoute() {
  const { projectId } = useParams<{ projectId: string }>();
  return <ProgressPage key={projectId} projectId={projectId} />;
}
