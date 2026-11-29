import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { FolderGit2 } from "lucide-react";
import { describe, expect, it, vi } from "vitest";
import { Button } from "@/components/ui/button";
import { ApiError } from "@/lib/api/client";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { AiLabel } from "./AiLabel";
import { ConfirmDialog } from "./ConfirmDialog";
import { CopyCommand } from "./CopyCommand";
import { EmptyState } from "./EmptyState";
import { ErrorState } from "./ErrorState";
import { formatDuration, JobProgress } from "./JobProgress";
import { StatusBadge } from "./StatusBadge";

describe("EmptyState", () => {
  it("shows title, description and the next action", async () => {
    const { container } = renderWithProviders(
      <EmptyState
        icon={FolderGit2}
        title="No projects yet"
        description="Import a project to start."
        action={<Button>Import project</Button>}
      />,
    );
    expect(screen.getByRole("heading", { name: "No projects yet" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Import project" })).toBeInTheDocument();
    await expectNoA11yViolations(container);
  });
});

describe("ErrorState", () => {
  it("shows the API detail, hint, retry and collapsible correlation ID", async () => {
    const onRetry = vi.fn();
    const error = new ApiError(503, {
      code: "AI_UNAVAILABLE",
      detail: "Ollama isn't running.",
      hint: "Start Ollama.",
      correlationId: "cid-42",
    });
    const { container } = renderWithProviders(
      <ErrorState title="Couldn't load" error={error} onRetry={onRetry} />,
    );
    expect(screen.getByRole("alert")).toHaveTextContent("Ollama isn't running.");
    expect(screen.getByText("Start Ollama.")).toBeInTheDocument();
    expect(screen.getByText("cid-42")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /try again/i }));
    expect(onRetry).toHaveBeenCalledOnce();
    await expectNoA11yViolations(container);
  });

  it("handles non-API errors without leaking internals beyond the message", () => {
    renderWithProviders(<ErrorState error={new Error("Boom")} />);
    expect(screen.getByRole("alert")).toHaveTextContent("Boom");
    expect(screen.queryByText("Details")).not.toBeInTheDocument();
  });
});

describe("StatusBadge", () => {
  it("always renders text, not colour alone", () => {
    renderWithProviders(<StatusBadge kind="danger" label="Failed" />);
    expect(screen.getByText("Failed")).toBeVisible();
  });
});

describe("AiLabel", () => {
  it("announces the model and fallback", () => {
    renderWithProviders(<AiLabel model="llama3.2:3b" fallback />);
    expect(screen.getByText("AI-generated · llama3.2:3b (fallback model)")).toBeInTheDocument();
  });
});

describe("JobProgress", () => {
  it("shows stages, percentage, timing and cancel for running jobs", async () => {
    const onCancel = vi.fn();
    const { container } = renderWithProviders(
      <JobProgress
        title="Importing demo"
        stages={["Extract", "Scan", "Analyze"]}
        currentStage="Scan"
        status="RUNNING"
        progress={0.42}
        elapsedMs={65_000}
        etaMs={90_000}
        onCancel={onCancel}
        cancelLabel="Cancel import"
      />,
    );
    expect(screen.getByRole("progressbar")).toHaveAttribute("aria-valuenow", "42");
    expect(screen.getByText(/42% · 1:05 elapsed · about 1:30 left/)).toBeInTheDocument();
    expect(screen.getByText("(in progress)").closest("li")).toHaveAttribute("aria-current", "step");
    expect(screen.getByText("Extract").closest("li")).toHaveTextContent("(done)");
    await userEvent.click(screen.getByRole("button", { name: "Cancel import" }));
    expect(onCancel).toHaveBeenCalledOnce();
    await expectNoA11yViolations(container);
  });

  it("hides cancel for finished jobs and uses an indeterminate bar without progress", () => {
    renderWithProviders(
      <JobProgress title="Done" stages={["A"]} status="SUCCEEDED" onCancel={() => {}} />,
    );
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(screen.getByRole("progressbar")).not.toHaveAttribute("aria-valuenow");
  });

  it("formats durations", () => {
    expect(formatDuration(5_000)).toBe("0:05");
    expect(formatDuration(3_725_000)).toBe("1:02:05");
  });
});

describe("ConfirmDialog", () => {
  it("enables the destructive action only after the exact name is typed", async () => {
    const onConfirm = vi.fn();
    renderWithProviders(
      <ConfirmDialog
        open
        onOpenChange={() => {}}
        title="Delete demo?"
        description="This removes everything."
        confirmLabel="Delete project"
        typedConfirmation="demo"
        onConfirm={onConfirm}
      />,
    );
    const confirm = screen.getByRole("button", { name: "Delete project" });
    expect(confirm).toBeDisabled();
    await userEvent.type(screen.getByLabelText(/type demo to confirm/i), "dem");
    expect(confirm).toBeDisabled();
    await userEvent.type(screen.getByLabelText(/type demo to confirm/i), "o");
    expect(confirm).toBeEnabled();
    await userEvent.click(confirm);
    expect(onConfirm).toHaveBeenCalledOnce();
  });

  it("starts focus on Cancel, not on the destructive action", () => {
    renderWithProviders(
      <ConfirmDialog
        open
        onOpenChange={() => {}}
        title="Reset?"
        description="Clears progress."
        confirmLabel="Reset"
        onConfirm={() => {}}
      />,
    );
    expect(screen.getByRole("button", { name: "Cancel" })).toHaveFocus();
  });
});

describe("CopyCommand", () => {
  it("copies the command and confirms", async () => {
    const user = userEvent.setup();
    const writeText = vi.spyOn(navigator.clipboard, "writeText");
    renderWithProviders(<CopyCommand command="ollama pull qwen3:4b" />);
    await user.click(screen.getByRole("button", { name: /copy command/i }));
    expect(writeText).toHaveBeenCalledWith("ollama pull qwen3:4b");
    expect(screen.getByRole("status")).toHaveTextContent("Copied");
  });
});
