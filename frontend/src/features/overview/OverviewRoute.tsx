"use client";

import { useParams } from "next/navigation";
import { OverviewPage } from "./OverviewPage";

/** Reads the route parameter on the client (the page is rendered per project at request time). */
export function OverviewRoute() {
  const { projectId } = useParams<{ projectId: string }>();
  return <OverviewPage key={projectId} projectId={projectId} />;
}
