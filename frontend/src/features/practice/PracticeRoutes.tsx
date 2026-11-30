"use client";

import { useParams } from "next/navigation";
import { AttemptResults } from "./AttemptResults";
import { PracticePage } from "./PracticePage";
import { QuizRunner } from "./QuizRunner";

/** Route parameters are read on the client (pages render per project at request time). */
export function PracticeRoute() {
  const { projectId } = useParams<{ projectId: string }>();
  return <PracticePage key={projectId} projectId={projectId} />;
}

export function QuizRunnerRoute() {
  const { projectId, quizId } = useParams<{ projectId: string; quizId: string }>();
  return <QuizRunner key={quizId} projectId={projectId} quizId={quizId} />;
}

export function AttemptResultsRoute() {
  const { projectId, attemptId } = useParams<{ projectId: string; attemptId: string }>();
  return <AttemptResults key={attemptId} projectId={projectId} attemptId={attemptId} />;
}
