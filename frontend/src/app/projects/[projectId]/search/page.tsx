import type { Metadata } from "next";
import { Suspense } from "react";
import { SearchRoute } from "@/features/search/SearchRoute";

export const metadata: Metadata = { title: "Search" };

/** Project search (S5a). Query and filters live in the URL; data loads client-side. */
export default function ProjectSearchPage() {
  return (
    <Suspense>
      <SearchRoute />
    </Suspense>
  );
}
