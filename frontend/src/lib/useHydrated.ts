import { useSyncExternalStore } from "react";

const subscribeNever = () => () => {};

/**
 * False during server rendering and hydration, true afterwards. Use it before rendering data that
 * only the client has (e.g. a query cache filled elsewhere), so the first client render matches
 * the server HTML.
 */
export function useHydrated(): boolean {
  return useSyncExternalStore(
    subscribeNever,
    () => true,
    () => false,
  );
}
