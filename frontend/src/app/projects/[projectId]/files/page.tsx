import { redirect } from "next/navigation";
import { Suspense } from "react";

type Params = Promise<{ projectId: string }>;
type SearchParams = Promise<Record<string, string | string[] | undefined>>;

/**
 * The Phase 3 Files page became the Code workspace (S5). Old links (`?path=&from=&to=`) keep working:
 * they're redirected with the range mapped to `line`/`end`. Request data is read inside Suspense
 * (Cache Components: runtime data can't be read during prerendering).
 */
export default function ProjectFilesRedirect({
  params,
  searchParams,
}: {
  params: Params;
  searchParams: SearchParams;
}) {
  return (
    <Suspense>
      <Redirect params={params} searchParams={searchParams} />
    </Suspense>
  );
}

async function Redirect({
  params,
  searchParams,
}: {
  params: Params;
  searchParams: SearchParams;
}): Promise<null> {
  const { projectId } = await params;
  const sp = await searchParams;
  const one = (k: string) => (typeof sp[k] === "string" ? (sp[k] as string) : undefined);
  const next = new URLSearchParams();
  const path = one("path");
  if (path) next.set("path", path);
  const from = one("from") ?? one("line");
  const to = one("to") ?? one("end");
  if (from && /^\d+$/.test(from)) next.set("line", from);
  if (to && /^\d+$/.test(to)) next.set("end", to);
  const query = next.toString();
  redirect(`/projects/${encodeURIComponent(projectId)}/code${query ? `?${query}` : ""}`);
}
