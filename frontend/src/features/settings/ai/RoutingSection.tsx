"use client";

import { useId, useState } from "react";
import { ConfirmDialog } from "@/components/common/ConfirmDialog";
import { CopyCommand } from "@/components/common/CopyCommand";
import { QueryState } from "@/components/common/QueryState";
import { StatusBadge, type StatusKind } from "@/components/common/StatusBadge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { NativeSelect } from "@/components/ui/native-select";
import { Skeleton } from "@/components/ui/skeleton";
import {
  isVersionConflict,
  useModels,
  useResetAiSettings,
  useRouting,
  useUpdateRoute,
  type ModelInfo,
  type ModelRoute,
  type ModelRouteInput,
} from "@/features/ai/api";
import { SaveFeedback, SettingsSection } from "./SettingsSection";

const STATUS: Record<ModelRoute["status"], { kind: StatusKind; label: string }> = {
  OK: { kind: "success", label: "Installed" },
  FALLBACK: { kind: "warning", label: "Using fallback" },
  MISSING: { kind: "danger", label: "Not installed" },
  INCOMPATIBLE: { kind: "danger", label: "Not suitable" },
};

/** The editable part of a route (request fields that are null are simply omitted). */
const toInput = (r: ModelRoute): ModelRouteInput => ({
  taskType: r.taskType,
  model: r.model,
  fallbackModel: r.fallbackModel ?? undefined,
  temperature: r.temperature ?? undefined,
  numCtx: r.numCtx ?? undefined,
  numPredict: r.numPredict ?? undefined,
  seed: r.seed ?? undefined,
  think: r.think ?? undefined,
});

/** S9 › Model routing (FR-133): which installed model handles each task. */
export function RoutingSection() {
  const routing = useRouting();
  const models = useModels();
  const reset = useResetAiSettings();
  const [resetOpen, setResetOpen] = useState(false);

  return (
    <SettingsSection
      id="routing"
      title="Model routing"
      description="Only installed models that can do the task are offered. Embeddings can't use a fallback."
      actions={
        <Button
          variant="ghost"
          size="sm"
          onClick={() => setResetOpen(true)}
          loading={reset.isPending}
        >
          Reset defaults
        </Button>
      }
    >
      <QueryState
        query={routing}
        loading={<Skeleton className="h-40 w-full" />}
        errorTitle="Couldn't load model routing"
      >
        {(data) => (
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead>
                <tr className="text-left text-xs text-foreground-muted">
                  <th scope="col" className="pb-2 font-medium">
                    Task
                  </th>
                  <th scope="col" className="pb-2 font-medium">
                    Model
                  </th>
                  <th scope="col" className="pb-2 font-medium">
                    Fallback
                  </th>
                  <th scope="col" className="pb-2 font-medium">
                    Status
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {data.routes.map((r) => (
                  <RouteRow
                    key={`${r.taskType}-${data.version}`}
                    route={r}
                    version={data.version}
                    models={models.data ?? []}
                  />
                ))}
              </tbody>
            </table>
          </div>
        )}
      </QueryState>
      {reset.isError ? (
        <p role="alert" className="mt-2 text-sm text-danger">
          {reset.error.message}
        </p>
      ) : null}
      <ConfirmDialog
        open={resetOpen}
        onOpenChange={setResetOpen}
        title="Restore default AI settings?"
        description={
          <p>
            The Ollama address, model routing and resource settings return to their defaults. Your
            projects and learning data aren&apos;t affected.
          </p>
        }
        confirmLabel="Restore defaults"
        onConfirm={() => {
          setResetOpen(false);
          reset.mutate();
        }}
      />
    </SettingsSection>
  );
}

function RouteRow({
  route,
  version,
  models,
}: {
  route: ModelRoute;
  version: number;
  models: ModelInfo[];
}) {
  const embedding = route.taskType === "EMBEDDING";
  const modelSelectId = useId();
  const fallbackSelectId = useId();
  const save = useUpdateRoute();
  const [pendingEmbedding, setPendingEmbedding] = useState<string | null>(null);

  const compatible = models.filter((m) =>
    embedding ? m.capabilities.includes("embedding") : m.capabilities.includes("completion"),
  );
  const names = compatible.map((m) => m.name);
  // Keep the current value selectable even when it isn't installed (shown as missing).
  const options = names.includes(route.model) ? names : [route.model, ...names];
  const status = STATUS[route.status];
  const selectedModel = models.find((m) => m.name === route.model);

  const submit = (patch: Partial<ModelRouteInput>) =>
    save.mutate({ route: { ...toInput(route), ...patch }, version });

  const conflict = isVersionConflict(save.error)
    ? new Error("Routing changed in another tab. Reload the page and try again.")
    : save.error;

  return (
    <tr className="align-top">
      <td className="py-2 pr-3">
        <span className="font-medium">{route.label}</span>
        {embedding && route.embeddingDim ? (
          <span className="block text-xs text-foreground-muted">{route.embeddingDim} dims</span>
        ) : null}
      </td>
      <td className="py-2 pr-3">
        <Label htmlFor={modelSelectId} className="sr-only">
          Model for {route.label}
        </Label>
        <NativeSelect
          id={modelSelectId}
          value={route.model}
          disabled={save.isPending || compatible.length === 0}
          className="min-w-40 font-mono"
          onChange={(e) => {
            if (embedding) setPendingEmbedding(e.target.value);
            else submit({ model: e.target.value });
          }}
        >
          {options.map((name) => (
            <option key={name} value={name}>
              {name}
              {names.includes(name) ? "" : " (not installed)"}
            </option>
          ))}
        </NativeSelect>
        {!embedding ? (
          <AdvancedOptions route={route} model={selectedModel} onSave={submit} />
        ) : null}
      </td>
      <td className="py-2 pr-3">
        {embedding ? (
          <span className="text-xs text-foreground-muted">None (vectors must match)</span>
        ) : (
          <>
            <Label htmlFor={fallbackSelectId} className="sr-only">
              Fallback for {route.label}
            </Label>
            <NativeSelect
              id={fallbackSelectId}
              value={route.fallbackModel ?? ""}
              disabled={save.isPending}
              className="min-w-40 font-mono"
              onChange={(e) => submit({ fallbackModel: e.target.value || undefined })}
            >
              <option value="">None</option>
              {names
                .filter((n) => n !== route.model)
                .map((name) => (
                  <option key={name} value={name}>
                    {name}
                  </option>
                ))}
            </NativeSelect>
          </>
        )}
      </td>
      <td className="py-2">
        <StatusBadge kind={status.kind} label={status.label} />
        {route.status === "MISSING" || route.status === "FALLBACK" ? (
          <div className="mt-1 max-w-64">
            <CopyCommand command={`ollama pull ${route.model}`} />
          </div>
        ) : null}
        <SaveFeedback saved={save.isSuccess} error={conflict} warnings={save.data?.warnings} />
        <ConfirmDialog
          open={pendingEmbedding !== null}
          onOpenChange={(open) => !open && setPendingEmbedding(null)}
          title="Change the embedding model?"
          description={
            <p>
              Semantic search needs every project re-indexed with {pendingEmbedding}, because
              vectors from different models can&apos;t be compared. Existing indexes stay usable
              until re-indexing finishes.
            </p>
          }
          confirmLabel="Change and re-index"
          destructive={false}
          onConfirm={() => {
            const model = pendingEmbedding;
            setPendingEmbedding(null);
            if (model) submit({ model });
          }}
        />
      </td>
    </tr>
  );
}

/** Per-task context size and reasoning toggle (advanced; S9 Resources). */
function AdvancedOptions({
  route,
  model,
  onSave,
}: {
  route: ModelRoute;
  model: ModelInfo | undefined;
  onSave: (patch: Partial<ModelRouteInput>) => void;
}) {
  const ctxId = useId();
  const thinkId = useId();
  const [numCtx, setNumCtx] = useState(String(route.numCtx ?? 8192));
  const [think, setThink] = useState(route.think ?? false);
  const max = model?.contextLength ?? 131072;
  const ctx = Number(numCtx);
  const invalid = !Number.isInteger(ctx) || ctx < 512 || ctx > Math.min(max, 131072);

  return (
    <details className="mt-1 text-xs">
      <summary className="cursor-pointer text-foreground-secondary">Advanced</summary>
      <div className="mt-2 space-y-2">
        <div className="space-y-1">
          <Label htmlFor={ctxId} className="text-xs">
            Context window (tokens)
          </Label>
          <Input
            id={ctxId}
            type="number"
            min={512}
            max={max}
            step={512}
            value={numCtx}
            aria-invalid={invalid || undefined}
            className="h-7 w-28"
            onChange={(e) => setNumCtx(e.target.value)}
          />
          {invalid ? <p className="text-danger">Between 512 and {Math.min(max, 131072)}.</p> : null}
        </div>
        {model?.thinking === "OPTIONAL" ? (
          <label htmlFor={thinkId} className="flex items-center gap-2">
            <input
              id={thinkId}
              type="checkbox"
              checked={think}
              onChange={(e) => setThink(e.target.checked)}
            />
            Let the model reason before answering (slower)
          </label>
        ) : model?.thinking === "ALWAYS" ? (
          <p className="text-foreground-muted">
            {model.name} always reasons before answering; this can&apos;t be turned off.
          </p>
        ) : null}
        <Button
          size="sm"
          variant="secondary"
          disabled={invalid}
          onClick={() =>
            onSave({ numCtx: ctx, think: model?.thinking === "OPTIONAL" ? think : undefined })
          }
        >
          Save advanced
        </Button>
      </div>
    </details>
  );
}
