import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { AiMarkdown } from "./AiMarkdown";

/** NFR-024 / AC-OV-04: sanitised AI Markdown; only validated, nameable citations become chips. */
const F = "0190a000-0000-7000-8000-0000000000f1";
const paths: Record<string, string> = { [F]: "src/service/PetService.java" };

describe("AiMarkdown", () => {
  it("renders citation markers as chips that open and highlight the range", () => {
    const onCite = vi.fn();
    const onHover = vi.fn();
    render(
      <AiMarkdown
        markdown={`## Purpose\nSaves pets {{cite:${F}:31-40}}.`}
        resolvePath={(id) => paths[id]}
        onCite={onCite}
        onCiteHover={onHover}
      />,
    );
    const chip = screen.getByRole("button", {
      name: /^PetService\.java:31–40, source: src\/service\/PetService\.java lines 31 to 40$/,
    });
    expect(chip).toHaveTextContent("PetService.java:31–40");
    fireEvent.mouseEnter(chip);
    expect(onHover).toHaveBeenCalledWith(expect.objectContaining({ startLine: 31, endLine: 40 }));
    fireEvent.click(chip);
    expect(onCite).toHaveBeenCalledWith({
      fileId: F,
      path: "src/service/PetService.java",
      startLine: 31,
      endLine: 40,
    });
    expect(screen.getByRole("heading", { name: "Purpose" })).toBeInTheDocument();
  });

  it("keeps the same chip element when the parent re-renders on hover, so clicks aren't lost", () => {
    const onCite = vi.fn();
    const md = `See {{cite:${F}:31-40}}.`;
    const { rerender } = render(
      <AiMarkdown markdown={md} resolvePath={(id) => paths[id]} onCite={onCite} />,
    );
    const before = screen.getByRole("button");
    // The highlight from hovering re-renders the parent with new callbacks.
    rerender(
      <AiMarkdown markdown={md} resolvePath={(id) => paths[id]} onCite={(c) => onCite(c)} />,
    );
    expect(screen.getByRole("button")).toBe(before);
    fireEvent.click(before);
    expect(onCite).toHaveBeenCalledTimes(1);
  });

  it("drops citations it can't name and never renders HTML, scripts, images or unsafe links", () => {
    const { container } = render(
      <AiMarkdown
        markdown={
          "Unknown {{cite:0190a000-0000-7000-8000-0000000000ff:1-2}} " +
          '<img src=x onerror="alert(1)"><script>alert(1)</script> ' +
          "[bad](javascript:alert(1)) [ok](https://example.org/doc) ![pic](https://example.org/p.png)"
        }
        resolvePath={(id) => paths[id]}
      />,
    );
    expect(container.querySelector("script, img, [onerror]")).toBeNull();
    expect(container.querySelector('a[href^="javascript"]')).toBeNull();
    expect(screen.queryByRole("button")).toBeNull();
    const ok = screen.getByRole("link", { name: /ok/ });
    expect(ok).toHaveAttribute("href", "https://example.org/doc");
    expect(ok).toHaveAttribute("rel", "noopener noreferrer");
    expect(container.textContent).toContain("bad");
  });
});
