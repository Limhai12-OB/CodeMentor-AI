"use client";

import { FileArchive, FolderOpen, GitBranch, MoreHorizontal, Plus } from "lucide-react";
import Link from "next/link";
import { useId, useState } from "react";
import { ConfirmDialog } from "@/components/common/ConfirmDialog";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader } from "@/components/common/PageHeader";
import { QueryState } from "@/components/common/QueryState";
import { StatusBadge, type StatusKind } from "@/components/common/StatusBadge";
import {
  AlertDialog,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { NativeSelect } from "@/components/ui/native-select";
import { Skeleton } from "@/components/ui/skeleton";
import { formatBytes } from "@/lib/format";
import {
  useDeleteProject,
  useProjects,
  useRenameProject,
  type ProjectSort,
  type ProjectSummary,
} from "./api";

export const STATUS: Record<ProjectSummary["status"], { kind: StatusKind; label: string }> = {
  IMPORTING: { kind: "running", label: "Importing" },
  ANALYZING: { kind: "running", label: "Analyzing" },
  INDEXING: { kind: "running", label: "Indexing" },
  READY: { kind: "success", label: "Ready" },
  PARTIAL: { kind: "warning", label: "Partly ready" },
  FAILED: { kind: "danger", label: "Failed" },
};

/** E1: no projects yet. */
export function NoProjects() {
  return (
    <EmptyState
      icon={FolderOpen}
      title="Import your first project"
      description="CodeMentor turns a Java, JavaScript or TypeScript project into lessons and explanations, locally."
      action={
        <Button asChild>
          <Link href="/import">
            <Plus aria-hidden="true" />
            Upload ZIP or import from GitHub
          </Link>
        </Button>
      }
    />
  );
}

/** My Projects (SCREEN_SPECIFICATION.md S1a; FR-016, FR-019). */
export function ProjectsPage() {
  const sortId = useId();
  const [sort, setSort] = useState<ProjectSort>("lastOpenedAt,desc");
  const projects = useProjects(sort);
  const [renaming, setRenaming] = useState<ProjectSummary | null>(null);
  const [deleting, setDeleting] = useState<ProjectSummary | null>(null);
  const remove = useDeleteProject();

  return (
    <div className="mx-auto w-full max-w-[1200px] space-y-6 px-4 py-6 sm:px-6">
      <PageHeader
        title="My projects"
        description="Projects imported on this computer."
        actions={
          <Button asChild>
            <Link href="/import">
              <Plus aria-hidden="true" />
              Import project
            </Link>
          </Button>
        }
      />
      <div className="flex items-center gap-2">
        <Label htmlFor={sortId}>Sort by</Label>
        <NativeSelect
          id={sortId}
          className="w-44"
          value={sort}
          onChange={(e) => setSort(e.target.value as ProjectSort)}
        >
          <option value="lastOpenedAt,desc">Last opened</option>
          <option value="name,asc">Name</option>
          <option value="createdAt,desc">Newest</option>
        </NativeSelect>
      </div>
      <QueryState
        query={projects}
        loading={<Skeleton className="h-40 w-full" />}
        errorTitle="Couldn't load your projects"
        isEmpty={(d) => d.items.length === 0}
        empty={<NoProjects />}
      >
        {(page) => (
          <div className="overflow-x-auto rounded-lg border border-border">
            <table className="w-full text-sm">
              <thead className="bg-surface-2 text-left text-xs text-foreground-muted">
                <tr>
                  <th scope="col" className="px-3 py-2 font-medium">
                    Name
                  </th>
                  <th scope="col" className="px-3 py-2 font-medium">
                    Source
                  </th>
                  <th scope="col" className="px-3 py-2 font-medium">
                    Languages
                  </th>
                  <th scope="col" className="px-3 py-2 font-medium">
                    Status
                  </th>
                  <th scope="col" className="px-3 py-2 font-medium">
                    On disk
                  </th>
                  <th scope="col" className="px-3 py-2 font-medium">
                    Last opened
                  </th>
                  <th scope="col" className="px-3 py-2">
                    <span className="sr-only">Actions</span>
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {page.items.map((p) => (
                  <tr key={p.id}>
                    <td className="px-3 py-2 font-medium">
                      {p.status === "READY" || p.status === "PARTIAL" ? (
                        <Link href={`/projects/${p.id}/files`} className="hover:underline">
                          {p.name}
                        </Link>
                      ) : (
                        p.name
                      )}
                    </td>
                    <td className="px-3 py-2 text-foreground-secondary">
                      {p.sourceType === "GITHUB" ? (
                        <span className="inline-flex items-center gap-1">
                          <GitBranch className="size-3.5" aria-hidden="true" /> GitHub
                        </span>
                      ) : (
                        <span className="inline-flex items-center gap-1">
                          <FileArchive className="size-3.5" aria-hidden="true" /> ZIP
                        </span>
                      )}
                    </td>
                    <td className="px-3 py-2 text-foreground-secondary">
                      {p.primaryLanguages.join(", ") || "—"}
                    </td>
                    <td className="px-3 py-2">
                      <StatusBadge kind={STATUS[p.status].kind} label={STATUS[p.status].label} />
                    </td>
                    <td className="px-3 py-2 text-foreground-secondary">
                      {formatBytes(p.diskUsageBytes)}
                    </td>
                    <td className="px-3 py-2 text-foreground-secondary">
                      {p.lastOpenedAt ? new Date(p.lastOpenedAt).toLocaleString() : "Never"}
                    </td>
                    <td className="px-3 py-2 text-right">
                      <DropdownMenu>
                        <DropdownMenuTrigger asChild>
                          <Button variant="ghost" size="icon" aria-label={`Actions for ${p.name}`}>
                            <MoreHorizontal aria-hidden="true" />
                          </Button>
                        </DropdownMenuTrigger>
                        <DropdownMenuContent align="end">
                          {p.status === "READY" || p.status === "PARTIAL" ? (
                            <DropdownMenuItem asChild>
                              <Link href={`/projects/${p.id}/files`}>Open</Link>
                            </DropdownMenuItem>
                          ) : null}
                          <DropdownMenuItem onSelect={() => setRenaming(p)}>
                            Rename
                          </DropdownMenuItem>
                          <DropdownMenuItem variant="destructive" onSelect={() => setDeleting(p)}>
                            Delete
                          </DropdownMenuItem>
                        </DropdownMenuContent>
                      </DropdownMenu>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </QueryState>
      {remove.isError ? (
        <p role="alert" className="text-sm text-danger">
          {remove.error.message}
        </p>
      ) : null}
      {renaming ? <RenameDialog project={renaming} onClose={() => setRenaming(null)} /> : null}
      <ConfirmDialog
        open={deleting !== null}
        onOpenChange={(open) => !open && setDeleting(null)}
        title={`Delete ${deleting?.name ?? "project"}?`}
        description={
          <p>
            This permanently removes the project&apos;s files, analysis, and any learning data and
            progress for it. The original ZIP or GitHub repository isn&apos;t affected.
          </p>
        }
        typedConfirmation={deleting?.name}
        confirmLabel="Delete project"
        onConfirm={() => {
          if (deleting) remove.mutate({ projectId: deleting.id, confirmName: deleting.name });
          setDeleting(null);
        }}
      />
    </div>
  );
}

function RenameDialog({ project, onClose }: { project: ProjectSummary; onClose: () => void }) {
  const inputId = useId();
  const [name, setName] = useState(project.name);
  const rename = useRenameProject();
  return (
    <AlertDialog open onOpenChange={(open) => !open && onClose()}>
      <AlertDialogContent>
        <form
          onSubmit={(e) => {
            e.preventDefault();
            rename.mutate({ projectId: project.id, name: name.trim() }, { onSuccess: onClose });
          }}
          className="space-y-4"
        >
          <AlertDialogHeader>
            <AlertDialogTitle>Rename project</AlertDialogTitle>
            <AlertDialogDescription>The name is only used in CodeMentor.</AlertDialogDescription>
          </AlertDialogHeader>
          <div className="space-y-1.5">
            <Label htmlFor={inputId}>Name</Label>
            <Input
              id={inputId}
              value={name}
              maxLength={120}
              onChange={(e) => setName(e.target.value)}
              autoFocus
            />
          </div>
          {rename.isError ? (
            <p role="alert" className="text-sm text-danger">
              {rename.error.message}
            </p>
          ) : null}
          <AlertDialogFooter>
            <AlertDialogCancel type="button">Cancel</AlertDialogCancel>
            <Button
              type="submit"
              disabled={!name.trim() || name.trim() === project.name}
              loading={rename.isPending}
            >
              Rename
            </Button>
          </AlertDialogFooter>
        </form>
      </AlertDialogContent>
    </AlertDialog>
  );
}
