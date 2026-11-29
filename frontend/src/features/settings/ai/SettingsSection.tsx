import type { ReactNode } from "react";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";

/** One independently-saving block of a settings page. */
export function SettingsSection({
  id,
  title,
  description,
  actions,
  children,
}: {
  id: string;
  title: string;
  description?: ReactNode;
  actions?: ReactNode;
  children: ReactNode;
}) {
  return (
    <Card aria-labelledby={`${id}-title`} role="region">
      <CardHeader className="flex flex-row items-start justify-between gap-4 space-y-0">
        <div className="space-y-1">
          <CardTitle className="text-base">
            <h2 id={`${id}-title`}>{title}</h2>
          </CardTitle>
          {description ? <CardDescription>{description}</CardDescription> : null}
        </div>
        {actions ? <div className="flex shrink-0 gap-2">{actions}</div> : null}
      </CardHeader>
      <CardContent>{children}</CardContent>
    </Card>
  );
}

/** Inline result of a save: "Saved", warnings, or the error (FR-152: no silent failures). */
export function SaveFeedback({
  saved,
  error,
  warnings,
}: {
  saved?: boolean;
  error?: Error | null;
  warnings?: { code?: string; message?: string }[];
}) {
  return (
    <div aria-live="polite" className="space-y-1 text-sm">
      {error ? (
        <p role="alert" className="text-danger">
          {error.message}
        </p>
      ) : saved ? (
        <p className="text-success">Saved</p>
      ) : null}
      {warnings?.map((w) => (
        <p key={w.code} className="text-warning">
          {w.message}
        </p>
      ))}
    </div>
  );
}
