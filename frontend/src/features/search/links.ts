/** Link to the Files page with a file open and a line range marked. */
export function filesHref(
  projectId: string,
  r: { path: string; startLine: number; endLine: number },
): string {
  const p = new URLSearchParams({ path: r.path, from: String(r.startLine), to: String(r.endLine) });
  return `/projects/${projectId}/files?${p.toString()}`;
}
