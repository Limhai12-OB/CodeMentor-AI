/** Formatting helpers shared by features. */

/** Bytes as decimal GB/MB, e.g. 2_600_000_000 → "2.6 GB" (matches how Ollama reports sizes). */
export function formatBytes(bytes: number | null | undefined): string {
  if (bytes == null || !Number.isFinite(bytes)) return "—";
  if (bytes >= 1e9) return `${(bytes / 1e9).toFixed(1)} GB`;
  if (bytes >= 1e6) return `${Math.round(bytes / 1e6)} MB`;
  return `${Math.round(bytes / 1e3)} KB`;
}

/** Milliseconds as "850 ms" or "2.4 s". */
export function formatMs(ms: number | null | undefined): string {
  if (ms == null) return "—";
  return ms < 1000 ? `${Math.round(ms)} ms` : `${(ms / 1000).toFixed(1)} s`;
}

/** Minutes until an ISO timestamp, e.g. "in 4 min"; "soon" when under a minute or past. */
export function formatUntil(iso: string | null | undefined, now: number = Date.now()): string {
  if (!iso) return "—";
  const minutes = Math.round((new Date(iso).getTime() - now) / 60_000);
  if (!Number.isFinite(minutes)) return "—";
  if (minutes > 60 * 24 * 365) return "kept loaded";
  if (minutes < 1) return "soon";
  return `in ${minutes} min`;
}
