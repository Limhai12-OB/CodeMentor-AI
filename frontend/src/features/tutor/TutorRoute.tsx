"use client";

import { useParams } from "next/navigation";
import { TutorPage } from "./TutorPage";

export function TutorRoute() {
  const { projectId } = useParams<{ projectId: string }>();
  return <TutorPage key={projectId} projectId={projectId} />;
}
