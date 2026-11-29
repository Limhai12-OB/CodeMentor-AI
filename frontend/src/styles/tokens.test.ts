// @vitest-environment node
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

/**
 * Guards the WCAG 2.1 AA contrast pairs of DESIGN_SYSTEM.md §2.1 against token edits (P1-15).
 * Reads the hex tokens straight from globals.css for both themes.
 */
const css = readFileSync(join(process.cwd(), "src/app/globals.css"), "utf8");

function tokens(selector: ":root" | ".dark"): Record<string, string> {
  const start = css.indexOf(`${selector} {`);
  const block = css.slice(start, css.indexOf("}", start));
  const result: Record<string, string> = {};
  for (const m of block.matchAll(/--cm-([a-z0-9-]+):\s*(#[0-9a-fA-F]{6})/g)) {
    result[m[1]] = m[2].toLowerCase();
  }
  return result;
}

function luminance(hex: string): number {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

export function contrast(a: string, b: string): number {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (hi + 0.05) / (lo + 0.05);
}

const SURFACES = ["background", "surface-1", "surface-2", "surface-3"];
const TEXT = [
  "foreground",
  "foreground-secondary",
  "foreground-muted",
  "primary",
  "success",
  "warning",
  "danger",
  "info",
  "ai",
];
const SYNTAX = ["comment", "keyword", "string", "number", "type", "function", "annotation"];

describe.each([
  ["dark", tokens(".dark")],
  ["light", tokens(":root")],
] as const)("%s theme tokens", (_name, t) => {
  it("defines every required token", () => {
    for (const name of [...SURFACES, ...TEXT, "input-border", "focus-ring", "primary-foreground"]) {
      expect(t[name], `--cm-${name}`).toMatch(/^#[0-9a-f]{6}$/);
    }
  });

  it.each(TEXT)("%s text is at least 4.5:1 on every surface", (fg) => {
    for (const bg of SURFACES) {
      expect(contrast(t[fg], t[bg]), `${fg} on ${bg}`).toBeGreaterThanOrEqual(4.5);
    }
  });

  it("primary foreground is readable on primary", () => {
    expect(contrast(t["primary-foreground"], t.primary)).toBeGreaterThanOrEqual(4.5);
  });

  it("form control borders and focus ring meet 3:1 (WCAG 1.4.11)", () => {
    expect(contrast(t["input-border"], t["surface-1"])).toBeGreaterThanOrEqual(3);
    expect(contrast(t["input-border"], t.background)).toBeGreaterThanOrEqual(3);
    expect(contrast(t["focus-ring"], t.background)).toBeGreaterThanOrEqual(3);
    expect(contrast(t["focus-ring"], t["surface-1"])).toBeGreaterThanOrEqual(3);
  });

  it.each(SYNTAX)("syntax %s colour is at least 4.5:1 on the editor background", (s) => {
    expect(contrast(t[`syntax-${s}`], t["surface-1"])).toBeGreaterThanOrEqual(4.5);
  });

  it("destructive buttons keep white text readable", () => {
    expect(contrast("#ffffff", t["danger-solid"])).toBeGreaterThanOrEqual(4.5);
  });
});
