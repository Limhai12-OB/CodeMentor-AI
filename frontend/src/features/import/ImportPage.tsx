"use client";

import { GitBranch, Lock, Upload, X } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useId, useRef, useState, type DragEvent } from "react";
import { PageHeader } from "@/components/common/PageHeader";
import { StatusBadge } from "@/components/common/StatusBadge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { useAiStatus } from "@/features/ai/api";
import type { ProjectSummary } from "@/features/projects/api";
import {
  api,
  API_ORIGIN,
  ApiError,
  unwrap,
  type ProblemDetail,
  type Schemas,
} from "@/lib/api/client";
import { formatBytes } from "@/lib/format";
import { useHydrated } from "@/lib/useHydrated";
import { cn } from "@/lib/utils";
import { ImportProgress } from "./ImportProgress";
import { githubUrlProblem, sha256Hex, uploadZip, validateZipFile, type UploadHandle } from "./zip";

type Started = Schemas["ImportStarted"];

/** Project Import (SCREEN_SPECIFICATION.md S2; FR-001–FR-009, FR-020). */
export function ImportPage() {
  const params = useSearchParams();
  const router = useRouter();
  const pathname = usePathname();
  const jobId = params.get("job");
  const projectId = params.get("project");
  const name = params.get("name") ?? "Project";

  const onStarted = (s: Started) => {
    const q = new URLSearchParams({ job: s.job.id, project: s.project.id, name: s.project.name });
    router.replace(`${pathname}?${q}`);
  };

  return (
    <div className="mx-auto w-full max-w-[860px] space-y-6 px-4 py-6 sm:px-6">
      <PageHeader
        title="Import a project"
        description="Analyze a Java, JavaScript or TypeScript project. Nothing is executed."
      />
      {jobId && projectId ? (
        <ImportProgress
          jobId={jobId}
          projectId={projectId}
          name={name}
          onRestart={() => router.replace(pathname)}
        />
      ) : (
        <Tabs defaultValue="zip">
          <TabsList aria-label="Import source">
            <TabsTrigger value="zip">
              <Upload className="mr-1.5 inline size-4" aria-hidden="true" />
              Upload ZIP
            </TabsTrigger>
            <TabsTrigger value="github">
              <GitBranch className="mr-1.5 inline size-4" aria-hidden="true" />
              GitHub URL
            </TabsTrigger>
          </TabsList>
          <TabsContent value="zip">
            <ZipImport onStarted={onStarted} />
          </TabsContent>
          <TabsContent value="github">
            <GithubImport onStarted={onStarted} />
          </TabsContent>
        </Tabs>
      )}
      <PrivacyCard />
    </div>
  );
}

function errorOf(status: number, body: unknown): ApiError {
  return new ApiError(status, (body ?? {}) as ProblemDetail);
}

// ------------------------------------------------------------------ ZIP

function ZipImport({ onStarted }: { onStarted: (s: Started) => void }) {
  const inputId = useId();
  const nameId = useId();
  const errorId = useId();
  const fileInput = useRef<HTMLInputElement>(null);
  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [name, setName] = useState("");
  const [dragging, setDragging] = useState(false);
  const [duplicates, setDuplicates] = useState<ProjectSummary[] | null>(null);
  const [checking, setChecking] = useState(false);
  const [progress, setProgress] = useState<{ loaded: number; total: number } | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const upload = useRef<UploadHandle | null>(null);

  const choose = async (f: File | null) => {
    setError(null);
    setDuplicates(null);
    setFile(f);
    if (!f) {
      setFileError(null);
      return;
    }
    const problem = validateZipFile(f);
    setFileError(problem);
    if (problem) return;
    if (!name) setName(f.name.replace(/\.zip$/i, ""));
    setChecking(true);
    try {
      const sha = await sha256Hex(f);
      const result = await unwrap(
        api.GET("/api/v1/imports/duplicates", { params: { query: { archiveSha256: sha } } }),
      );
      setDuplicates(result.duplicates.length > 0 ? result.duplicates : null);
    } catch {
      setDuplicates(null); // duplicate check is advisory only
    } finally {
      setChecking(false);
    }
  };

  const start = async () => {
    if (!file || fileError) return;
    setError(null);
    setProgress({ loaded: 0, total: file.size });
    const handle = uploadZip(
      `${API_ORIGIN}/api/v1/imports/zip`,
      file,
      name.trim() || null,
      (loaded, total) => setProgress({ loaded, total }),
    );
    upload.current = handle;
    try {
      const { status, body } = await handle.promise;
      if (status === 202) {
        onStarted(body as Started);
      } else {
        setError(errorOf(status, body));
      }
    } catch (e) {
      if (!(e instanceof DOMException && e.name === "AbortError")) {
        setError(new ApiError(0, { detail: "Can't reach the CodeMentor backend." }));
      }
    } finally {
      upload.current = null;
      setProgress(null);
    }
  };

  const onDrop = (e: DragEvent) => {
    e.preventDefault();
    setDragging(false);
    void choose(e.dataTransfer.files[0] ?? null);
  };

  const uploading = progress !== null;
  return (
    <div className="space-y-4">
      <div
        onDragOver={(e) => {
          e.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={onDrop}
        className={cn(
          "flex flex-col items-center justify-center gap-2 rounded-lg border-2 border-dashed border-border px-6 py-10 text-center",
          dragging && "border-primary bg-primary-subtle",
          fileError && "border-danger",
        )}
      >
        <Upload className="size-6 text-foreground-muted" aria-hidden="true" />
        <p className="text-sm">
          {dragging ? (
            "Release to upload"
          ) : (
            <>
              Drop a .zip here or{" "}
              <label
                htmlFor={inputId}
                className="cursor-pointer font-medium text-primary underline-offset-2 hover:underline"
              >
                browse
              </label>
            </>
          )}
        </p>
        <p className="text-xs text-foreground-muted">
          Up to 200 MB · 1 GB uncompressed · 50,000 files
        </p>
        <input
          ref={fileInput}
          id={inputId}
          type="file"
          accept=".zip,application/zip"
          className="sr-only"
          aria-describedby={fileError ? errorId : undefined}
          disabled={uploading}
          onChange={(e) => void choose(e.target.files?.[0] ?? null)}
        />
      </div>

      {file ? (
        <div className="flex items-center gap-2 text-sm">
          <span className="rounded-md bg-surface-2 px-2 py-1 font-mono">{file.name}</span>
          <span className="text-foreground-secondary">{formatBytes(file.size)}</span>
          <Button
            variant="ghost"
            size="icon"
            aria-label="Remove file"
            disabled={uploading}
            onClick={() => {
              if (fileInput.current) fileInput.current.value = "";
              void choose(null);
            }}
          >
            <X aria-hidden="true" />
          </Button>
        </div>
      ) : null}
      {fileError ? (
        <p id={errorId} role="alert" className="text-sm text-danger">
          {fileError}
        </p>
      ) : null}

      {duplicates ? <DuplicateWarning duplicates={duplicates} /> : null}

      <div className="max-w-sm space-y-1.5">
        <Label htmlFor={nameId}>Project name (optional)</Label>
        <Input
          id={nameId}
          value={name}
          maxLength={120}
          onChange={(e) => setName(e.target.value)}
          disabled={uploading}
        />
      </div>

      {uploading ? (
        <div className="space-y-2" role="status" aria-live="polite">
          <div
            className="h-2 overflow-hidden rounded-full bg-surface-2"
            role="progressbar"
            aria-label="Upload progress"
            aria-valuemin={0}
            aria-valuemax={100}
            aria-valuenow={Math.round((100 * progress.loaded) / Math.max(progress.total, 1))}
          >
            <div
              className="h-full bg-primary transition-[width]"
              style={{ width: `${(100 * progress.loaded) / Math.max(progress.total, 1)}%` }}
            />
          </div>
          <p className="text-sm text-foreground-secondary">
            Uploading {formatBytes(progress.loaded)} of {formatBytes(progress.total)}
          </p>
          <Button variant="secondary" size="sm" onClick={() => upload.current?.abort()}>
            Cancel upload
          </Button>
        </div>
      ) : (
        <Button
          onClick={() => void start()}
          disabled={!file || !!fileError || checking}
          loading={checking}
        >
          {duplicates ? "Import anyway" : "Import project"}
        </Button>
      )}
      {error ? <ImportError error={error} /> : null}
    </div>
  );
}

// ------------------------------------------------------------------ GitHub

function GithubImport({ onStarted }: { onStarted: (s: Started) => void }) {
  const urlId = useId();
  const hintId = useId();
  const [url, setUrl] = useState("");
  const [resolved, setResolved] = useState<Schemas["GithubResolved"] | null>(null);
  const [busy, setBusy] = useState<"resolve" | "import" | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const formatProblem = githubUrlProblem(url);

  const check = async () => {
    setBusy("resolve");
    setError(null);
    setResolved(null);
    try {
      setResolved(
        await unwrap(api.POST("/api/v1/imports/github/resolve", { body: { url: url.trim() } })),
      );
    } catch (e) {
      setError(e as ApiError);
    } finally {
      setBusy(null);
    }
  };

  const start = async () => {
    if (!resolved) return;
    setBusy("import");
    setError(null);
    try {
      onStarted(
        await unwrap(
          api.POST("/api/v1/imports/github", {
            body: { url: url.trim(), commitSha: resolved.commitSha },
          }),
        ),
      );
    } catch (e) {
      setError(e as ApiError);
    } finally {
      setBusy(null);
    }
  };

  return (
    <div className="space-y-4">
      <div className="space-y-1.5">
        <Label htmlFor={urlId}>Repository URL</Label>
        <div className="flex flex-wrap gap-2">
          <Input
            id={urlId}
            value={url}
            inputMode="url"
            placeholder="https://github.com/owner/repository"
            spellCheck={false}
            autoComplete="off"
            className="max-w-lg flex-1 font-mono"
            aria-invalid={formatProblem ? true : undefined}
            aria-describedby={hintId}
            onChange={(e) => {
              setUrl(e.target.value);
              setResolved(null);
              setError(null);
            }}
          />
          <Button
            variant="secondary"
            disabled={!url.trim() || !!formatProblem}
            loading={busy === "resolve"}
            onClick={() => void check()}
          >
            Check repository
          </Button>
        </div>
        <p
          id={hintId}
          className={cn("text-sm", formatProblem ? "text-danger" : "text-foreground-secondary")}
        >
          {formatProblem ??
            "Public repositories only. Downloaded as an archive from GitHub. Nothing is cloned or run."}
        </p>
      </div>

      {resolved ? (
        <div className="space-y-3 rounded-lg border border-border p-4 text-sm">
          <dl className="grid grid-cols-[8rem_1fr] gap-y-1">
            <dt className="text-foreground-secondary">Repository</dt>
            <dd className="font-mono">
              {resolved.owner}/{resolved.repo}
            </dd>
            <dt className="text-foreground-secondary">Branch or tag</dt>
            <dd className="font-mono">{resolved.ref}</dd>
            <dt className="text-foreground-secondary">Commit</dt>
            <dd className="font-mono">{resolved.commitSha.slice(0, 7)}</dd>
            {resolved.sizeKb != null ? (
              <>
                <dt className="text-foreground-secondary">Approx. size</dt>
                <dd>{formatBytes(resolved.sizeKb * 1024)}</dd>
              </>
            ) : null}
          </dl>
          {resolved.duplicates.length > 0 ? (
            <DuplicateWarning duplicates={resolved.duplicates} />
          ) : null}
          <Button loading={busy === "import"} onClick={() => void start()}>
            {resolved.duplicates.length > 0 ? "Import anyway" : "Import project"}
          </Button>
        </div>
      ) : null}
      {error ? <ImportError error={error} /> : null}
    </div>
  );
}

// ------------------------------------------------------------------ shared

function DuplicateWarning({ duplicates }: { duplicates: ProjectSummary[] }) {
  const first = duplicates[0];
  return (
    <div
      role="status"
      className="space-y-2 rounded-lg border border-warning/40 bg-warning-subtle p-3 text-sm"
    >
      <p>
        You already imported this exact {first.sourceType === "GITHUB" ? "commit" : "archive"} as{" "}
        <span className="font-semibold">{first.name}</span> (
        {new Date(first.createdAt).toLocaleDateString()}). Importing again creates a separate
        project. Your existing progress is not affected.
      </p>
      <Button asChild variant="secondary" size="sm">
        <Link href={`/projects/${first.id}/files`}>Open existing</Link>
      </Button>
    </div>
  );
}

function ImportError({ error }: { error: ApiError }) {
  const retryAfter =
    typeof error.problem.retryAfterSeconds === "number" ? error.problem.retryAfterSeconds : null;
  return (
    <div role="alert" className="rounded-lg border border-danger/40 bg-danger-subtle p-3 text-sm">
      <p className="font-semibold text-foreground">{error.detail}</p>
      {error.hint ? <p className="mt-1 text-foreground-secondary">{error.hint}</p> : null}
      {retryAfter ? (
        <p className="mt-1 text-foreground-secondary">
          Retry after about {Math.ceil(retryAfter / 60)} min.
        </p>
      ) : null}
    </div>
  );
}

function PrivacyCard() {
  const query = useAiStatus();
  const hydrated = useHydrated();
  const status = hydrated ? query : { data: undefined };
  return (
    <aside
      aria-label="Privacy"
      className="flex gap-3 rounded-lg border border-border bg-surface-1 p-4 text-sm"
    >
      <Lock className="mt-0.5 size-4 shrink-0 text-success" aria-hidden="true" />
      <div className="space-y-1">
        <p className="font-medium">Your code stays on this computer</p>
        <p className="text-foreground-secondary">
          Files are extracted to the CodeMentor data folder and analyzed locally.
        </p>
        <p className="text-foreground-secondary">
          Secrets (.env, keys, tokens) are detected on a best-effort basis and never sent to AI
          models.
        </p>
        <p className="text-foreground-secondary">
          AI runs through Ollama at {status.data?.baseUrl ?? "the address in AI settings"}
          {status.data && !status.data.isLoopback ? (
            <StatusBadge kind="warning" label="another computer" className="ml-2" />
          ) : null}
          .{" "}
          <Link href="/settings/privacy" className="text-primary underline underline-offset-2">
            Learn more
          </Link>
        </p>
      </div>
    </aside>
  );
}
