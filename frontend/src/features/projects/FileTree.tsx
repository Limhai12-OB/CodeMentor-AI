"use client";

import { ChevronRight, File, Folder, FolderOpen, LoaderCircle, ShieldAlert } from "lucide-react";
import { Fragment, useRef, useState, type KeyboardEvent } from "react";
import { cn } from "@/lib/utils";
import { useFileTree, type TreeNode } from "./api";

/**
 * Lazy, flat ARIA tree of project files (items are siblings with aria-level, so each item's
 * accessible name is just its own row) (SCREEN_SPECIFICATION.md S5, UX §9): folders load their children
 * when expanded. Keyboard: ↑/↓ move, → expands or enters, ← collapses or goes to the parent,
 * Home/End, Enter/Space opens a file. Roving tabindex: exactly one item is tabbable.
 */
export function FileTree({
  projectId,
  selected,
  onSelect,
}: {
  projectId: string;
  selected: string | null;
  onSelect: (node: TreeNode) => void;
}) {
  const [expanded, setExpanded] = useState<Set<string>>(new Set());
  const [focused, setFocused] = useState<string | null>(null);
  const root = useRef<HTMLUListElement>(null);

  const toggle = (path: string, open?: boolean) =>
    setExpanded((prev) => {
      const next = new Set(prev);
      const isOpen = open ?? !next.has(path);
      if (isOpen) next.add(path);
      else next.delete(path);
      return next;
    });

  const items = () =>
    Array.from(root.current?.querySelectorAll<HTMLElement>('[role="treeitem"]') ?? []);
  const focusItem = (el: HTMLElement | undefined) => {
    if (!el) return;
    setFocused(el.dataset.path ?? null);
    el.focus();
  };

  const onKeyDown = (e: KeyboardEvent<HTMLUListElement>) => {
    const target = (e.target as HTMLElement).closest<HTMLElement>('[role="treeitem"]');
    if (!target) return;
    const list = items();
    const i = list.indexOf(target);
    const path = target.dataset.path ?? "";
    const isDir = target.dataset.kind === "DIR";
    const isOpen = target.getAttribute("aria-expanded") === "true";
    switch (e.key) {
      case "ArrowDown":
        focusItem(list[i + 1]);
        break;
      case "ArrowUp":
        focusItem(list[i - 1]);
        break;
      case "Home":
        focusItem(list[0]);
        break;
      case "End":
        focusItem(list[list.length - 1]);
        break;
      case "ArrowRight":
        if (isDir && !isOpen) toggle(path, true);
        else if (isDir) focusItem(list[i + 1]);
        break;
      case "ArrowLeft":
        if (isDir && isOpen) toggle(path, false);
        else
          focusItem(
            list.find(
              (el) => el.dataset.path === path.slice(0, Math.max(path.lastIndexOf("/"), 0)),
            ),
          );
        break;
      case "Enter":
      case " ":
        target.click();
        break;
      default:
        return;
    }
    e.preventDefault();
  };

  return (
    <ul ref={root} role="tree" aria-label="Project files" className="text-sm" onKeyDown={onKeyDown}>
      <Level
        projectId={projectId}
        path=""
        depth={0}
        expanded={expanded}
        toggle={toggle}
        selected={selected}
        focused={focused}
        onSelect={onSelect}
        setFocused={setFocused}
      />
    </ul>
  );
}

function Level({
  projectId,
  path,
  depth,
  expanded,
  toggle,
  selected,
  focused,
  onSelect,
  setFocused,
}: {
  projectId: string;
  path: string;
  depth: number;
  expanded: Set<string>;
  toggle: (path: string, open?: boolean) => void;
  selected: string | null;
  focused: string | null;
  onSelect: (node: TreeNode) => void;
  setFocused: (path: string) => void;
}) {
  const tree = useFileTree(projectId, path);
  if (tree.isPending) {
    return (
      <li
        role="none"
        className="flex items-center gap-2 py-1 text-foreground-muted"
        style={{ paddingLeft: depth * 16 + 8 }}
      >
        <LoaderCircle className="size-3.5 animate-spin" aria-hidden="true" />
        <span role="status">Loading…</span>
      </li>
    );
  }
  if (tree.isError) {
    return (
      <li role="none" className="py-1 text-danger" style={{ paddingLeft: depth * 16 + 8 }}>
        Couldn&apos;t load this folder.
      </li>
    );
  }
  const nodes = tree.data;
  return (
    <>
      {nodes.map((node, index) => {
        const isDir = node.kind === "DIR";
        const isOpen = expanded.has(node.path);
        const tabbable = focused ? focused === node.path : depth === 0 && index === 0;
        const dim = node.flags.ignored !== null;
        return (
          <Fragment key={node.id}>
            <li
              role="treeitem"
              aria-level={depth + 1}
              aria-expanded={isDir ? isOpen : undefined}
              aria-selected={!isDir ? selected === node.path : undefined}
              data-path={node.path}
              data-kind={node.kind}
              tabIndex={tabbable ? 0 : -1}
              onFocus={(e) => {
                if (e.target === e.currentTarget) setFocused(node.path);
              }}
              onClick={(e) => {
                e.stopPropagation();
                setFocused(node.path);
                if (isDir) toggle(node.path);
                else onSelect(node);
              }}
              className="outline-none [&:focus-visible>div]:ring-2 [&:focus-visible>div]:ring-ring/60"
            >
              <div
                className={cn(
                  "flex cursor-pointer items-center gap-1.5 rounded-md py-1 pr-2 hover:bg-surface-2",
                  selected === node.path && "bg-primary-subtle text-primary",
                  dim && "text-foreground-muted",
                )}
                style={{ paddingLeft: depth * 16 + 4 }}
              >
                {isDir ? (
                  <ChevronRight
                    className={cn("size-3.5 shrink-0 transition-transform", isOpen && "rotate-90")}
                    aria-hidden="true"
                  />
                ) : (
                  <span className="w-3.5 shrink-0" />
                )}
                {isDir ? (
                  isOpen ? (
                    <FolderOpen className="size-4 shrink-0" aria-hidden="true" />
                  ) : (
                    <Folder className="size-4 shrink-0" aria-hidden="true" />
                  )
                ) : (
                  <File className="size-4 shrink-0" aria-hidden="true" />
                )}
                <span className="truncate">{node.name}</span>
                {node.flags.sensitive ? (
                  <ShieldAlert
                    className="size-3.5 shrink-0 text-warning"
                    aria-label="sensitive"
                    role="img"
                  />
                ) : null}
                {dim ? <span className="ml-auto shrink-0 text-xs">ignored</span> : null}
              </div>
            </li>
            {isDir && isOpen ? (
              <Level
                projectId={projectId}
                path={node.path}
                depth={depth + 1}
                expanded={expanded}
                toggle={toggle}
                selected={selected}
                focused={focused}
                onSelect={onSelect}
                setFocused={setFocused}
              />
            ) : null}
          </Fragment>
        );
      })}
    </>
  );
}
