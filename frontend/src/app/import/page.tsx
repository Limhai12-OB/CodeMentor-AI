import type { Metadata } from "next";
import { Suspense } from "react";
import { ImportPage } from "@/features/import/ImportPage";

export const metadata: Metadata = { title: "Import a project" };

export default function Import() {
  return (
    <Suspense>
      <ImportPage />
    </Suspense>
  );
}
