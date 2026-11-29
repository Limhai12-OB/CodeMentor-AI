import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { Gallery } from "@/features/dev/Gallery";

export const metadata: Metadata = { title: "Component gallery" };

/**
 * Dev-only component gallery (DESIGN_SYSTEM.md §6): every shared component in its states, used for
 * visual review and Playwright screenshot/accessibility checks. Not available in production
 * builds unless NEXT_PUBLIC_ENABLE_GALLERY=1.
 */
export default function GalleryPage() {
  if (process.env.NODE_ENV === "production" && process.env.NEXT_PUBLIC_ENABLE_GALLERY !== "1") {
    notFound();
  }
  return <Gallery />;
}
