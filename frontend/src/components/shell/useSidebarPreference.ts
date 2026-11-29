"use client";

import { useCallback, useSyncExternalStore } from "react";

const STORAGE_KEY = "cm.sidebar.collapsed";
const listeners = new Set<() => void>();

function read(): boolean {
  try {
    return window.localStorage.getItem(STORAGE_KEY) === "true";
  } catch {
    return false;
  }
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  window.addEventListener("storage", listener);
  return () => {
    listeners.delete(listener);
    window.removeEventListener("storage", listener);
  };
}

/**
 * Persisted "collapse sidebar to icon rail" preference (applies at ≥ 1280 px; narrower widths use
 * the rail or drawer automatically, UX_SPECIFICATION.md §8).
 */
export function useSidebarPreference(): [boolean, (collapsed: boolean) => void] {
  const collapsed = useSyncExternalStore(subscribe, read, () => false);
  const setCollapsed = useCallback((value: boolean) => {
    try {
      window.localStorage.setItem(STORAGE_KEY, String(value));
    } catch {
      // storage unavailable (private mode): preference is not persisted
    }
    listeners.forEach((l) => l());
  }, []);
  return [collapsed, setCollapsed];
}
