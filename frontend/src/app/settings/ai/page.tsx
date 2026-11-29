import type { Metadata } from "next";
import { AiSettings } from "@/features/settings/ai/AiSettings";

export const metadata: Metadata = { title: "AI & models" };

export default function AiSettingsPage() {
  return <AiSettings />;
}
