package com.codementor.codeintel.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.codeintel.CodeModel.FileAnalysis;
import com.codementor.codeintel.CodeModel.ReferenceDecl;
import com.codementor.codeintel.CodeModel.RouteDecl;
import com.codementor.codeintel.CodeModel.SourceFile;
import com.codementor.codeintel.CodeModel.SymbolDecl;
import java.util.List;
import org.junit.jupiter.api.Test;

/** JS / TS / TSX construct and framework extraction (RP §4.3; P4-29, P4-30). */
class JsTsAnalyzerTest {

  final JsTsAnalyzer analyzer = new JsTsAnalyzer();

  FileAnalysis analyze(String path, String code) {
    String lang = path.endsWith(".ts") || path.endsWith(".tsx") ? "typescript" : "javascript";
    return analyzer.analyze(new SourceFile(path, lang, code));
  }

  static List<String> symbols(FileAnalysis a) {
    return a.symbols().stream()
        .filter(s -> !s.synthetic())
        .map(s ->
            s.kind()
                + " "
                + s.qualifiedName().substring(s.qualifiedName().indexOf('#') + 1)
                + (s.exported() ? " exported" : "")
                + (s.roles().isEmpty() ? "" : " " + s.roles()))
        .toList();
  }

  static List<String> refs(FileAnalysis a, String kind) {
    return a.references().stream()
        .filter(r -> r.kind().equals(kind))
        .map(r ->
            (r.scope() == null ? "" : r.scope() + ".")
                + r.target()
                + (r.hints().isEmpty() ? "" : " " + r.hints()))
        .toList();
  }

  static List<String> routes(FileAnalysis a) {
    return a.routes().stream()
        .map(r ->
            r.framework()
                + " "
                + r.httpMethod()
                + " "
                + r.path()
                + (r.handlerLocalId() == null
                    ? ""
                    : " -> " + a.symbols().get(r.handlerLocalId()).name()))
        .toList();
  }

  @Test
  void esModulesClassesAndFunctions() {
    FileAnalysis a =
        analyze(
            "app/src/store.js",
            """
            import express, { Router as R } from "express";
            import * as fs from "node:fs/promises";
            import "./polyfill.js";
            export * from "./types.js";
            export { helper as util } from "./helper.js";

            /** Loads a file. */
            export async function load(path) { return fs.readFile(path, "utf8"); }
            const twice = (x) => x * 2;
            export default class Store extends Base {
              #cache = new Map();
              constructor(db) { super(); this.db = db; }
              find(id) { return this.db.get(id) ?? twice(id); }
            }
            export { twice };
            """);
    assertThat(a.parseStatus()).isEqualTo("PARSED");
    assertThat(symbols(a))
        .containsExactly(
            "FUNCTION load exported",
            "FUNCTION twice exported",
            "CLASS Store exported",
            "FIELD Store.#cache",
            "CONSTRUCTOR Store.constructor",
            "METHOD Store.find");
    assertThat(a.imports())
        .extracting(i -> i.kind() + " " + i.specifier())
        .containsExactly(
            "IMPORT express",
            "IMPORT node:fs/promises",
            "SIDE_EFFECT ./polyfill.js",
            "REEXPORT ./types.js",
            "REEXPORT ./helper.js");
    assertThat(a.fileFacts())
        .containsEntry("binding:express", "express|default")
        .containsEntry("binding:R", "express|Router")
        .containsEntry("binding:fs", "node:fs/promises|*")
        .containsEntry("reexportall:0", "./types.js")
        .containsEntry("reexport:util", "./helper.js|helper")
        .containsEntry("export:default", "Store")
        .containsEntry("export:twice", "twice");
    assertThat(refs(a, "EXTENDS")).containsExactly("Base");
    assertThat(refs(a, "CALLS")).contains("fs.readFile", "this.db.get", "twice");
    SymbolDecl load =
        a.symbols().stream().filter(s -> s.name().equals("load")).findFirst().orElseThrow();
    assertThat(load.doc()).isEqualTo("Loads a file.");
    assertThat(load.modifiers()).containsExactly("async");
    assertThat(load.signature()).isEqualTo("load(path)");
    SymbolDecl find =
        a.symbols().stream().filter(s -> s.name().equals("find")).findFirst().orElseThrow();
    assertThat(find.complexity()).isEqualTo(2); // 1 + `??`
  }

  @Test
  void commonJsAndExpressRoutesAndServerEntry() {
    FileAnalysis a =
        analyze(
            "todo/src/server.js",
            """
            const express = require("express");
            const { list, add } = require("./todos");
            const router = express.Router();
            const app = express();

            function create(req, res) { res.json(add(req.body)); }
            router.get("/todos", (req, res) => res.json(list()));
            router.post("/todos", create);
            router.delete(`/todos/${"x"}`, create);
            app.use("/api", router);
            app.use(express.json());
            const plugin = require(pluginName);
            app.listen(3000);
            module.exports = { app, create };
            """);
    assertThat(a.imports())
        .extracting(i -> i.kind() + " " + i.specifier())
        .containsExactly("REQUIRE express", "REQUIRE ./todos");
    assertThat(a.fileFacts())
        .containsEntry("binding:list", "./todos|list")
        .containsEntry("binding:express", "express|default")
        .containsEntry("export:app", "app")
        .containsEntry("export:create", "create")
        .containsEntry("entry:server", "13");
    assertThat(routes(a))
        .containsExactly(
            "EXPRESS GET /todos",
            "EXPRESS POST /todos -> create",
            "EXPRESS DELETE <dynamic> -> create",
            "EXPRESS null /api");
    assertThat(a.diagnostics()).extracting(d -> d.code()).contains("DYNAMIC_IMPORT");
    assertThat(a.symbols().getFirst().roles()).contains("EXPRESS_ROUTES", "SERVER_BOOTSTRAP");
    assertThat(symbols(a)).contains("FUNCTION create exported", "VARIABLE app exported");
  }

  @Test
  void nestControllersServicesAndInjection() {
    FileAnalysis a =
        analyze(
            "shop/src/orders/orders.controller.ts",
            """
            import { Controller, Get, Param, Post, Body, Injectable } from "@nestjs/common";
            import { OrdersService } from "./orders.service";

            export interface CreateOrder { sku: string; qty: number }
            export type OrderId = string;
            export enum Status { Open, Paid }

            @Controller("orders")
            export class OrdersController {
              constructor(private readonly orders: OrdersService) {}

              @Get(":id")
              find(@Param("id") id: OrderId) { return this.orders.find(id); }

              @Post()
              create(@Body() body: CreateOrder): Promise<void> { return this.orders.create(body); }
            }
            """);
    assertThat(a.parseStatus()).isEqualTo("PARSED");
    assertThat(symbols(a))
        .containsExactly(
            "INTERFACE CreateOrder exported",
            "TYPE_ALIAS OrderId exported",
            "ENUM Status exported",
            "CLASS OrdersController exported [NEST_CONTROLLER]",
            "CONSTRUCTOR OrdersController.constructor",
            "FIELD OrdersController.orders",
            "METHOD OrdersController.find [REQUEST_HANDLER]",
            "METHOD OrdersController.create [REQUEST_HANDLER]");
    assertThat(routes(a))
        .containsExactly("NESTJS GET /orders/:id -> find", "NESTJS POST /orders -> create");
    assertThat(refs(a, "INJECTS")).containsExactly("OrdersService {via=constructor}");
    assertThat(refs(a, "CALLS"))
        .contains(
            "this.orders.find {receiverType=OrdersService}",
            "this.orders.create {receiverType=OrdersService}");
    SymbolDecl create =
        a.symbols().stream().filter(s -> s.name().equals("create")).findFirst().orElseThrow();
    assertThat(create.paramTypes()).containsExactly("CreateOrder");
    assertThat(create.declaredType()).isEqualTo("Promise");
    assertThat(create.annotations()).extracting(x -> x.name()).containsExactly("Post");
  }

  @Test
  void tsxComponentsHooksJsxAndDirectives() {
    FileAnalysis a =
        analyze(
            "blog/src/components/PostList.tsx",
            """
            "use client";
            import { useState } from "react";
            import * as Dialog from "@radix-ui/react-dialog";
            import { Card } from "@/components/Card";
            import type { Post } from "@/lib/types";

            interface Props { posts: Post[] }

            export function usePosts(initial: Post[]) { const [p] = useState(initial); return p; }

            export default function PostList({ posts }: Props) {
              const items = usePosts(posts);
              return <Dialog.Root><ul>{items.map((p) => <Card key={p.id} title={p.title} />)}</ul></Dialog.Root>;
            }

            export const Empty = () => <p>Nothing yet</p>;
            export class Legacy extends React.Component<Props> { render() { return <div />; } }
            """);
    assertThat(a.parseStatus()).isEqualTo("PARSED");
    assertThat(a.fileFacts())
        .containsEntry("directive", "use client")
        .containsEntry("export:default", "PostList")
        .containsEntry("binding:Card", "@/components/Card|Card")
        .containsEntry("binding:Dialog", "@radix-ui/react-dialog|*");
    assertThat(symbols(a))
        .containsExactly(
            "INTERFACE Props",
            "FUNCTION usePosts exported [HOOK]",
            "COMPONENT PostList exported [REACT_COMPONENT]",
            "COMPONENT Empty exported [REACT_COMPONENT]",
            "CLASS Legacy exported [REACT_COMPONENT]",
            "METHOD Legacy.render");
    assertThat(refs(a, "USES_HOOK")).containsExactly("useState", "usePosts");
    assertThat(refs(a, "RENDERS")).containsExactly("Dialog.Root", "Card");
  }

  @Test
  void nextAppAndPagesRoutesComeFromTheFileSystem() {
    FileAnalysis page =
        analyze(
            "blog/src/app/(marketing)/blog/[slug]/page.tsx",
            "export default async function BlogPost({ params }) { return <article />; }\nexport const metadata = { title: 'x' };\n");
    assertThat(routes(page)).containsExactly("NEXT_APP GET /blog/:slug -> BlogPost");
    assertThat(page.fileFacts()).containsEntry("next:route", "/blog/:slug");
    assertThat(
            page.symbols().stream()
                .filter(s -> s.name().equals("BlogPost"))
                .findFirst()
                .orElseThrow()
                .roles())
        .contains("NEXT_PAGE", "REACT_COMPONENT");

    FileAnalysis handler =
        analyze(
            "blog/app/api/posts/[...path]/route.ts",
            """
            export async function GET(request: Request) { return Response.json([]); }
            export async function POST(request: Request) { return new Response(null, { status: 201 }); }
            function helper() {}
            """);
    assertThat(routes(handler))
        .containsExactlyInAnyOrder(
            "NEXT_APP GET /api/posts/:path* -> GET", "NEXT_APP POST /api/posts/:path* -> POST");

    FileAnalysis layout =
        analyze(
            "blog/src/app/layout.tsx",
            "export default function RootLayout({ children }) { return <html>{children}</html>; }");
    assertThat(layout.routes()).isEmpty();
    assertThat(layout.symbols().get(1).roles()).contains("NEXT_LAYOUT");

    assertThat(
            routes(
                analyze(
                    "site/pages/api/hello.ts",
                    "export default function handler(req, res) { res.json({}); }")))
        .containsExactly("NEXT_PAGES null /api/hello -> handler");
    assertThat(
            routes(
                analyze(
                    "site/pages/index.jsx", "export default function Home() { return <main />; }")))
        .containsExactly("NEXT_PAGES GET / -> Home");
    assertThat(
            analyze("site/pages/_app.jsx", "export default function App() { return <main />; }")
                .routes())
        .isEmpty();
    assertThat(
            analyze(
                    "blog/src/app/_private/page.tsx",
                    "export default function P() { return <p />; }")
                .routes())
        .isEmpty();
  }

  @Test
  void brokenFilesYieldPartialFactsAndDiagnostics() {
    FileAnalysis a =
        analyze(
            "x/src/broken.ts",
            "export function half(x: number { return x / 2 }\nexport const ok = 1;\n");
    assertThat(a.parseStatus()).isEqualTo("PARTIAL");
    assertThat(a.diagnostics()).extracting(d -> d.code()).containsExactly("PARSE_ERROR");
    assertThat(symbols(a)).isNotEmpty();
  }

  @Test
  void outputIsDeterministic() {
    String code = "import a from './a';\nexport function f() { return a(); }\n";
    assertThat(analyze("p/x.ts", code)).isEqualTo(analyze("p/x.ts", code));
  }

  @Test
  void nextPathRules() {
    assertThat(JsTsAnalyzer.Walk.nextPath("")).isEqualTo("/");
    assertThat(JsTsAnalyzer.Walk.nextPath("(shop)/@modal/products/[id]/"))
        .isEqualTo("/products/:id");
    assertThat(JsTsAnalyzer.Walk.nextPath("docs/[[...slug]]/")).isEqualTo("/docs/:slug*");
    assertThat(JsTsAnalyzer.Walk.nextPath("_components/")).isNull();
    List<ReferenceDecl> none = List.of();
    assertThat(none).isEmpty();
    RouteDecl unused = null;
    assertThat(unused).isNull();
  }
}
