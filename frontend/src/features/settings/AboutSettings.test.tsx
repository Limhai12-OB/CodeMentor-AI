import { screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { systemInfoFixture } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { AboutSettings } from "./AboutSettings";

describe("Settings › About (P10-14)", () => {
  it("shows the version and what analysis can and can't detect", async () => {
    const { container } = renderWithProviders(<AboutSettings />);
    expect(await screen.findByText(systemInfoFixture.version as string)).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "About analysis" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Not detected" })).toBeInTheDocument();
    expect(screen.getByText(/Type inference and generics/)).toBeInTheDocument();
    expect(screen.getByText("inferred")).toBeInTheDocument();
    expect(screen.getByText(/matched by name; probably right, not proven/)).toBeInTheDocument();
    expect(screen.getByText(/A secret written as plain prose/)).toBeInTheDocument();
    await expectNoA11yViolations(container);
  });
});
