import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterAll, afterEach, beforeAll } from "vitest";
import { server } from "./msw";

// MSW intercepts fetch in tests only; product code never uses mock data.
beforeAll(() => server.listen({ onUnhandledFrame: "error" }));
const hasDom = typeof window !== "undefined";

afterEach(() => {
  if (hasDom) {
    cleanup();
    window.localStorage.clear();
  }
  server.resetHandlers();
});
afterAll(() => server.close());

// jsdom lacks these browser APIs used by Radix and our hooks.
if (hasDom) {
  if (!window.matchMedia) {
    Object.defineProperty(window, "matchMedia", {
      writable: true,
      value: (query: string) => ({
        matches: query.includes("min-width: 1280px"),
        media: query,
        onchange: null,
        addEventListener: () => {},
        removeEventListener: () => {},
        addListener: () => {},
        removeListener: () => {},
        dispatchEvent: () => false,
      }),
    });
  }

  class ResizeObserverStub {
    observe() {}
    unobserve() {}
    disconnect() {}
  }
  globalThis.ResizeObserver ??= ResizeObserverStub as unknown as typeof ResizeObserver;
  Element.prototype.scrollIntoView ??= () => {};
  Element.prototype.hasPointerCapture ??= () => false;
  Element.prototype.releasePointerCapture ??= () => {};
}
