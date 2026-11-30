/**
 * Monaco, bundled locally (FRONTEND_ARCHITECTURE §12–13: no CDN, no runtime network requests).
 * Only the core editor API, the read-only features we use and Monarch tokenizers for common
 * languages are imported; language services with their own workers (TS/JSON/CSS/HTML) are not,
 * since the viewer never edits. Loaded on demand from `CodeViewer` (`import()`), never on the server.
 */
import * as monaco from "monaco-editor/editor/editor.api.js";
import "monaco-editor/features/codelens/register.js";
import "monaco-editor/features/find/register.js";
import "monaco-editor/features/folding/register.js";
import "monaco-editor/features/hover/register.js";
import "monaco-editor/features/bracketMatching/register.js";
import "monaco-editor/features/wordHighlighter/register.js";
import "monaco-editor/features/gotoLine/register.js";
import "monaco-editor/features/clipboard/register.js";
import "monaco-editor/features/contextmenu/register.js";
import "monaco-editor/features/codicon/register.js";
import "monaco-editor/languages/definitions/java/register.js";
import "monaco-editor/languages/definitions/kotlin/register.js";
import "monaco-editor/languages/definitions/javascript/register.js";
import "monaco-editor/languages/definitions/typescript/register.js";
import "monaco-editor/languages/definitions/python/register.js";
import "monaco-editor/languages/definitions/go/register.js";
import "monaco-editor/languages/definitions/html/register.js";
import "monaco-editor/languages/definitions/css/register.js";
import "monaco-editor/languages/definitions/scss/register.js";
import "monaco-editor/languages/definitions/xml/register.js";
import "monaco-editor/languages/definitions/yaml/register.js";
import "monaco-editor/languages/definitions/markdown/register.js";
import "monaco-editor/languages/definitions/shell/register.js";
import "monaco-editor/languages/definitions/sql/register.js";
import "monaco-editor/languages/definitions/dockerfile/register.js";
import "monaco-editor/languages/definitions/ini/register.js";

declare global {
  interface Window {
    MonacoEnvironment?: { getWorker: (workerId: string, label: string) => Worker };
  }
}

// The core editor worker only (diffing, word ranges); bundled, served from our own origin.
window.MonacoEnvironment = {
  getWorker: () =>
    new Worker(new URL("monaco-editor/editor/editor.worker.js", import.meta.url), {
      type: "module",
    }),
};

/** DESIGN_SYSTEM §2.1 syntax colours (contrast-checked against surface-1). */
monaco.editor.defineTheme("codementor-dark", {
  base: "vs-dark",
  inherit: true,
  rules: [
    { token: "", foreground: "E6EAF0" },
    { token: "comment", foreground: "8A94A3", fontStyle: "italic" },
    { token: "keyword", foreground: "C49BFF" },
    { token: "string", foreground: "9AD18B" },
    { token: "number", foreground: "F0B37E" },
    { token: "constant", foreground: "F0B37E" },
    { token: "type", foreground: "7CC7FF" },
    { token: "type.identifier", foreground: "7CC7FF" },
    { token: "function", foreground: "5ED6C8" },
    { token: "annotation", foreground: "E5C07B" },
    { token: "metatag", foreground: "E5C07B" },
  ],
  colors: {
    "editor.background": "#151A21",
    "editor.foreground": "#E6EAF0",
    "editor.selectionBackground": "#3CCFBF38",
    "editorLineNumber.foreground": "#8A94A3",
    "editorLineNumber.activeForeground": "#E6EAF0",
  },
});
monaco.editor.defineTheme("codementor-light", {
  base: "vs",
  inherit: true,
  rules: [
    { token: "", foreground: "141820" },
    { token: "comment", foreground: "5A6371", fontStyle: "italic" },
    { token: "keyword", foreground: "7A3EC2" },
    { token: "string", foreground: "2F7A1F" },
    { token: "number", foreground: "9A4D00" },
    { token: "constant", foreground: "9A4D00" },
    { token: "type", foreground: "1E58B5" },
    { token: "type.identifier", foreground: "1E58B5" },
    { token: "function", foreground: "0B6F66" },
    { token: "annotation", foreground: "855800" },
    { token: "metatag", foreground: "855800" },
  ],
  colors: {
    "editor.background": "#FFFFFF",
    "editor.foreground": "#141820",
    "editor.selectionBackground": "#09685F2E",
    "editorLineNumber.foreground": "#5A6371",
    "editorLineNumber.activeForeground": "#141820",
  },
});

/** Backend language id → Monaco language id (plaintext when we have no tokenizer). */
export function monacoLanguage(language: string | null | undefined, path: string): string {
  const l = (language ?? "").toLowerCase();
  const known: Record<string, string> = {
    java: "java",
    kotlin: "kotlin",
    javascript: "javascript",
    jsx: "javascript",
    typescript: "typescript",
    tsx: "typescript",
    python: "python",
    go: "go",
    html: "html",
    css: "css",
    scss: "scss",
    xml: "xml",
    yaml: "yaml",
    markdown: "markdown",
    shell: "shell",
    sql: "sql",
    dockerfile: "dockerfile",
    properties: "ini",
    ini: "ini",
  };
  if (known[l]) return known[l];
  const ext = path.slice(path.lastIndexOf(".") + 1).toLowerCase();
  const byExt: Record<string, string> = {
    ts: "typescript",
    tsx: "typescript",
    js: "javascript",
    jsx: "javascript",
    mjs: "javascript",
    cjs: "javascript",
    md: "markdown",
    yml: "yaml",
    sh: "shell",
    properties: "ini",
  };
  return byExt[ext] ?? "plaintext";
}

export { monaco };
