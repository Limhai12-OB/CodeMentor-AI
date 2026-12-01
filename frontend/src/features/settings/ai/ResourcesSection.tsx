"use client";

import { useId, useState } from "react";
import { QueryState } from "@/components/common/QueryState";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { NativeSelect } from "@/components/ui/native-select";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { Skeleton } from "@/components/ui/skeleton";
import {
  isVersionConflict,
  useRuntime,
  useUpdateRuntime,
  type RuntimeSettings,
} from "@/features/ai/api";
import { SaveFeedback, SettingsSection } from "./SettingsSection";

const MODES: { value: RuntimeSettings["memoryMode"]; label: string; description: string }[] = [
  {
    value: "BALANCED",
    label: "Balanced",
    description: "Keeps one chat model plus the embedding model loaded. Recommended for 16 GB.",
  },
  {
    value: "LOW_MEMORY",
    label: "Low memory",
    description:
      "Unloads models a minute after use. Uses the least memory; first responses are slower.",
  },
  {
    value: "PERFORMANCE",
    label: "Performance",
    description:
      "Keeps models loaded for 10 minutes and never unloads them early. Needs more memory.",
  },
];

const KEEP_ALIVE = [
  { value: "1m", label: "1 minute" },
  { value: "5m", label: "5 minutes" },
  { value: "10m", label: "10 minutes" },
  { value: "30m", label: "30 minutes" },
  { value: "1h", label: "1 hour" },
];

/** S9 › Resources (FR-137, FR-138): memory mode, keep-alive and concurrency. */
export function ResourcesSection() {
  const runtime = useRuntime();
  // Owned here so the result survives the form remounting with the saved version.
  const save = useUpdateRuntime();
  return (
    <SettingsSection
      id="resources"
      title="Resources"
      description="How much memory local AI may use. Settings apply to the next request."
    >
      <QueryState
        query={runtime}
        loading={<Skeleton className="h-32 w-full" />}
        errorTitle="Couldn't load resource settings"
      >
        {(data) => <ResourcesForm key={data.version} runtime={data} save={save} />}
      </QueryState>
    </SettingsSection>
  );
}

function ResourcesForm({
  runtime,
  save,
}: {
  runtime: RuntimeSettings;
  save: ReturnType<typeof useUpdateRuntime>;
}) {
  const keepAliveId = useId();
  const concurrencyId = useId();
  const modeLabelId = useId();
  const [mode, setMode] = useState(runtime.memoryMode);
  const [keepAlive, setKeepAlive] = useState(runtime.keepAlive);
  const [concurrency, setConcurrency] = useState(runtime.maxConcurrentGenerations);
  const [coachNotes, setCoachNotes] = useState(runtime.coachNotesEnabled);
  const coachId = useId();
  const keepAliveOptions = KEEP_ALIVE.some((k) => k.value === runtime.keepAlive)
    ? KEEP_ALIVE
    : [{ value: runtime.keepAlive, label: runtime.keepAlive }, ...KEEP_ALIVE];

  return (
    <form
      className="space-y-5"
      onSubmit={(e) => {
        e.preventDefault();
        save.mutate({
          version: runtime.version,
          runtime: {
            memoryMode: mode,
            keepAlive,
            maxConcurrentGenerations: concurrency,
            memoryCeilingBytes: runtime.memoryCeilingBytes,
            thinkingAllowanceTokens: runtime.thinkingAllowanceTokens,
            warmOnOpen: runtime.warmOnOpen,
            prefetchNextLesson: runtime.prefetchNextLesson,
            showThinking: runtime.showThinking,
            coachNotesEnabled: coachNotes,
          },
        });
      }}
    >
      <fieldset className="space-y-2">
        <legend id={modeLabelId} className="text-sm font-medium">
          Memory mode
        </legend>
        <RadioGroup
          aria-labelledby={modeLabelId}
          value={mode}
          onValueChange={(v) => setMode(v as RuntimeSettings["memoryMode"])}
        >
          {MODES.map((m) => (
            <div key={m.value} className="flex items-start gap-2">
              <RadioGroupItem value={m.value} id={`${modeLabelId}-${m.value}`} className="mt-0.5" />
              <Label
                htmlFor={`${modeLabelId}-${m.value}`}
                className="flex flex-col items-start gap-0.5"
              >
                <span>{m.label}</span>
                <span className="text-xs font-normal text-foreground-secondary">
                  {m.description}
                </span>
              </Label>
            </div>
          ))}
        </RadioGroup>
      </fieldset>

      <div className="flex flex-wrap gap-6">
        <div className="space-y-1.5">
          <Label htmlFor={keepAliveId}>Keep models loaded for</Label>
          <NativeSelect
            id={keepAliveId}
            value={keepAlive}
            disabled={mode !== "BALANCED"}
            onChange={(e) => setKeepAlive(e.target.value)}
            className="w-40"
          >
            {keepAliveOptions.map((k) => (
              <option key={k.value} value={k.value}>
                {k.label}
              </option>
            ))}
          </NativeSelect>
          {mode !== "BALANCED" ? (
            <p className="text-xs text-foreground-muted">Set by the memory mode.</p>
          ) : null}
        </div>
        <div className="space-y-1.5">
          <Label htmlFor={concurrencyId}>Concurrent generations</Label>
          <NativeSelect
            id={concurrencyId}
            value={concurrency}
            onChange={(e) => setConcurrency(Number(e.target.value))}
            className="w-24"
          >
            {[1, 2, 3, 4].map((n) => (
              <option key={n} value={n}>
                {n}
              </option>
            ))}
          </NativeSelect>
          {concurrency > 1 ? (
            <p className="max-w-64 text-xs text-warning">
              More than one at a time can exceed the memory of a 16 GB computer.
            </p>
          ) : null}
        </div>
      </div>

      <div className="flex items-start gap-2">
        <input
          id={coachId}
          type="checkbox"
          checked={coachNotes}
          onChange={(e) => setCoachNotes(e.target.checked)}
          className="mt-0.5 size-4 accent-primary"
        />
        <Label htmlFor={coachId} className="flex flex-col items-start gap-0.5">
          <span>Coach notes on recommendations</span>
          <span className="text-xs font-normal text-foreground-secondary">
            A one-sentence study tip written by the quick-task model from your recommendations. Off
            by default: it adds a model call and can be wrong.
          </span>
        </Label>
      </div>

      <div className="flex items-center gap-3">
        <Button type="submit" loading={save.isPending}>
          Save
        </Button>
        <SaveFeedback
          saved={save.isSuccess}
          error={
            isVersionConflict(save.error)
              ? new Error("These settings changed in another tab. Reload the page and try again.")
              : save.error
          }
          warnings={save.data?.warnings}
        />
      </div>
    </form>
  );
}
