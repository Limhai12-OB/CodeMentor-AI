import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { AppearanceSettings } from "./AppearanceSettings";

describe("AppearanceSettings", () => {
  it("defaults to dark and persists the chosen theme", async () => {
    const { container } = renderWithProviders(<AppearanceSettings />);
    expect(screen.getByRole("radio", { name: /dark/i })).toBeChecked();
    await userEvent.click(screen.getByRole("radio", { name: /light/i }));
    expect(screen.getByRole("radio", { name: /light/i })).toBeChecked();
    expect(window.localStorage.getItem("cm.theme")).toBe("light");
    await expectNoA11yViolations(container);
  });

  it("is keyboard operable", async () => {
    const user = userEvent.setup();
    renderWithProviders(<AppearanceSettings />);
    await user.tab();
    expect(screen.getByRole("radio", { name: /dark/i })).toHaveFocus();
    await user.keyboard("{ArrowDown}");
    expect(screen.getByRole("radio", { name: /light/i })).toHaveFocus();
    await user.keyboard(" ");
    expect(screen.getByRole("radio", { name: /light/i })).toBeChecked();
  });
});
