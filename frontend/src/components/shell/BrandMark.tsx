/** CodeMentor mark: a simple geometric glyph in the accent colour (decorative). */
export function BrandMark() {
  return (
    <svg viewBox="0 0 24 24" className="size-6 shrink-0" aria-hidden="true" focusable="false">
      <rect x="2" y="2" width="20" height="20" rx="5" className="fill-primary" />
      <path
        d="M9.5 8 6 12l3.5 4M14.5 8 18 12l-3.5 4"
        fill="none"
        strokeWidth="2"
        strokeLinecap="round"
        strokeLinejoin="round"
        className="stroke-primary-foreground"
      />
    </svg>
  );
}
