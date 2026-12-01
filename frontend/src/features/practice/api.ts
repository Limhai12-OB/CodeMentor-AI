"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, unwrap, type Schemas } from "@/lib/api/client";
import { queryKeys } from "@/lib/query/client";

export type QuizSummary = Schemas["QuizSummary"];
export type QuizView = Schemas["QuizView"];
export type QuestionView = Schemas["QuestionView"];
export type AttemptView = Schemas["AttemptView"];
export type AttemptResult = Schemas["AttemptResult"];
export type AnswerResult = Schemas["AnswerResult"];
export type AnswerInput = Schemas["AnswerInput"];
export type AttemptSummary = Schemas["AttemptSummary"];
export type QuestionType =
  "MCQ" | "TRUE_FALSE" | "CODE_READING" | "EXPLANATION" | "SHORT_ANSWER" | "DEBUGGING";

export const TYPE_LABEL: Record<string, string> = {
  MCQ: "Multiple choice",
  TRUE_FALSE: "True / false",
  CODE_READING: "Code reading",
  EXPLANATION: "Explain",
  SHORT_ANSWER: "Short answer",
  DEBUGGING: "Debugging",
};

/** Longest written answer the server accepts (GradingRules.MAX_ANSWER_CHARS). */
export const MAX_ANSWER_CHARS = 2000;

export const practiceKeys = {
  topicQuizzes: (topicId: string) => ["topics", topicId, "quizzes"] as const,
  quiz: (quizId: string) => ["quizzes", quizId] as const,
  attempt: (attemptId: string) => ["attempts", attemptId] as const,
  history: (projectId: string) => ["projects", projectId, "attempts"] as const,
};

export function useTopicQuizzes(topicId: string) {
  return useQuery({
    queryKey: practiceKeys.topicQuizzes(topicId),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/topics/{topicId}/quizzes", { params: { path: { topicId } }, signal }),
      ),
  });
}

export function useQuiz(quizId: string) {
  return useQuery({
    queryKey: practiceKeys.quiz(quizId),
    queryFn: ({ signal }) =>
      unwrap(api.GET("/api/v1/quizzes/{quizId}", { params: { path: { quizId } }, signal })),
    enabled: quizId !== "",
    retry: false,
  });
}

export function useAttempt(attemptId: string) {
  return useQuery({
    queryKey: practiceKeys.attempt(attemptId),
    queryFn: ({ signal }) =>
      unwrap(api.GET("/api/v1/attempts/{attemptId}", { params: { path: { attemptId } }, signal })),
  });
}

export function useAttemptHistory(projectId: string, size = 5) {
  return useQuery({
    queryKey: [...practiceKeys.history(projectId), size],
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/attempts", {
          params: { path: { projectId }, query: { page: 0, size } },
          signal,
        }),
      ),
  });
}

/** FR-099: starts a quiz on the learner's weak concepts across topics (GENERATE_QUIZ job). */
export function useCreateWeakAreasQuiz(projectId: string) {
  return useMutation({
    mutationFn: (input: { questionCount?: number }) =>
      unwrap(
        api.POST("/api/v1/projects/{projectId}/quizzes/weak-areas", {
          params: { path: { projectId } },
          body: input,
        }),
      ),
  });
}

/** Starts quiz generation for a topic (GENERATE_QUIZ job). */
export function useCreateQuiz(topicId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: { questionCount?: number }) =>
      unwrap(
        api.POST("/api/v1/topics/{topicId}/quizzes", {
          params: { path: { topicId } },
          body: input,
        }),
      ),
    onSuccess: () =>
      void client.invalidateQueries({ queryKey: practiceKeys.topicQuizzes(topicId) }),
  });
}

/** Starts an attempt, or resumes the one in progress (server returns 200 then). */
export function useStartAttempt() {
  return useMutation({
    mutationFn: (quizId: string) =>
      unwrap(api.POST("/api/v1/quizzes/{quizId}/attempts", { params: { path: { quizId } } })),
  });
}

export function useSaveAnswer(attemptId: string) {
  return useMutation({
    mutationFn: ({ questionId, answer }: { questionId: string; answer: AnswerInput }) =>
      unwrap(
        api.PUT("/api/v1/attempts/{attemptId}/answers/{questionId}", {
          params: { path: { attemptId, questionId } },
          body: answer,
        }),
      ),
  });
}

export function useHint(attemptId: string) {
  return useMutation({
    mutationFn: (questionId: string) =>
      unwrap(
        api.POST("/api/v1/attempts/{attemptId}/questions/{questionId}/hint", {
          params: { path: { attemptId, questionId } },
        }),
      ),
  });
}

export function useSubmitAttempt(attemptId: string, projectId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (answers: { questionId: string; answer: AnswerInput }[]) =>
      unwrap(
        api.POST("/api/v1/attempts/{attemptId}/submit", {
          params: { path: { attemptId } },
          body: {
            answers: answers.map((a) => ({
              questionId: a.questionId,
              selectedIndex: a.answer.selectedIndex ?? null,
              booleanAnswer: a.answer.booleanAnswer ?? null,
              text: a.answer.text ?? null,
            })),
          },
        }),
      ),
    onSuccess: (result) => {
      client.setQueryData(practiceKeys.attempt(attemptId), result);
      void client.invalidateQueries({ queryKey: practiceKeys.history(projectId) });
      void client.invalidateQueries({ queryKey: queryKeys.projects.activePath(projectId) });
    },
  });
}

export function useEvaluate(attemptId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (scope: "PENDING" | "ALL_FREE_TEXT") =>
      unwrap(
        api.POST("/api/v1/attempts/{attemptId}/evaluate", {
          params: { path: { attemptId } },
          body: { scope },
        }),
      ),
    onSuccess: () => void client.invalidateQueries({ queryKey: practiceKeys.attempt(attemptId) }),
  });
}

export function useDispute(attemptId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: async ({
      questionId,
      disputed,
      reason,
    }: {
      questionId: string;
      disputed: boolean;
      reason?: string;
    }) =>
      disputed
        ? unwrap(
            api.POST("/api/v1/attempts/{attemptId}/answers/{questionId}/dispute", {
              params: { path: { attemptId, questionId } },
              body: reason ? { reason } : {},
            }),
          )
        : unwrap(
            api.DELETE("/api/v1/attempts/{attemptId}/answers/{questionId}/dispute", {
              params: { path: { attemptId, questionId } },
            }),
          ),
    onSuccess: () => void client.invalidateQueries({ queryKey: practiceKeys.attempt(attemptId) }),
  });
}

/** "3 of 4 correct" style wording for objective results. */
export function objectiveLabel(o: { correct: number; total: number }): string {
  return `${o.correct} of ${o.total} correct`;
}

export function percent(score: number | null | undefined): string | null {
  return score == null ? null : `${Math.round(score * 100)}%`;
}
