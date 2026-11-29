import type { Metadata } from "next";
import { PrivacySettings } from "@/features/settings/PrivacySettings";

export const metadata: Metadata = { title: "Privacy & data" };

export default function PrivacyPage() {
  return <PrivacySettings />;
}
