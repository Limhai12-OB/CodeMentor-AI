"use client";

import { useTheme } from "next-themes";
import { useEffect, useRef, useState } from "react";
import { Skeleton } from "@/components/ui/skeleton";
import type * as Monaco from "monaco-editor/editor/editor.api.js";

export type LineRange = { startLine: number; endLine: number };
export type MaskedRange = { line: number; startCol: number; endCol: number };
export type LensSymbol = { id: string; name: string; line: number };
export type ContextAction =
  "explain-symbol" | "explain-selection" | "show-relations" | "find-references";

const CONTEXT_ACTIONS: { id: ContextAction; label: string; order: number }[] = [
  { id: "explain-symbol", label: "Explain this symbol", order: 1 },
  { id: "explain-selection", label: "Explain selection", order: 2 },
  { id: "show-relations", label: "Show relations", order: 3 },
  { id: "find-references", label: "Find references in search", order: 4 },
];

export interface CodeViewerProps {
  path: string;
  language: string | null;
  content: string;
  maskedRanges: MaskedRange[];
  /** The current Deep Dive target (subtle highlight). */
  target?: LineRange | null;
  /** Ranges cited by the current answer (warning-subtle + left marker). */
  cited?: LineRange[];
  /** A citation the pointer is on (stronger highlight). */
  hovered?: LineRange | null;
  /** Scroll so this line is visible (centred). */
  reveal?: { line: number; nonce: number } | null;
  /** "✦ Explain" code lenses above declarations. */
  lenses?: LensSymbol[];
  onLens?: (symbol: LensSymbol) => void;
  /** Ctrl/Cmd-click on a word: go to its definition (FR-074). */
  onDefinition?: (pos: { line: number; column: number }) => void;
  /** Editor context-menu actions (S5): the cursor line and the selected lines, if any. */
  onContextAction?: (
    action: ContextAction,
    at: { line: number; column: number; word: string | null; selection: LineRange | null },
  ) => void;
  /** A multi-line selection (or null when cleared), in 1-based lines. */
  onSelection?: (range: (LineRange & { top: number; left: number }) | null) => void;
}

/**
 * Read-only Monaco viewer (DESIGN_SYSTEM `CodeViewer`, FRONTEND_ARCHITECTURE §5): themes follow the
 * app, masked secrets are decorated, and the target/cited/hovered ranges are highlighted. File text
 * only ever goes into Monaco's text model, never into HTML (§13).
 */
export function CodeViewer(props: CodeViewerProps) {
  const host = useRef<HTMLDivElement>(null);
  const editorRef = useRef<Monaco.editor.IStandaloneCodeEditor | null>(null);
  const monacoRef = useRef<typeof Monaco | null>(null);
  const decorations = useRef<Monaco.editor.IEditorDecorationsCollection | null>(null);
  const lensDisposable = useRef<Monaco.IDisposable | null>(null);
  const callbacks = useRef(props);
  const [ready, setReady] = useState(false);
  const { resolvedTheme } = useTheme();
  const theme = resolvedTheme === "light" ? "codementor-light" : "codementor-dark";

  useEffect(() => {
    callbacks.current = props;
  });

  // Create the editor once.
  useEffect(() => {
    let disposed = false;
    let editor: Monaco.editor.IStandaloneCodeEditor | null = null;
    void import("./monaco").then(({ monaco }) => {
      if (disposed || !host.current) return;
      monacoRef.current = monaco;
      editor = monaco.editor.create(host.current, {
        readOnly: true,
        domReadOnly: true,
        automaticLayout: true,
        minimap: { enabled: false },
        scrollBeyondLastLine: false,
        fontFamily: "var(--font-mono), ui-monospace, SFMono-Regular, Menlo, monospace",
        fontSize: 13,
        lineHeight: 20,
        fontLigatures: false,
        renderLineHighlight: "none",
        codeLens: true,
        contextmenu: true,
        links: false,
        theme,
        ariaLabel: "Code viewer (read-only)",
      });
      editorRef.current = editor;
      decorations.current = editor.createDecorationsCollection();
      editor.onDidChangeCursorSelection((e) => {
        const s = e.selection;
        if (
          s.isEmpty() ||
          (s.startLineNumber === s.endLineNumber && s.startColumn === s.endColumn)
        ) {
          callbacks.current.onSelection?.(null);
          return;
        }
        const end =
          s.endColumn === 1 && s.endLineNumber > s.startLineNumber
            ? s.endLineNumber - 1
            : s.endLineNumber;
        const pos = editor!.getScrolledVisiblePosition({
          lineNumber: s.endLineNumber,
          column: s.endColumn,
        });
        callbacks.current.onSelection?.({
          startLine: s.startLineNumber,
          endLine: end,
          top: pos?.top ?? 0,
          left: pos?.left ?? 0,
        });
      });
      // Ctrl/Cmd-click → definition (FR-074).
      editor.onMouseDown((e) => {
        if (!(e.event.metaKey || e.event.ctrlKey) || !e.target.position) return;
        callbacks.current.onDefinition?.({
          line: e.target.position.lineNumber,
          column: e.target.position.column,
        });
      });
      // Context menu: only our learning actions (S5), no editing commands exist in a read-only viewer.
      // Actions use where the menu was opened (the cursor may not move on right-click).
      let menuAt: Monaco.IPosition | null = null;
      editor.onContextMenu((e) => {
        menuAt = e.target.position;
      });
      for (const a of CONTEXT_ACTIONS) {
        editor.addAction({
          id: `codementor.${a.id}`,
          label: a.label,
          contextMenuGroupId: "1_codementor",
          contextMenuOrder: a.order,
          run: (ed) => {
            const pos = menuAt ?? ed.getPosition();
            if (!pos) return;
            const sel = ed.getSelection();
            const word = ed.getModel()?.getWordAtPosition(pos)?.word ?? null;
            const selection =
              sel && !sel.isEmpty()
                ? { startLine: sel.startLineNumber, endLine: sel.endLineNumber }
                : null;
            callbacks.current.onContextAction?.(a.id, {
              line: pos.lineNumber,
              column: pos.column,
              word,
              selection,
            });
          },
        });
      }
      setReady(true);
    });
    return () => {
      disposed = true;
      lensDisposable.current?.dispose();
      editor?.getModel()?.dispose();
      editor?.dispose();
      editorRef.current = null;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps -- created once; options update below
  }, []);

  // Content and language.
  useEffect(() => {
    const editor = editorRef.current;
    const monaco = monacoRef.current;
    if (!ready || !editor || !monaco) return;
    void import("./monaco").then(({ monacoLanguage }) => {
      const old = editor.getModel();
      const model = monaco.editor.createModel(
        props.content,
        monacoLanguage(props.language, props.path),
      );
      editor.setModel(model);
      old?.dispose();
    });
  }, [ready, props.content, props.language, props.path]);

  useEffect(() => {
    monacoRef.current?.editor.setTheme(theme);
  }, [theme]);

  // Decorations: masked secrets, target, cited, hovered.
  useEffect(() => {
    const monaco = monacoRef.current;
    if (!ready || !monaco || !decorations.current) return;
    const d: Monaco.editor.IModelDeltaDecoration[] = [];
    for (const m of props.maskedRanges) {
      d.push({
        range: new monaco.Range(m.line, m.startCol, m.line, m.endCol),
        options: { inlineClassName: "cm-masked", hoverMessage: { value: "Secret value hidden" } },
      });
    }
    const whole = (r: LineRange, className: string, marker?: string) => ({
      range: new monaco.Range(r.startLine, 1, r.endLine, 1),
      options: { isWholeLine: true, className, linesDecorationsClassName: marker },
    });
    if (props.target) d.push(whole(props.target, "cm-target"));
    for (const c of props.cited ?? []) d.push(whole(c, "cm-cited", "cm-cited-marker"));
    if (props.hovered) d.push(whole(props.hovered, "cm-hovered", "cm-cited-marker"));
    decorations.current.set(d);
  }, [ready, props.content, props.maskedRanges, props.target, props.cited, props.hovered]);

  // Code lenses ("✦ Explain") above declarations.
  useEffect(() => {
    const monaco = monacoRef.current;
    const editor = editorRef.current;
    if (!ready || !monaco || !editor) return;
    lensDisposable.current?.dispose();
    const lenses = props.lenses ?? [];
    if (lenses.length === 0) return;
    const command = editor.addCommand(0, (_ctx: unknown, id: string) => {
      const s = (callbacks.current.lenses ?? []).find((l) => l.id === id);
      if (s) callbacks.current.onLens?.(s);
    });
    // Any language: the model (and so its language) may be set after this effect runs.
    lensDisposable.current = monaco.languages.registerCodeLensProvider("*", {
      provideCodeLenses: (model) =>
        model === editor.getModel()
          ? {
              lenses: lenses.map((l) => ({
                range: new monaco.Range(l.line, 1, l.line, 1),
                command: { id: command ?? "", title: `✦ Explain ${l.name}`, arguments: [l.id] },
              })),
              dispose: () => {},
            }
          : { lenses: [], dispose: () => {} },
    });
  }, [ready, props.lenses, props.content, props.language, props.path]);

  // Reveal a line on request.
  useEffect(() => {
    if (!ready || !props.reveal) return;
    editorRef.current?.revealLineInCenter(props.reveal.line);
  }, [ready, props.reveal]);

  return (
    <div className="relative h-full min-h-48 w-full">
      {!ready ? <Skeleton className="absolute inset-2" /> : null}
      <div ref={host} className="h-full w-full" data-testid="code-viewer" />
    </div>
  );
}
