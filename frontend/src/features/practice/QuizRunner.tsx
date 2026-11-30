"use client";

import { ArrowLeft, ArrowRight, FileCode2, Lightbulb } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { ConfirmDialog } from "@/components/common/ConfirmDialog";
import { ErrorState } from "@/components/common/ErrorState";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { ApiError } from "@/lib/api/client";
import { cn } from "@/lib/utils";
import { codeHref } from "@/features/code/target";
import {
  MAX_ANSWER_CHARS,
  TYPE_LABEL,
  useHint,
  useQuiz,
  useSaveAnswer,
  useStartAttempt,
  useSubmitAttempt,
  type AnswerInput,
  type AttemptView,
  type QuestionView,
  type QuizView,
} from "./api";
import { resultsHref } from "./PracticePage";

const storageKey = (attemptId: string) => `codementor.attempt.${attemptId}`;

interface Saved {
  answers: Record<string, AnswerInput>;
  hints: Record<string, string>;
}

function load(attemptId: string): Saved {
  try {
    const raw = sessionStorage.getItem(storageKey(attemptId));
    if (raw) return JSON.parse(raw) as Saved;
  } catch {
    // storage unavailable or corrupt: start empty (the server keeps the answers too)
  }
  return { answers: {}, hints: {} };
}

export function answered(a: AnswerInput | undefined): boolean {
  if (!a) return false;
  if (a.text !== undefined) return a.text.trim().length > 0;
  return a.selectedIndex !== undefined || a.booleanAnswer !== undefined;
}

/**
 * S7a Quiz runner (FR-092, FR-102): starts or resumes the attempt, one question per screen with
 * progress dots, hints on request, autosave (server and session storage), a review step that lists
 * unanswered questions, and a leave guard.
 */
export function QuizRunner({ projectId, quizId }: { projectId: string; quizId: string }) {
  const quiz = useQuiz(quizId);
  const start = useStartAttempt();
  const startedFor = useRef<string | null>(null);

  useEffect(() => {
    if (quiz.data && startedFor.current !== quizId) {
      startedFor.current = quizId;
      start.mutate(quizId);
    }
  }, [quiz.data, quizId, start]);

  if (quiz.isPending) return <Skeleton className="h-96" />;
  if (quiz.isError) {
    const notReady = quiz.error instanceof ApiError && quiz.error.code === "QUIZ_NOT_READY";
    return (
      <div className="flex flex-col gap-3">
        <ErrorState
          title={notReady ? "This quiz isn't ready" : "Couldn't load the quiz"}
          error={quiz.error}
          onRetry={() => void quiz.refetch()}
        />
        <Link href={`/projects/${projectId}/practice`} className="text-sm text-primary">
          Back to Practice Lab
        </Link>
      </div>
    );
  }
  if (start.isError) return <ErrorState title="Couldn't start the attempt" error={start.error} />;
  if (!start.data) return <Skeleton className="h-96" />;
  return <Runner key={start.data.id} projectId={projectId} quiz={quiz.data} attempt={start.data} />;
}

function Runner({
  projectId,
  quiz,
  attempt,
}: {
  projectId: string;
  quiz: QuizView;
  attempt: AttemptView;
}) {
  const router = useRouter();
  const [saved, setSaved] = useState<Saved>(() => load(attempt.id));
  const [index, setIndex] = useState(0);
  const [leaving, setLeaving] = useState(false);
  const save = useSaveAnswer(attempt.id);
  const hint = useHint(attempt.id);
  const submit = useSubmitAttempt(attempt.id, projectId);
  const timers = useRef<Record<string, ReturnType<typeof setTimeout>>>({});
  const questions = quiz.questions;
  const reviewing = index === questions.length;
  const serverAnswered = new Set(
    attempt.answers.filter((a) => a.answered).map((a) => a.questionId),
  );
  const isAnswered = (q: QuestionView) =>
    saved.answers[q.id] ? answered(saved.answers[q.id]) : serverAnswered.has(q.id);
  const unanswered = questions.filter((q) => !isAnswered(q));
  const dirty = Object.keys(saved.answers).length > 0;

  useEffect(() => {
    try {
      sessionStorage.setItem(storageKey(attempt.id), JSON.stringify(saved));
    } catch {
      // storage full or unavailable: the server copy still exists
    }
  }, [attempt.id, saved]);

  // Leave guard (S7a): the browser asks before closing or reloading with unsubmitted answers.
  useEffect(() => {
    if (!dirty || submit.isSuccess) return;
    const onBeforeUnload = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener("beforeunload", onBeforeUnload);
    return () => window.removeEventListener("beforeunload", onBeforeUnload);
  }, [dirty, submit.isSuccess]);

  const setAnswer = (q: QuestionView, a: AnswerInput) => {
    setSaved((s) => ({ ...s, answers: { ...s.answers, [q.id]: a } }));
    clearTimeout(timers.current[q.id]);
    const send = () => {
      if (answered(a)) save.mutate({ questionId: q.id, answer: a });
    };
    if (a.text !== undefined) timers.current[q.id] = setTimeout(send, 600);
    else send();
  };

  const showHint = (q: QuestionView) =>
    hint.mutate(q.id, {
      onSuccess: (h) => setSaved((s) => ({ ...s, hints: { ...s.hints, [q.id]: h.hint } })),
    });

  const finish = () => {
    Object.values(timers.current).forEach(clearTimeout);
    const answers = questions
      .filter((q) => answered(saved.answers[q.id]))
      .map((q) => ({ questionId: q.id, answer: saved.answers[q.id] }));
    submit.mutate(answers, {
      onSuccess: (r) => {
        try {
          sessionStorage.removeItem(storageKey(attempt.id));
        } catch {
          // ignore
        }
        router.push(resultsHref(projectId, r.id));
      },
    });
  };

  const q = questions[index];
  return (
    <div className="flex flex-col gap-4">
      <header className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-col gap-1">
          <h1 className="text-lg font-semibold" tabIndex={-1}>
            Quiz · {reviewing ? "Review" : `Question ${index + 1} of ${questions.length}`}
          </h1>
          <nav aria-label="Questions" className="flex gap-1.5">
            {questions.map((x, i) => (
              <button
                key={x.id}
                type="button"
                onClick={() => setIndex(i)}
                aria-label={`Question ${i + 1}${isAnswered(x) ? ", answered" : ", not answered"}`}
                aria-current={i === index ? "step" : undefined}
                className={cn(
                  "size-3 rounded-full border border-border-strong",
                  isAnswered(x) && "border-primary bg-primary",
                  i === index && "ring-2 ring-primary ring-offset-2 ring-offset-background",
                )}
              />
            ))}
          </nav>
        </div>
        <Button variant="secondary" size="sm" onClick={() => setLeaving(true)}>
          Exit
        </Button>
      </header>

      {reviewing ? (
        <section aria-labelledby="review-heading" className="flex flex-col gap-3">
          <h2 id="review-heading" className="font-semibold">
            Ready to submit?
          </h2>
          {unanswered.length === 0 ? (
            <p className="text-sm">All {questions.length} questions are answered.</p>
          ) : (
            <div className="text-sm">
              <p>
                {unanswered.length} of {questions.length} question
                {unanswered.length > 1 ? "s are" : " is"} not answered (they score 0):
              </p>
              <ul className="mt-1 list-disc pl-5">
                {unanswered.map((u) => (
                  <li key={u.id}>
                    <button
                      type="button"
                      className="text-primary underline-offset-2 hover:underline"
                      onClick={() => setIndex(questions.indexOf(u))}
                    >
                      Question {questions.indexOf(u) + 1}
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          )}
          <p className="text-sm text-foreground-secondary">
            Objective answers are graded right away. Written answers are evaluated by the AI and may
            take a moment.
          </p>
          {submit.isError ? (
            <ErrorState title="Couldn't submit" error={submit.error} onRetry={finish} />
          ) : null}
          <div className="flex gap-2">
            <Button variant="secondary" onClick={() => setIndex(questions.length - 1)}>
              <ArrowLeft aria-hidden="true" /> Back
            </Button>
            <Button onClick={finish} disabled={submit.isPending}>
              {submit.isPending ? "Submitting…" : "Submit answers"}
            </Button>
          </div>
        </section>
      ) : (
        <Question
          key={q.id}
          projectId={projectId}
          question={q}
          value={saved.answers[q.id]}
          serverAnswered={serverAnswered.has(q.id)}
          onChange={(a) => setAnswer(q, a)}
          hint={saved.hints[q.id]}
          onHint={() => showHint(q)}
          hintPending={hint.isPending}
        />
      )}

      {!reviewing ? (
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={() => setIndex(index - 1)} disabled={index === 0}>
            <ArrowLeft aria-hidden="true" /> Previous
          </Button>
          <Button onClick={() => setIndex(index + 1)}>
            {index === questions.length - 1 ? "Review answers" : "Next"}{" "}
            <ArrowRight aria-hidden="true" />
          </Button>
        </div>
      ) : null}

      <ConfirmDialog
        open={leaving}
        onOpenChange={setLeaving}
        title="Leave this quiz?"
        description="Your answers so far are saved. You can come back and continue this attempt later."
        confirmLabel="Leave quiz"
        onConfirm={() => router.push(`/projects/${projectId}/practice`)}
      />
    </div>
  );
}

function Question({
  projectId,
  question: q,
  value,
  serverAnswered,
  onChange,
  hint,
  onHint,
  hintPending,
}: {
  projectId: string;
  question: QuestionView;
  value: AnswerInput | undefined;
  serverAnswered: boolean;
  onChange: (a: AnswerInput) => void;
  hint: string | undefined;
  onHint: () => void;
  hintPending: boolean;
}) {
  const promptId = `prompt-${q.id}`;
  return (
    <section aria-labelledby={promptId} className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center gap-2 text-xs">
        <Badge variant="secondary">{TYPE_LABEL[q.type] ?? q.type}</Badge>
        <Badge variant="outline">{q.difficulty.toLowerCase()}</Badge>
      </div>
      <h2 id={promptId} className="text-base font-medium whitespace-pre-wrap">
        {q.prompt}
      </h2>
      {q.excerpt ? <Excerpt projectId={projectId} excerpt={q.excerpt} /> : null}

      {q.answerFormat === "CHOICE" && q.options ? (
        <fieldset className="flex flex-col gap-2" aria-labelledby={promptId}>
          {q.options.map((o, i) => (
            <label
              key={i}
              className={cn(
                "flex cursor-pointer items-start gap-3 rounded-md border border-border p-3 text-sm hover:bg-surface-2",
                value?.selectedIndex === i && "border-primary bg-primary/5",
              )}
            >
              <input
                type="radio"
                name={`q-${q.id}`}
                className="mt-0.5 accent-[var(--color-primary)]"
                checked={value?.selectedIndex === i}
                onChange={() => onChange({ selectedIndex: i })}
              />
              <span className="whitespace-pre-wrap">{o}</span>
            </label>
          ))}
        </fieldset>
      ) : q.answerFormat === "BOOLEAN" ? (
        <fieldset className="flex gap-2" aria-labelledby={promptId}>
          {[true, false].map((b) => (
            <label
              key={String(b)}
              className={cn(
                "flex cursor-pointer items-center gap-2 rounded-md border border-border px-4 py-2 text-sm hover:bg-surface-2",
                value?.booleanAnswer === b && "border-primary bg-primary/5",
              )}
            >
              <input
                type="radio"
                name={`q-${q.id}`}
                className="accent-[var(--color-primary)]"
                checked={value?.booleanAnswer === b}
                onChange={() => onChange({ booleanAnswer: b })}
              />
              {b ? "True" : "False"}
            </label>
          ))}
        </fieldset>
      ) : (
        <div className="flex flex-col gap-1">
          <label htmlFor={`answer-${q.id}`} className="text-sm text-foreground-secondary">
            {q.type === "SHORT_ANSWER"
              ? "Answer with a word or short phrase."
              : "Explain in your own words. 2–5 sentences is enough."}
          </label>
          <textarea
            id={`answer-${q.id}`}
            rows={q.type === "SHORT_ANSWER" ? 2 : 6}
            maxLength={MAX_ANSWER_CHARS}
            value={value?.text ?? ""}
            onChange={(e) => onChange({ text: e.target.value })}
            className="rounded-md border border-border bg-surface-1 p-3 text-sm focus-visible:ring-2 focus-visible:ring-primary focus-visible:outline-none"
          />
          <span className="self-end text-xs text-foreground-secondary" aria-live="polite">
            {(value?.text ?? "").length} / {MAX_ANSWER_CHARS}
          </span>
        </div>
      )}
      {!value && serverAnswered ? (
        <p className="text-xs text-foreground-secondary">
          You answered this earlier in this attempt; answering again replaces it.
        </p>
      ) : null}

      {q.hasHint ? (
        hint ? (
          <div className="flex items-start gap-2 rounded-md bg-surface-2 p-3 text-sm" role="note">
            <Lightbulb className="mt-0.5 size-4 shrink-0 text-warning" aria-hidden="true" />
            <div>
              <p className="font-medium">Hint shown</p>
              <p>{hint}</p>
            </div>
          </div>
        ) : (
          <Button
            variant="secondary"
            size="sm"
            className="w-fit"
            onClick={onHint}
            disabled={hintPending}
          >
            <Lightbulb aria-hidden="true" /> Show hint
          </Button>
        )
      ) : null}
    </section>
  );
}

export function Excerpt({
  projectId,
  excerpt,
}: {
  projectId: string;
  excerpt: NonNullable<QuestionView["excerpt"]>;
}) {
  const lines = excerpt.code.split("\n");
  const m = excerpt.modified;
  return (
    <figure className="overflow-hidden rounded-md border border-border">
      <figcaption className="flex flex-wrap items-center justify-between gap-2 border-b border-border bg-surface-2 px-3 py-1.5 text-xs">
        <span className="font-mono">
          {excerpt.path} {excerpt.startLine}–{excerpt.endLine}
          {m ? " · modified version" : ""}
        </span>
        <Link
          href={codeHref(projectId, {
            path: excerpt.path,
            startLine: excerpt.startLine,
            endLine: excerpt.endLine,
          })}
          className="inline-flex items-center gap-1 text-primary underline-offset-2 hover:underline"
        >
          <FileCode2 className="size-3.5" aria-hidden="true" /> Open in code
        </Link>
      </figcaption>
      <pre className="overflow-x-auto bg-surface-1 py-2 font-mono text-xs leading-5">
        <code>
          {lines.map((line, i) => {
            const n = excerpt.startLine + i;
            const changed = m != null && n === m.line;
            return (
              <span key={n} className={cn("flex", changed && "bg-warning/15")}>
                <span className="w-12 shrink-0 pr-3 text-right text-foreground-secondary select-none">
                  {n}
                </span>
                <span className="pr-3 whitespace-pre">
                  {changed && m.after === "" ? (
                    <span className="text-foreground-secondary italic">(line removed)</span>
                  ) : (
                    line
                  )}
                </span>
              </span>
            );
          })}
        </code>
      </pre>
      {m ? (
        <p className="border-t border-border bg-warning/10 px-3 py-2 text-xs">
          <span className="font-semibold">Changed on line {m.line}.</span> Original:{" "}
          <code className="font-mono">{m.before}</code>
          {m.after ? (
            <>
              {" "}
              → now <code className="font-mono">{m.after}</code>
            </>
          ) : (
            " (removed)"
          )}
          . This change exists only in this question, not in your project.
        </p>
      ) : null}
    </figure>
  );
}
