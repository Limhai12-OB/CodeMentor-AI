"use client";

import { useRouter } from "next/navigation";
import { useAiAvailability } from "@/features/ai/useAiAvailability";
import { codeHref } from "@/features/code/target";
import { ProjectHeader, SectionIntro } from "@/features/projects/ProjectHeader";
import { ChatThread } from "./ChatThread";

/** S5b Tutor: the project conversation at reading width; citations open the Code workspace. */
export function TutorPage({ projectId }: { projectId: string }) {
  const router = useRouter();
  const ai = useAiAvailability();
  const reason = ai.reason("TUTOR_CHAT");
  return (
    <div className="mx-auto flex h-[calc(100dvh-3.5rem)] w-full max-w-[1400px] flex-col gap-4 px-4 pt-6 pb-4 sm:px-8">
      <ProjectHeader projectId={projectId} section="Tutor" />
      <SectionIntro>
        Answers come from this project&apos;s code, with sources you can open.
      </SectionIntro>
      {reason && ai.state !== "checking" ? (
        <p
          role="note"
          className="mx-auto w-full max-w-3xl rounded-md border border-border bg-surface-2 p-2 text-sm text-foreground-secondary"
        >
          {reason}
        </p>
      ) : null}
      <ChatThread
        projectId={projectId}
        className="mx-auto min-h-0 w-full max-w-3xl flex-1 rounded-xl border border-border bg-surface-1"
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
