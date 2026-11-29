"use client";

import { Boxes, RotateCw, ServerOff } from "lucide-react";
import { CopyCommand } from "@/components/common/CopyCommand";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorState } from "@/components/common/ErrorState";
import { StatusBadge } from "@/components/common/StatusBadge";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { ApiError } from "@/lib/api/client";
import { formatBytes, formatUntil } from "@/lib/format";
import {
  useLoadedModels,
  useModels,
  useRefreshModels,
  useRouting,
  useUnloadModel,
} from "@/features/ai/api";
import { SettingsSection } from "./SettingsSection";

/** E5: Ollama unavailable, shown wherever AI data can't be read. */
export function OllamaUnavailable({
  onRetry,
  retrying,
}: {
  onRetry: () => void;
  retrying: boolean;
}) {
  return (
    <EmptyState
      icon={ServerOff}
      title="Ollama isn't running"
      description="AI explanations and lessons need Ollama. Everything else still works."
      action={<CopyCommand command="ollama serve" />}
      secondary={
        <Button variant="ghost" size="sm" onClick={onRetry} loading={retrying}>
          Retry
        </Button>
      }
    />
  );
}

const isUnavailable = (e: unknown) => e instanceof ApiError && e.code === "AI_UNAVAILABLE";

/** S9 › Installed models (FR-132): what Ollama has, with capabilities and memory estimates. */
export function ModelsSection() {
  const models = useModels();
  const loaded = useLoadedModels();
  const routing = useRouting();
  const refresh = useRefreshModels();
  const loadedByName = new Map((loaded.data ?? []).map((m) => [m.name, m]));

  return (
    <SettingsSection
      id="models"
      title="Installed models"
      description="Models available in Ollama. Install more with ollama pull."
      actions={
        <Button
          variant="secondary"
          size="sm"
          loading={refresh.isPending}
          onClick={() => refresh.mutate()}
        >
          {!refresh.isPending ? <RotateCw aria-hidden="true" /> : null}
          Refresh
        </Button>
      }
    >
      {refresh.isError && !isUnavailable(refresh.error) ? (
        <p role="alert" className="mb-3 text-sm text-danger">
          {refresh.error.message}
        </p>
      ) : null}
      {models.isPending ? (
        <div className="space-y-2" role="status" aria-label="Loading">
          {[0, 1, 2].map((i) => (
            <Skeleton key={i} className="h-6 w-full" />
          ))}
        </div>
      ) : models.isError ? (
        isUnavailable(models.error) ? (
          <OllamaUnavailable onRetry={() => void models.refetch()} retrying={models.isFetching} />
        ) : (
          <ErrorState
            title="Couldn't list models"
            error={models.error}
            onRetry={() => void models.refetch()}
            retrying={models.isFetching}
          />
        )
      ) : models.data.length === 0 ? (
        <EmptyState
          icon={Boxes}
          title="No models installed"
          description="Install the default models, then refresh."
          action={
            <div className="space-y-2">
              {[...new Set((routing.data?.routes ?? []).map((r) => r.model))].map((m) => (
                <CopyCommand key={m} command={`ollama pull ${m}`} />
              ))}
            </div>
          }
        />
      ) : (
        <ul className="divide-y divide-border">
          {models.data.map((m) => {
            const isLoaded = loadedByName.get(m.name);
            const embedding = m.capabilities.includes("embedding");
            const assigned = m.assignedTo;
            return (
              <li
                key={m.name}
                className="flex flex-wrap items-center gap-x-4 gap-y-1 py-2 text-sm first:pt-0 last:pb-0"
              >
                <span className="min-w-36 font-mono font-medium">{m.name}</span>
                <span className="w-16 text-foreground-secondary">{formatBytes(m.sizeBytes)}</span>
                <span className="w-24 text-foreground-secondary">
                  {[m.parameterSize, m.quantization].filter(Boolean).join(" · ")}
                </span>
                <span className="flex flex-1 flex-wrap gap-1">
                  {embedding ? (
                    <Badge variant="secondary">embedding · {m.embeddingDim} dims</Badge>
                  ) : null}
                  {m.thinking === "ALWAYS" ? (
                    <Badge variant="secondary">always reasons</Badge>
                  ) : null}
                  {m.thinking === "OPTIONAL" ? <Badge variant="secondary">reasoning</Badge> : null}
                  {assigned.length > 0 ? (
                    <Badge variant="outline">
                      used for {assigned.length} task{assigned.length > 1 ? "s" : ""}
                    </Badge>
                  ) : null}
                </span>
                {isLoaded ? (
                  <StatusBadge kind="info" label={`loaded (${formatBytes(isLoaded.sizeBytes)})`} />
                ) : m.estimatedResidentBytesAtDefaultCtx ? (
                  <span className="text-xs text-foreground-muted">
                    ~{formatBytes(m.estimatedResidentBytesAtDefaultCtx)} when loaded
                  </span>
                ) : null}
              </li>
            );
          })}
        </ul>
      )}
    </SettingsSection>
  );
}

/** S9 › Loaded now: models in memory, with Unload (MODEL_ROUTING §6). */
export function LoadedModelsSection() {
  const loaded = useLoadedModels();
  const unload = useUnloadModel();
  return (
    <SettingsSection
      id="loaded"
      title="Loaded now"
      description="Models currently in memory. Unloading frees memory; the next request reloads the model."
    >
      {loaded.isPending ? (
        <Skeleton className="h-6 w-full" />
      ) : loaded.isError ? (
        isUnavailable(loaded.error) ? (
          <p className="text-sm text-foreground-secondary">Ollama isn&apos;t running.</p>
        ) : (
          <ErrorState error={loaded.error} onRetry={() => void loaded.refetch()} />
        )
      ) : loaded.data.length === 0 ? (
        <p className="text-sm text-foreground-secondary">No models are loaded.</p>
      ) : (
        <ul className="divide-y divide-border">
          {loaded.data.map((m) => (
            <li key={m.name} className="flex flex-wrap items-center gap-4 py-2 text-sm first:pt-0">
              <span className="font-mono font-medium">{m.name}</span>
              <span className="text-foreground-secondary">{formatBytes(m.sizeBytes)}</span>
              {m.sizeVramBytes < m.sizeBytes ? (
                <StatusBadge kind="warning" label="partly on CPU (slower)" />
              ) : null}
              <span className="flex-1 text-foreground-secondary">
                unloads {formatUntil(m.expiresAt)}
              </span>
              <Button
                variant="secondary"
                size="sm"
                loading={unload.isPending && unload.variables === m.name}
                onClick={() => unload.mutate(m.name)}
                aria-label={`Unload ${m.name}`}
              >
                Unload
              </Button>
            </li>
          ))}
        </ul>
      )}
      {unload.isError ? (
        <p role="alert" className="mt-2 text-sm text-danger">
          {unload.error.message}
        </p>
      ) : null}
    </SettingsSection>
  );
}
