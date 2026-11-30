import type { Metadata } from "next";
import { Suspense } from "react";
import { LessonRoute } from "@/features/lesson/LessonRoute";

export const metadata: Metadata = { title: "Lesson" };

/** S6 Lesson. Data loads client-side. */
export default function LessonPageRoute() {
  return (
    <Suspense>
      <LessonRoute />
    </Suspense>
  );
}
