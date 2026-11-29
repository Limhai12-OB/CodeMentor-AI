"use client";

import { useId, useState } from "react";
import { ConfirmDialog } from "@/components/common/ConfirmDialog";
import { QueryState } from "@/components/common/QueryState";
import { StatusBadge } from "@/components/common/StatusBadge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Skeleton } from "@/components/ui/skeleton";
import { ApiError } from "@/lib/api/client";
import { formatMs } from "@/lib/format";
import {
  isVersionConflict,
  useConnection,
  useTestConnection,
  useUpdateConnection,
  type ConnectionSettings,
} from "@/features/ai/api";
import { SaveFeedback, SettingsSection } from "./SettingsSection";

/** Addresses that are this computer (mirrors the backend's UrlRules.isLocal). */
export function isLocalUrl(url: string): boolean {
  try {
    const host = new URL(url).hostname.toLowerCase().replace(/^\[|\]$/g, "");
    return (
      host === "localhost" ||
      host === "::1" ||
      host === "host.docker.internal" ||
      /^127(\.\d{1,3}){3}$/.test(host)
    );
  } catch {
    return false;
  }
}

/** S9 › Ollama connection: edit → test (no save) → save; non-local hosts need confirmation. */
export function ConnectionSection() {
  const connection = useConnection();
  // Owned here so the result (warnings) survives the form remounting with the saved version.
  const save = useUpdateConnection();
  return (
    <SettingsSection
      id="connection"
      title="Ollama connection"
      description="Where CodeMentor finds Ollama. Keep it on this computer so your code stays local."
    >
      <QueryState
        query={connection}
        loading={<Skeleton className="h-8 w-full" />}
        errorTitle="Couldn't load the connection settings"
      >
        {(data) => <ConnectionForm key={data.version} connection={data} save={save} />}
      </QueryState>
    </SettingsSection>
  );
}

function ConnectionForm({
  connection,
  save,
}: {
  connection: ConnectionSettings;
  save: ReturnType<typeof useUpdateConnection>;
}) {
  const inputId = useId();
  const errorId = useId();
  const [baseUrl, setBaseUrl] = useState(connection.baseUrl);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const test = useTestConnection();
  const changed = baseUrl.trim() !== connection.baseUrl;

  const fieldError =
    save.error instanceof ApiError && save.error.code === "OLLAMA_URL_INVALID"
      ? save.error.detail
      : null;

  const doSave = (confirmNonLoopback: boolean) =>
    save.mutate({ baseUrl: baseUrl.trim(), confirmNonLoopback, version: connection.version });

  const onSave = () => {
    if (!isLocalUrl(baseUrl.trim())) {
      setConfirmOpen(true);
    } else {
      doSave(false);
    }
  };

  let host = baseUrl;
  try {
    host = new URL(baseUrl.trim()).host;
  } catch {
    // shown as typed
  }

  return (
    <form
      className="space-y-3"
      onSubmit={(e) => {
        e.preventDefault();
        onSave();
      }}
    >
      <div className="space-y-1.5">
        <Label htmlFor={inputId}>Endpoint</Label>
        <div className="flex flex-wrap gap-2">
          <Input
            id={inputId}
            value={baseUrl}
            inputMode="url"
            autoComplete="off"
            spellCheck={false}
            className="max-w-sm flex-1 font-mono"
            aria-invalid={fieldError ? true : undefined}
            aria-describedby={fieldError ? errorId : undefined}
            onChange={(e) => {
              setBaseUrl(e.target.value);
              test.reset();
              save.reset();
            }}
          />
          <Button
            type="button"
            variant="secondary"
            loading={test.isPending}
            onClick={() => test.mutate(baseUrl.trim())}
          >
            Test connection
          </Button>
          <Button type="submit" disabled={!changed} loading={save.isPending}>
            Save
          </Button>
        </div>
        {fieldError ? (
          <p id={errorId} className="text-sm text-danger">
            {fieldError}
          </p>
        ) : null}
      </div>

      <div aria-live="polite" className="text-sm">
        {test.data ? (
          test.data.reachable ? (
            <StatusBadge
              kind="success"
              label={`Connected · Ollama ${test.data.version} · ${formatMs(test.data.latencyMs)}`}
            />
          ) : (
            <StatusBadge kind="danger" label={test.data.error?.detail ?? "Not reachable"} />
          )
        ) : null}
        {test.isError ? <p className="text-danger">{test.error.message}</p> : null}
      </div>

      {!connection.isLoopback ? (
        <p className="text-sm text-warning">
          Ollama is on another computer: your code and prompts are sent to {connection.baseUrl}.
        </p>
      ) : null}

      <SaveFeedback
        saved={save.isSuccess}
        error={
          fieldError
            ? null
            : isVersionConflict(save.error)
              ? new Error("These settings changed in another tab. Reload the page and try again.")
              : save.error
        }
        warnings={save.data?.warnings}
      />

      <ConfirmDialog
        open={confirmOpen}
        onOpenChange={setConfirmOpen}
        title={`Your code will be sent to ${host}`}
        description={
          <p>
            This address isn&apos;t on this computer. Explanations, lessons and quizzes send code
            from your projects to it. Only continue if you trust that machine and network.
          </p>
        }
        confirmLabel="Use this address"
        onConfirm={() => {
          setConfirmOpen(false);
          doSave(true);
        }}
      />
    </form>
  );
}
