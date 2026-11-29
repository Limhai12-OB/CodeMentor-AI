/** Formats an ISO date (yyyy-mm-dd) for display. */
export function formatDate(iso: string): string {
  const [year, month, day] = iso.split("-");
  return `${day}.${month}.${year}`;
}
