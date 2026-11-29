package com.codementor.analysis.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.analysis.internal.Facts.AnalyzedFile;
import com.codementor.analysis.internal.Facts.RelationRow;
import com.codementor.analysis.internal.Facts.Resolved;
import com.codementor.analysis.internal.Facts.SymbolRow;
import com.codementor.codeintel.CodeModel.SourceFile;
import com.codementor.codeintel.internal.JsTsAnalyzer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** JS/TS import resolution and call rules (RP §5.1, §5.3; P4-31, AC-INT-03). */
class JsResolverTest {

  final JsTsAnalyzer analyzer = new JsTsAnalyzer();

  /** A small project: code files are analyzed, config files are passed as configs. */
  final class Project {
    final Map<String, String> files = new LinkedHashMap<>();
    final Map<String, UUID> ids = new HashMap<>();
    Resolved resolved;
    final Map<UUID, String> names = new HashMap<>();
    final Map<UUID, String> pathOfFile = new HashMap<>();

    Project file(String path, String text) {
      files.put(path, text);
      return this;
    }

    Project resolve() {
      List<AnalyzedFile> analyzed = new ArrayList<>();
      Map<String, String> configs = new HashMap<>();
      for (Map.Entry<String, String> e : files.entrySet()) {
        UUID id = UUID.randomUUID();
        ids.put(e.getKey(), id);
        pathOfFile.put(id, e.getKey());
        String p = e.getKey();
        if (p.matches(".*\\.(js|jsx|ts|tsx|mjs|cjs)$")) {
          String lang = p.matches(".*\\.(ts|tsx)$") ? "typescript" : "javascript";
          analyzed.add(
              new AnalyzedFile(
                  id, p, lang, "SOURCE", analyzer.analyze(new SourceFile(p, lang, e.getValue()))));
        } else {
          configs.put(p, e.getValue());
        }
      }
      resolved = new JsResolver(analyzed, ids, configs).resolve();
      for (SymbolRow s : resolved.symbols()) names.put(s.id(), s.decl().qualifiedName());
      return this;
    }

    List<String> relations(String kind) {
      List<String> out = new ArrayList<>();
      for (RelationRow r : resolved.relations()) {
        if (!r.kind().equals(kind)) continue;
        String target =
            r.toSymbolId() != null ? names.get(r.toSymbolId()) : "external " + r.toExternal();
        out.add(
            short_(names.get(r.fromSymbolId())) + " " + r.confidence() + " -> " + short_(target));
      }
      return out;
    }

    List<String> deps() {
      return resolved.dependencies().stream()
          .map(d ->
              d.specifier()
                  + " "
                  + d.resolution()
                  + (d.toFileId() != null
                      ? " " + pathOfFile.get(d.toFileId())
                      : d.externalPackage() != null ? " " + d.externalPackage() : ""))
          .toList();
    }

    String short_(String qn) {
      if (qn == null) return "null";
      if (qn.startsWith("p/src/")) return qn.substring("p/src/".length());
      return qn.startsWith("p/") ? qn.substring(2) : qn;
    }
  }

  @Test
  void relativeImportsResolveWithExtensionsIndexAndJsToTsMapping() {
    Project p =
        new Project()
            .file(
                "p/src/lib/db.ts",
                "export function query(sql: string) { return sql; }\nexport default class Db {}\n")
            .file(
                "p/src/lib/index.ts", "export * from './db';\nexport { query as q } from './db';\n")
            .file(
                "p/src/util/format.js",
                "module.exports = { pad };\nfunction pad(s) { return s; }\n")
            .file(
                "p/src/app.ts",
                """
                import Db, { query } from "./lib/db.js";
                import * as lib from "./lib";
                import { q } from "./lib/index";
                const { pad } = require("../src/util/format");
                import "./missing";
                export function main() { query("x"); lib.query("y"); q("z"); pad("a"); new Db(); }
                """)
            .resolve();
    assertThat(p.deps())
        .containsExactly(
            "./lib/db.js RESOLVED p/src/lib/db.ts",
            "./lib RESOLVED p/src/lib/index.ts",
            "./lib/index RESOLVED p/src/lib/index.ts",
            "../src/util/format RESOLVED p/src/util/format.js",
            "./missing UNRESOLVED",
            "./db RESOLVED p/src/lib/db.ts",
            "./db RESOLVED p/src/lib/db.ts");
    assertThat(p.relations("CALLS"))
        .containsExactly(
            "app#main EXACT -> lib/db#query",
            "app#main EXACT -> lib/db#query",
            "app#main EXACT -> lib/db#query",
            "app#main EXACT -> util/format#pad");
    assertThat(p.relations("INSTANTIATES")).containsExactly("app#main EXACT -> lib/db#Db");
  }

  @Test
  void tsconfigPathsWithExtendsAndBaseUrl_AC_INT_03() {
    Project p =
        new Project()
            .file(
                "blog/tsconfig.base.json",
                """
                {
                  // shared settings
                  "compilerOptions": { "paths": { "@/*": ["./src/*"], "@ui": ["./src/components/ui/index.ts"], }, },
                }
                """)
            .file(
                "blog/tsconfig.json",
                "{ \"extends\": \"./tsconfig.base.json\", \"compilerOptions\": { \"strict\": true } }")
            .file(
                "blog/src/lib/db.ts",
                "export const db = { all() { return []; } };\nexport function getPosts() { return db.all(); }\n")
            .file("blog/src/components/ui/index.ts", "export function Button() { return null; }\n")
            .file(
                "blog/src/app/page.tsx",
                """
                import { getPosts } from "@/lib/db";
                import { Button } from "@ui";
                import React from "react";
                import { z } from "zod";
                import { readFile } from "node:fs";
                import path from "path";
                export default async function Home() { const posts = await getPosts(); return <Button />; }
                """)
            .resolve();
    assertThat(p.deps())
        .containsExactly(
            "@/lib/db RESOLVED blog/src/lib/db.ts",
            "@ui RESOLVED blog/src/components/ui/index.ts",
            "react EXTERNAL react",
            "zod EXTERNAL zod",
            "node:fs EXTERNAL node:fs",
            "path EXTERNAL node:path");
    assertThat(p.relations("CALLS"))
        .contains("blog/src/app/page#Home EXACT -> blog/src/lib/db#getPosts");
    assertThat(p.relations("RENDERS"))
        .containsExactly("blog/src/app/page#Home EXACT -> blog/src/components/ui/index#Button");
  }

  @Test
  void workspacePackagesResolveToLocalFolders() {
    Project p =
        new Project()
            .file(
                "mono/package.json",
                "{ \"name\": \"mono\", \"private\": true, \"workspaces\": [\"packages/*\"] }")
            .file("mono/pnpm-workspace.yaml", "packages:\n  - 'apps/**'\n")
            .file(
                "mono/packages/shared/package.json",
                "{ \"name\": \"@mono/shared\", \"main\": \"./src/index.ts\" }")
            .file(
                "mono/packages/shared/src/index.ts",
                "export function slugify(s: string) { return s; }\n")
            .file("mono/packages/shared/src/dates.ts", "export function today() { return 1; }\n")
            .file("mono/apps/web/package.json", "{ \"name\": \"web\" }")
            .file(
                "mono/apps/web/src/main.ts",
                """
                import { slugify } from "@mono/shared";
                import { today } from "@mono/shared/dates";
                import { thing } from "@mono/unknown";
                export function run() { return slugify("a") + today(); }
                """)
            .resolve();
    assertThat(p.deps())
        .containsExactly(
            "@mono/shared RESOLVED mono/packages/shared/src/index.ts",
            "@mono/shared/dates RESOLVED mono/packages/shared/src/dates.ts",
            "@mono/unknown EXTERNAL @mono/unknown");
    assertThat(p.relations("CALLS"))
        .containsExactly(
            "mono/apps/web/src/main#run EXACT -> mono/packages/shared/src/index#slugify",
            "mono/apps/web/src/main#run EXACT -> mono/packages/shared/src/dates#today");
  }

  @Test
  void callRulesNeverGuess() {
    Project p =
        new Project()
            .file("p/src/base.ts", "export class Base { protected log(msg: string) {} }\n")
            .file("p/src/repo.ts", "export class Repo { save(x: unknown) {} }\n")
            .file(
                "p/src/svc.ts",
                """
                import { Base } from "./base";
                import { Repo } from "./repo";
                import axios from "axios";
                export class Svc extends Base {
                  constructor(private readonly repo: Repo, private client) { super(); }
                  run(other: Repo) {
                    this.log("x");        // NAME_MATCH via the project superclass
                    this.repo.save(1);    // NAME_MATCH via the typed constructor field
                    this.client.save(2);  // untyped receiver → UNRESOLVED
                    other.save(3);        // parameter receiver → UNRESOLVED (no type inference)
                    axios.get("/x");      // external
                    helper();             // local function
                    fetch("/y");          // global
                    this.missing();       // not declared → UNRESOLVED
                  }
                }
                function helper() {}
                """)
            .resolve();
    assertThat(p.relations("CALLS"))
        .containsExactly(
            "svc#Svc.run NAME_MATCH -> base#Base.log",
            "svc#Svc.run NAME_MATCH -> repo#Repo.save",
            "svc#Svc.run UNRESOLVED -> external this.client.save",
            "svc#Svc.run UNRESOLVED -> external other.save",
            "svc#Svc.run UNRESOLVED -> external axios.get",
            "svc#Svc.run EXACT -> svc#helper",
            "svc#Svc.run UNRESOLVED -> external fetch",
            "svc#Svc.run UNRESOLVED -> external this.missing");
    assertThat(p.relations("EXTENDS")).containsExactly("svc#Svc EXACT -> base#Base");
    assertThat(p.relations("HAS_FIELD_OF_TYPE")).containsExactly("svc#Svc.repo EXACT -> repo#Repo");
  }

  @Test
  void externalHooksComponentsAndDecoratorsKeepTheirPackage() {
    Project p =
        new Project()
            .file(
                "p/src/x.tsx",
                """
                import { useState } from "react";
                import * as Dialog from "@radix-ui/react-dialog";
                import { Injectable } from "@nestjs/common";
                export function Box() { const [a] = useState(1); return <Dialog.Root />; }
                @Injectable() export class S {}
                """)
            .resolve();
    assertThat(p.relations("USES_HOOK"))
        .containsExactly("x#Box UNRESOLVED -> external react#useState");
    assertThat(p.relations("RENDERS"))
        .containsExactly("x#Box UNRESOLVED -> external @radix-ui/react-dialog#Dialog.Root");
    assertThat(p.relations("ANNOTATED_WITH"))
        .containsExactly("x#S UNRESOLVED -> external @nestjs/common#Injectable");
  }

  @Test
  void routesAndEntryPoints() {
    Project p =
        new Project()
            .file(
                "api/package.json",
                "{ \"name\": \"api\", \"main\": \"src/server.js\", \"scripts\": { \"start\": \"node src/server.js\", \"lint\": \"eslint .\" } }")
            .file(
                "api/src/server.js",
                """
                const express = require("express");
                const app = express();
                function health(req, res) { res.send("ok"); }
                app.get("/health", health);
                app.listen(3000);
                """)
            .resolve();
    assertThat(p.resolved.routes())
        .extracting(r ->
            r.framework()
                + " "
                + r.httpMethod()
                + " "
                + r.path()
                + " -> "
                + p.names.get(r.handlerSymbolId()))
        .containsExactly("EXPRESS GET /health -> api/src/server#health");
    assertThat(p.resolved.entryPoints())
        .extracting(e -> e.kind() + " " + p.pathOfFile.get(e.fileId()) + " " + e.detail())
        .containsExactly(
            "SERVER_BOOTSTRAP api/src/server.js {line=5}",
            "PACKAGE_JSON_MAIN api/src/server.js {main=src/server.js}",
            "PACKAGE_JSON_SCRIPT api/package.json {command=node src/server.js, name=start}");
  }

  @Test
  void specifierHelpers() {
    assertThat(JsResolver.match("@/*", "@/lib/db")).isEqualTo("lib/db");
    assertThat(JsResolver.match("~lib", "~lib")).isEmpty();
    assertThat(JsResolver.match("@/*", "react")).isNull();
    assertThat(JsResolver.packageName("@scope/pkg/sub/x")).isEqualTo("@scope/pkg");
    assertThat(JsResolver.packageName("lodash/fp")).isEqualTo("lodash");
    assertThat(JsResolver.normalize("a/b/../c/./d")).isEqualTo("a/c/d");
    assertThat(JsResolver.globMatches("mono/packages/*", "mono/packages/ui")).isTrue();
    assertThat(JsResolver.globMatches("mono/packages/*", "mono/packages/ui/deep")).isFalse();
    assertThat(JsResolver.globMatches("mono/apps/**", "mono/apps/a/b")).isTrue();
    assertThat(AnalysisStage.jsModuleKey("blog/src/lib/db.ts", "blog")).isEqualTo("blog/src/lib");
    assertThat(AnalysisStage.jsModuleKey("blog/src/page.tsx", "blog")).isEqualTo("blog/src");
    assertThat(AnalysisStage.jsModuleKey("todo/routes/a/b.js", "todo")).isEqualTo("todo/routes");
    assertThat(AnalysisStage.jsModuleKey("todo/server.js", "todo")).isEqualTo("todo");
    assertThat(AnalysisStage.jsModuleKey("m/frontend/src/components/X.tsx", "m"))
        .isEqualTo("m/frontend/src/components");
  }
}
