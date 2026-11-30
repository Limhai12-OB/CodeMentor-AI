"use client";

import { useParams } from "next/navigation";
import { LessonPage } from "./LessonPage";

export function LessonRoute() {
  const { projectId, topicId } = useParams<{ projectId: string; topicId: string }>();
  return <LessonPage key={topicId} projectId={projectId} topicId={topicId} />;
}
