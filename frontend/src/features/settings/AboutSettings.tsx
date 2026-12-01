"use client";

import { PageHeader } from "@/components/common/PageHeader";
import { QueryState } from "@/components/common/QueryState";
import { Skeleton } from "@/components/ui/skeleton";
import { useSystemInfo } from "@/features/system/useSystemInfo";

/** What static analysis resolves, by language (REPOSITORY_PROCESSING §5.3). */
const SUPPORTED: { area: string; items: string[] }[] = [
  {
    area: "Java",
    items: [
      "Classes, interfaces, enums, records, methods, fields and annotations",
      "Spring stereotypes, REST routes, dependency injection by constructor and field, JPA entities and relationships",
      "Calls to methods of the same class or its project superclasses, of fields and parameters with a declared type, and static calls",
    ],
  },
  {
    area: "JavaScript and TypeScript",
    items: [
      "Modules, ES and CommonJS imports and exports, classes, functions, React components and hooks, TypeScript types",
      "Express routes (with router prefixes), Next.js App and Pages routes, NestJS routes and injection",
      "Calls through imports, namespace imports and this; JSX rendering; tsconfig/jsconfig path aliases and workspaces",
    ],
  },
];

/** Explicitly not supported (REPOSITORY_PROCESSING §5.3). */
const NOT_SUPPORTED = [
  "Type inference and generics (a call on a value of unknown type isn't followed)",
  "Overload resolution by argument types and virtual dispatch (calls on an interface point at the interface method)",
  "Reflection, dynamic require(), routes computed at runtime and the runtime effects of decorators",
  "Spring bean selection by qualifier or profile, and wiring through XML or configuration classes",
  "Links across languages (a frontend fetch to a backend route) and call graphs into external libraries",
];

const CONFIDENCE = [
  { label: "confirmed", meaning: "resolved exactly (an import, the same class, a declared type)" },
  { label: "inferred", meaning: "matched by name; probably right, not proven" },
  { label: "one of several", meaning: "more than one candidate matched; CodeMentor doesn't pick" },
  { label: "unresolved", meaning: "the target couldn't be found in the project" },
];

/**
 * Settings › About (S9b): version, and "About analysis": what static analysis can and can't detect
 * (INTERACTION_SPECIFICATION §216, REPOSITORY_PROCESSING §5.3), plus the limits of AI answers and
 * secret detection.
 */
export function AboutSettings() {
  const info = useSystemInfo();
  return (
    <div className="space-y-8">
      <PageHeader
        title="About"
        description="What CodeMentor is, and what its analysis can and can't tell you."
      />

      <section aria-labelledby="about-version" className="space-y-2 text-sm">
        <h2 id="about-version" className="text-lg font-semibold">
          CodeMentor AI
        </h2>
        <QueryState
          query={info}
          loading={<Skeleton className="h-5 w-48" />}
          errorTitle="Version unavailable"
        >
          {(i) => (
            <p>
              Version <span className="font-mono">{i.version}</span>. Runs entirely on this
              computer; AI through your local Ollama.
            </p>
          )}
        </QueryState>
      </section>

      <section aria-labelledby="about-analysis" className="space-y-4 text-sm">
        <h2 id="about-analysis" className="text-lg font-semibold">
          About analysis
        </h2>
        <p className="text-foreground-secondary">
          CodeMentor reads your code without running it (static analysis). The overview, relations,
          code lenses and learning-path anchors come from this analysis, not from the AI.
        </p>
        {SUPPORTED.map((s) => (
          <div key={s.area}>
            <h3 className="font-medium">{s.area}: what is detected</h3>
            <ul className="mt-1 list-disc space-y-1 pl-5">
              {s.items.map((i) => (
                <li key={i}>{i}</li>
              ))}
            </ul>
          </div>
        ))}
        <div>
          <h3 className="font-medium">Not detected</h3>
          <ul className="mt-1 list-disc space-y-1 pl-5">
            {NOT_SUPPORTED.map((i) => (
              <li key={i}>{i}</li>
            ))}
          </ul>
        </div>
        <div>
          <h3 className="font-medium">How sure a relation is</h3>
          <dl className="mt-1 grid grid-cols-[auto_1fr] gap-x-3 gap-y-1">
            {CONFIDENCE.map((c) => (
              <div key={c.label} className="contents">
                <dt className="font-mono text-xs leading-5">{c.label}</dt>
                <dd>{c.meaning}</dd>
              </div>
            ))}
          </dl>
        </div>
        <p className="text-foreground-secondary">
          Files in other languages are listed, viewable and searchable, but not analysed in depth. A
          file that fails to parse still appears, with a diagnostic, and its text is still
          searchable.
        </p>
      </section>

      <section aria-labelledby="about-ai" className="space-y-2 text-sm">
        <h2 id="about-ai" className="text-lg font-semibold">
          AI answers and secrets
        </h2>
        <ul className="list-disc space-y-1 pl-5">
          <li>
            Explanations, lessons, quizzes and grades come from a local model and can be wrong.
            Every file and line reference is checked against your project before it is shown; the
            text around it isn&apos;t.
          </li>
          <li>
            Knowledge estimates come from your graded quiz answers. They are a guide, not a grade,
            and disputed answers don&apos;t count.
          </li>
          <li>
            Files that look like secrets are hidden, and secret values (keys, tokens, passwords in
            assignments) are masked everywhere, including what the AI sees. A secret written as
            plain prose, such as a sentence in a README, isn&apos;t recognised.
          </li>
        </ul>
      </section>
    </div>
  );
}
