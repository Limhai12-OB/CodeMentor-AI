import type { Metadata } from "next";
import { ProjectsPage } from "@/features/projects/ProjectsPage";

export const metadata: Metadata = { title: "My projects" };

export default function Projects() {
  return <ProjectsPage />;
}
