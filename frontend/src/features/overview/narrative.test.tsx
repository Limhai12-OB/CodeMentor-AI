import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it, vi } from "vitest";
import { aiStatusFixture, apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { NarrativeCard } from "./NarrativeCard";

/** FR-048, AC-OV-03/04: the Overview AI summary — generate, citations into the code, AI unavailable. */
const ID = "0190a000-0000-7000-8000-000000000001";
const F = "0190a000-0000-7000-8000-0000000000f1";
const push = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, replace: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const notGenerated = () =>
  http.get(apiUrl(`/api/v1/projects/${ID}/overview/narrative`), () =>
    HttpResponse.json(
      { status: 404, code: "NARRATIVE_NOT_GENERATED", detail: "No AI summary yet." },
      { status: 404 },
    ),
  );

describe("Overview AI summary", () => {
  it("generates a summary whose citations open the code (AC-OV-04)", async () => {
    let body: unknown = null;
    server.use(
      notGenerated(),
      http.post(apiUrl(`/api/v1/projects/${ID}/overview/narrative`), async ({ request }) => {
        body = await request.json();
        const events = [
          [
            "meta",
            {
              generationId: "g",
              model: "qwen3:4b",
              fallbackUsed: false,
              taskType: "EXPLANATION",
              evidence: [
                {
                  id: "E1",
                  fileId: F,
                  path: "petshop/README.md",
                  startLine: 1,
                  endLine: 20,
                  symbol: null,
                  retrievedVia: "README",
                },
              ],
              relatedCode: [],
              limitedEvidence: false,
              cached: false,
            },
          ],
          ["delta", { text: `## What this project is\nA pet shop {{cite:${F}:1-20}}.` }],
          [
            "done",
            {
              id: "n1",
              markdown: `## What this project is\nA pet shop {{cite:${F}:1-20}}.`,
              citations: [
                { marker: "m", fileId: F, path: "petshop/README.md", startLine: 1, endLine: 20 },
              ],
              outcome: "OK",
            },
          ],
        ];
        return new HttpResponse(
          events.map(([e, d]) => `event: ${e}\ndata: ${JSON.stringify(d)}\n\n`).join(""),
          { headers: { "Content-Type": "text/event-stream" } },
        );
      }),
    );
    const { container } = renderWithProviders(<NarrativeCard projectId={ID} />);
    await userEvent.click(await screen.findByRole("button", { name: /Generate summary/ }));
    const region = screen.getByRole("region", { name: "AI summary" });
    const chip = await within(region).findByRole("button", {
      name: /^README\.md:1–20, source: petshop\/README\.md lines 1 to 20$/,
    });
    expect(body).toEqual({ regenerate: false });
    expect(within(region).getByText(/AI-generated · qwen3:4b/)).toBeInTheDocument();
    await userEvent.click(chip);
    expect(push).toHaveBeenCalledWith(
      `/projects/${ID}/code?path=petshop%2FREADME.md&line=1&end=20`,
    );
    await expectNoA11yViolations(container);
  });

  it("explains that AI is unavailable with a link to Settings (AC-OV-03)", async () => {
    server.use(
      notGenerated(),
      http.get(apiUrl("/api/v1/ai/status"), () =>
        HttpResponse.json({ ...aiStatusFixture, state: "UNAVAILABLE", ollamaReachable: false }),
      ),
    );
    renderWithProviders(<NarrativeCard projectId={ID} />);
    expect(await screen.findByText(/Ollama isn't running/)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "AI settings" })).toHaveAttribute(
      "href",
      "/settings/ai",
    );
    expect(screen.queryByRole("button", { name: /Generate summary/ })).not.toBeInTheDocument();
  });
});
