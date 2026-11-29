import { http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { API_ORIGIN } from "@/lib/api/client";
import type { SystemInfo } from "@/features/system/useSystemInfo";

/** Test fixture matching the backend contract (backend/openapi.json). Tests only. */
export const systemInfoFixture: SystemInfo = {
  version: "0.1.0-SNAPSHOT",
  dataDir: "/Users/test/.codementor/data",
  databaseUrlRedacted: "jdbc:postgresql://localhost:5432/codementor",
  postgresVersion: "17.12 (Debian 17.12-1.pgdg12+1)",
  pgvectorVersion: "0.8.7",
  javaVersion: "21.0.13",
  telemetry: false,
  networkDestinations: [],
};

export const apiUrl = (path: string) => `${API_ORIGIN}${path}`;

export const handlers = [
  http.get(apiUrl("/api/v1/system/info"), () => HttpResponse.json(systemInfoFixture)),
];

export const server = setupServer(...handlers);

/** Simulates the backend being down (fetch rejects). */
export const backendDown = http.get(apiUrl("/api/v1/system/info"), () => HttpResponse.error());
