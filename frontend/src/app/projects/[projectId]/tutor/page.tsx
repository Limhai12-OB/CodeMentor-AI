import type { Metadata } from "next";
import { Suspense } from "react";
import { TutorRoute } from "@/features/tutor/TutorRoute";

export const metadata: Metadata = { title: "Tutor" };

/** Project tutor (S5b). Data loads client-side. */
export default function ProjectTutorPage() {
  return (
    <Suspense>
      <TutorRoute />
    </Suspense>
  );
}
