"use client";

import { useRouter } from "next/navigation";
import { PageHeader } from "@/components/common/PageHeader";
import { useAiAvailability } from "@/features/ai/useAiAvailability";
import { codeHref } from "@/features/code/target";
import { ProjectNav } from "@/features/projects/ProjectNav";
import { useProject } from "@/features/projects/api";
import { ChatThread } from "./ChatThread";

/** S5b Tutor: the project conversation at reading width; citations open the Code workspace. */
export function TutorPage({ projectId }: { projectId: string }) {
  const router = useRouter();
  const project = useProject(projectId);
  const ai = useAiAvailability();
  const reason = ai.reason("TUTOR_CHAT");
  return (
    <div className="mx-auto flex h-[calc(100dvh-3.5rem)] w-full max-w-3xl flex-col gap-3 px-4 pt-6">
      <PageHeader
        title={project.data ? `Ask about ${project.data.name}` : "Tutor"}
        description="Answers come from this project's code, with sources you can open."
      />
      <ProjectNav projectId={projectId} />
      {reason && ai.state !== "checking" ? (
        <p
          role="note"
          className="rounded-md border border-border bg-surface-2 p-2 text-sm text-foreground-secondary"
        >
          {reason}
        </p>
      ) : null}
      <ChatThread
        projectId={projectId}
        className="min-h-0 flex-1 rounded-lg border border-border"
        onCite={(c) =>
          router.push(
            codeHref(projectId, { path: c.path, startLine: c.startLine, endLine: c.endLine }),
          )
        }
        autoFocus
      />
    </div>
  );
}
