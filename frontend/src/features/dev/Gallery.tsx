"use client";

import { FolderGit2, Plus, Trash2 } from "lucide-react";
import { useState, type ReactNode } from "react";
import { AiLabel } from "@/components/common/AiLabel";
import { ConfirmDialog } from "@/components/common/ConfirmDialog";
import { CopyCommand } from "@/components/common/CopyCommand";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorState } from "@/components/common/ErrorState";
import { JobProgress } from "@/components/common/JobProgress";
import { PageHeader } from "@/components/common/PageHeader";
import { StatusBadge } from "@/components/common/StatusBadge";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Skeleton } from "@/components/ui/skeleton";
import { ApiError } from "@/lib/api/client";

/**
 * Design-review surface only (dev builds). The sample values below demonstrate component states;
 * they are never shown in product screens.
 */
export function Gallery() {
  const [confirmOpen, setConfirmOpen] = useState(false);
  return (
    <div className="mx-auto w-full max-w-[1200px] space-y-10 px-4 py-6 sm:px-6">
      <PageHeader
        title="Component gallery"
        description="Design-system components in their states. Development builds only."
      />

      <Section title="Colour tokens">
        <div className="grid grid-cols-2 gap-2 sm:grid-cols-4 lg:grid-cols-6">
          {[
            ["background", "bg-background"],
            ["surface-1", "bg-surface-1"],
            ["surface-2", "bg-surface-2"],
            ["surface-3", "bg-surface-3"],
            ["primary", "bg-primary"],
            ["success", "bg-success"],
            ["warning", "bg-warning"],
            ["danger", "bg-danger"],
            ["info", "bg-info"],
            ["ai", "bg-ai"],
            ["border-strong", "bg-border-strong"],
            ["input-border", "bg-input-border"],
          ].map(([name, cls]) => (
            <div key={name} className="space-y-1">
              <div className={`h-10 rounded-md border border-border ${cls}`} />
              <p className="font-mono text-xs text-foreground-secondary">{name}</p>
            </div>
          ))}
        </div>
        <div className="space-y-1">
          <p className="text-foreground">Foreground: primary text</p>
          <p className="text-foreground-secondary">Foreground secondary: labels</p>
          <p className="text-foreground-muted">Foreground muted: metadata</p>
          <p className="text-primary">Primary: links and citations</p>
        </div>
      </Section>

      <Section title="Typography">
        <p className="text-3xl font-semibold">Text 3xl · Dashboard welcome</p>
        <p className="text-2xl font-semibold">Text 2xl · Page title</p>
        <p className="text-lg font-semibold">Text lg · Section title</p>
        <p className="text-md">Text md · Lesson prose at 16px with comfortable line height.</p>
        <p className="text-base">Text base · Default UI text (14px).</p>
        <p className="text-sm text-foreground-secondary">Text sm · Secondary UI.</p>
        <code className="text-sm">code · const service = new PetService(repository);</code>
      </Section>

      <Section title="Buttons">
        <div className="flex flex-wrap items-center gap-2">
          <Button>
            <Plus aria-hidden="true" />
            Primary
          </Button>
          <Button variant="secondary">Secondary</Button>
          <Button variant="outline">Outline</Button>
          <Button variant="ghost">Ghost</Button>
          <Button variant="link">Link</Button>
          <Button variant="destructive">
            <Trash2 aria-hidden="true" />
            Destructive
          </Button>
          <Button loading>Saving</Button>
          <Button disabled>Disabled</Button>
          <Button size="sm">Small</Button>
          <Button size="lg">Large</Button>
        </div>
      </Section>

      <Section title="Status badges">
        <div className="flex flex-wrap gap-2">
          <StatusBadge kind="success" label="Ready" />
          <StatusBadge kind="running" label="Indexing" />
          <StatusBadge kind="warning" label="Partial" />
          <StatusBadge kind="danger" label="Failed" />
          <StatusBadge kind="info" label="Queued" />
          <StatusBadge kind="neutral" label="Cancelled" />
          <Badge variant="secondary">Badge</Badge>
          <AiLabel model="qwen3:4b" />
          <AiLabel model="llama3.2:3b" fallback />
        </div>
      </Section>

      <Section title="Form controls">
        <div className="grid max-w-md gap-1.5">
          <Label htmlFor="g-input">Project name</Label>
          <Input id="g-input" placeholder="spring-petshop" />
          <p className="text-sm text-foreground-muted">Help text sits below the field.</p>
        </div>
        <CopyCommand command="ollama pull qwen3:4b" className="max-w-md" />
      </Section>

      <Section title="Job progress">
        <div className="grid gap-4 lg:grid-cols-2">
          <JobProgress
            title="Importing sample-project"
            stages={["Extract", "Scan", "Analyze", "Index"]}
            currentStage="Analyze"
            status="RUNNING"
            progress={0.59}
            message="Analyzing source files… 612 of 1,034"
            elapsedMs={41_000}
            etaMs={28_000}
            onCancel={() => {}}
            cancelLabel="Cancel import"
          />
          <JobProgress
            title="Generating learning path"
            stages={["Concepts", "Writing", "Checking"]}
            currentStage="Writing"
            status="RUNNING"
            elapsedMs={12_000}
          />
          <JobProgress
            title="Import failed"
            stages={["Extract", "Scan", "Analyze", "Index"]}
            currentStage="Scan"
            status="FAILED"
            progress={0.3}
            message="The archive contains an unsafe path."
            elapsedMs={3_000}
          />
          <JobProgress
            title="Import finished"
            stages={["Extract", "Scan", "Analyze", "Index"]}
            currentStage="Index"
            status="SUCCEEDED"
            progress={1}
            elapsedMs={95_000}
          />
        </div>
      </Section>

      <Section title="Empty, loading and error states">
        <EmptyState
          icon={FolderGit2}
          title="No projects yet"
          description="Import a project to start learning from it."
          action={<Button>Primary action</Button>}
        />
        <div className="space-y-2" role="status" aria-label="Loading example">
          <Skeleton className="h-5 w-2/3" />
          <Skeleton className="h-5 w-full" />
          <Skeleton className="h-5 w-5/6" />
        </div>
        <ErrorState
          title="Couldn't load the overview"
          error={
            new ApiError(503, {
              code: "AI_UNAVAILABLE",
              detail: "Ollama isn't running.",
              hint: "Start Ollama, then try again.",
              correlationId: "c0ffee-1234",
            })
          }
          onRetry={() => {}}
        />
      </Section>

      <Section title="Confirmation dialog">
        <Button variant="secondary" onClick={() => setConfirmOpen(true)}>
          Open typed confirmation
        </Button>
        <ConfirmDialog
          open={confirmOpen}
          onOpenChange={setConfirmOpen}
          title="Delete sample-project?"
          description="This removes the project's files, index, learning path, quizzes and progress."
          confirmLabel="Delete project"
          typedConfirmation="sample-project"
          onConfirm={() => setConfirmOpen(false)}
        />
      </Section>
    </div>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="space-y-4" aria-labelledby={`g-${title}`}>
      <h2 id={`g-${title}`} className="border-b border-border pb-2 text-lg font-semibold">
        {title}
      </h2>
      {children}
    </section>
  );
}
