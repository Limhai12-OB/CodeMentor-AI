"use client";

import { PageHeader } from "@/components/common/PageHeader";
import { ConnectionSection } from "./ConnectionSection";
import { HealthSection } from "./HealthSection";
import { LoadedModelsSection, ModelsSection } from "./ModelsSection";
import { ResourcesSection } from "./ResourcesSection";
import { RoutingSection } from "./RoutingSection";

/** Settings › AI & models (SCREEN_SPECIFICATION.md S9; FR-131–FR-138). */
export function AiSettings() {
  return (
    <div className="space-y-4">
      <PageHeader
        title="AI & models"
        description="CodeMentor uses Ollama on this computer. Nothing is sent to cloud AI services."
      />
      <ConnectionSection />
      <ModelsSection />
      <RoutingSection />
      <HealthSection />
      <ResourcesSection />
      <LoadedModelsSection />
    </div>
  );
}
