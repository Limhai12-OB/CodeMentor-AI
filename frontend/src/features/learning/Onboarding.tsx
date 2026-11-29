"use client";

import { useQuery } from "@tanstack/react-query";
import { Sparkles } from "lucide-react";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { api, unwrap } from "@/lib/api/client";
import { cn } from "@/lib/utils";
import type { LearnerProfile, LearnerProfileInput, Level } from "./api";

const LEVELS: { value: Level; title: string; description: string }[] = [
  {
    value: "BEGINNER",
    title: "Beginner",
    description: "New to this stack; explain the basics too.",
  },
  {
    value: "INTERMEDIATE",
    title: "Intermediate",
    description: "I know the language; show me how this project works.",
  },
  { value: "ADVANCED", title: "Advanced", description: "Skip basics; focus on design decisions." },
];
const RATINGS = [
  { value: "NONE", label: "None" },
  { value: "BASIC", label: "Basic" },
  { value: "COMFORTABLE", label: "Comfortable" },
] as const;
const GOALS = [
  "Prepare for my project defence",
  "Understand the backend",
  "Get ready to contribute",
];

/**
 * Onboarding (S4, FR-051): one short form — level, familiarity with detected technologies, an
 * optional goal and focus folders. Skippable in practice: every field has a default.
 */
export function Onboarding({
  projectId,
  profile,
  submitting,
  submitLabel,
  onSubmit,
  onCancel,
}: {
  projectId: string;
  profile: LearnerProfile;
  submitting: boolean;
  submitLabel: string;
  onSubmit: (input: LearnerProfileInput) => void;
  onCancel?: () => void;
}) {
  const [level, setLevel] = useState<Level>(profile.level);
  const [ratings, setRatings] = useState<Record<string, string>>(() => {
    const r: Record<string, string> = {};
    for (const t of profile.detectedTechnologies) r[t] = "BASIC";
    for (const f of profile.familiarity) r[f.technology] = f.rating;
    return r;
  });
  const [goal, setGoal] = useState(profile.goal ?? "");
  const [focus, setFocus] = useState<string[]>(profile.focusPaths);
  const structure = useQuery({
    queryKey: ["projects", projectId, "structure"],
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/structure", {
          params: { path: { projectId } },
          signal,
        }),
      ),
    staleTime: Infinity,
  });
  const folders = (structure.data ?? []).filter((e) => e.directory);

  return (
    <form
      className="flex max-w-3xl flex-col gap-6"
      aria-label="Learning profile"
      onSubmit={(e) => {
        e.preventDefault();
        onSubmit({
          level,
          goal: goal.trim() || undefined,
          focusPaths: focus,
          familiarity: Object.entries(ratings).map(([technology, rating]) => ({
            technology,
            rating: rating as "NONE" | "BASIC" | "COMFORTABLE",
          })),
        });
      }}
    >
      <fieldset className="flex flex-col gap-2">
        <legend className="mb-2 text-sm font-semibold">1. Your experience level</legend>
        <div role="radiogroup" aria-label="Experience level" className="grid gap-2 sm:grid-cols-3">
          {LEVELS.map((l) => (
            <button
              key={l.value}
              type="button"
              role="radio"
              aria-checked={level === l.value}
              onClick={() => setLevel(l.value)}
              className={cn(
                "rounded-lg border p-3 text-left text-sm",
                level === l.value
                  ? "border-primary ring-1 ring-primary"
                  : "border-border hover:border-border-strong",
              )}
            >
              <span className="block font-medium">{l.title}</span>
              <span className="text-foreground-secondary">{l.description}</span>
            </button>
          ))}
        </div>
      </fieldset>

      {profile.detectedTechnologies.length > 0 ? (
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-2 text-sm font-semibold">
            2. How familiar are you with these?
          </legend>
          <p className="text-xs text-foreground-secondary">
            Topics about technologies you know well are marked optional.
          </p>
          <ul className="flex flex-col gap-2">
            {profile.detectedTechnologies.map((t) => (
              <li key={t} className="flex flex-wrap items-center justify-between gap-2">
                <span className="text-sm">{t}</span>
                <div
                  role="radiogroup"
                  aria-label={`Familiarity with ${t}`}
                  className="inline-flex rounded-md border border-border p-0.5"
                >
                  {RATINGS.map((r) => (
                    <button
                      key={r.value}
                      type="button"
                      role="radio"
                      aria-checked={ratings[t] === r.value}
                      onClick={() => setRatings((s) => ({ ...s, [t]: r.value }))}
                      className={cn(
                        "rounded px-2.5 py-1 text-xs",
                        ratings[t] === r.value
                          ? "bg-surface-2 font-medium text-foreground"
                          : "text-foreground-secondary",
                      )}
                    >
                      {r.label}
                    </button>
                  ))}
                </div>
              </li>
            ))}
          </ul>
        </fieldset>
      ) : null}

      <div className="flex flex-col gap-2">
        <Label htmlFor="learning-goal" className="text-sm font-semibold">
          3. Your goal (optional)
        </Label>
        <Input
          id="learning-goal"
          value={goal}
          maxLength={300}
          onChange={(e) => setGoal(e.target.value)}
          placeholder="What do you want to get out of this?"
        />
        <div className="flex flex-wrap gap-2">
          {GOALS.map((g) => (
            <button
              key={g}
              type="button"
              onClick={() => setGoal(g)}
              className="rounded-full border border-border px-2.5 py-0.5 text-xs text-foreground-secondary hover:border-primary hover:text-foreground"
            >
              {g}
            </button>
          ))}
        </div>
      </div>

      {folders.length > 0 ? (
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-2 text-sm font-semibold">4. Focus area (optional)</legend>
          <p className="text-xs text-foreground-secondary">
            Topics with code in these folders come first.
          </p>
          <ul className="flex flex-col gap-1">
            {folders.map((f) => {
              const value = `${f.path}/`;
              const id = `focus-${f.path}`;
              return (
                <li key={f.path} className="flex items-center gap-2 text-sm">
                  <input
                    id={id}
                    type="checkbox"
                    checked={focus.includes(value)}
                    onChange={(e) =>
                      setFocus((s) =>
                        e.target.checked ? [...s, value] : s.filter((x) => x !== value),
                      )
                    }
                  />
                  <label htmlFor={id} className="font-mono text-xs">
                    {f.path}/
                  </label>
                  <span className="text-xs text-foreground-secondary">{f.files} files</span>
                </li>
              );
            })}
          </ul>
        </fieldset>
      ) : null}

      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={submitting}>
          <Sparkles aria-hidden="true" /> {submitLabel}
        </Button>
        {onCancel ? (
          <Button type="button" variant="ghost" onClick={onCancel}>
            Cancel
          </Button>
        ) : null}
      </div>
    </form>
  );
}
