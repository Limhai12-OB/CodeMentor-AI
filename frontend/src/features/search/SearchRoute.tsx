"use client";

import { useParams } from "next/navigation";
import { SearchPage } from "./SearchPage";

/** Reads the route parameter on the client (the page is rendered per project at request time). */
export function SearchRoute() {
  const { projectId } = useParams<{ projectId: string }>();
  return <SearchPage key={projectId} projectId={projectId} />;
}
