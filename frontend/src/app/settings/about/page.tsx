import type { Metadata } from "next";
import { AboutSettings } from "@/features/settings/AboutSettings";

export const metadata: Metadata = { title: "About" };

export default function AboutPage() {
  return <AboutSettings />;
}
