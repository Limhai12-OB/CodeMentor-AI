package spike;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Hand-written construct samples and a deterministic generator of typical files. */
final class Samples {

  record File(String language, String text) {}

  private Samples() {}

  static Map<String, String> handWritten() {
    Map<String, String> m = new LinkedHashMap<>();
    m.put("javascript:esm", """
        import express from "express";
        import { readFile } from "node:fs/promises";
        export const VERSION = "1.0";
        export function load(path) { return readFile(path, "utf8"); }
        export default class Store {
          constructor(db) { this.db = db; }
          async find(id) { return this.db.get(id); }
        }
        """);
    m.put("javascript:cjs-express", """
        const express = require("express");
        const { todos } = require("./todos");
        const app = express();
        app.get("/api/todos", (req, res) => res.json(todos.list()));
        app.post("/api/todos/:id", async function create(req, res) { res.json(await todos.add(req.body)); });
        app.use("/static", express.static("public"));
        module.exports = { app };
        """);
    m.put("javascript:react-jsx", """
        import React, { useState } from "react";
        export const Counter = ({ start }) => {
          const [n, setN] = useState(start);
          return <div className="c"><Button onClick={() => setN(n + 1)}>{n}</Button><Badge /></div>;
        };
        """);
    m.put("typescript:nest-controller", """
        import { Controller, Get, Param, Post, Body } from "@nestjs/common";
        import { OrdersService } from "./orders.service";
        export interface CreateOrder { sku: string; qty: number }
        export type OrderId = string & { readonly brand: unique symbol };
        export enum Status { Open, Paid }
        @Controller("orders")
        export class OrdersController {
          constructor(private readonly orders: OrdersService) {}
          @Get(":id") find(@Param("id") id: OrderId) { return this.orders.find(id); }
          @Post() create(@Body() body: CreateOrder): Promise<void> { return this.orders.create(body); }
        }
        export abstract class Base<T extends object> { abstract save(item: T): void; }
        """);
    m.put("typescript:types", """
        import type { Request } from "express";
        export type Handler<T = unknown> = (req: Request) => Promise<T>;
        export const handlers: Record<string, Handler> = {};
        export function register<T>(name: string, h: Handler<T>): void { handlers[name] = h as Handler; }
        declare module "express" { interface Request { user?: { id: string } } }
        export const isAdmin = (r: Request): r is Request & { user: { id: string } } => r.user?.id === "admin";
        """);
    m.put("typescript:broken", """
        export function half(x: number { return x / 2 }
        export const ok = 1;
        """);
    m.put("tsx:next-page", """
        import Link from "next/link";
        import { getPosts } from "@/lib/posts";
        export default async function BlogPage({ params }: { params: Promise<{ slug: string }> }) {
          const { slug } = await params;
          const posts = await getPosts(slug);
          return <main><h1>Blog</h1>{posts.map((p) => <Link key={p.id} href={`/blog/${p.id}`}>{p.title}</Link>)}</main>;
        }
        export const metadata = { title: "Blog" };
        """);
    m.put("tsx:component", """
        import * as Dialog from "@radix-ui/react-dialog";
        interface Props { open: boolean; onClose(): void }
        export function Confirm({ open, onClose }: Props) {
          return <Dialog.Root open={open}><Dialog.Content><Button variant="danger" onClick={onClose}>Delete</Button></Dialog.Content></Dialog.Root>;
        }
        """);
    return m;
  }

  /** Typical files (~120–200 lines): 40% TS, 30% TSX, 30% JS, varied names; deterministic per seed. */
  static List<File> generated(int count, long seed) {
    Random r = new Random(seed);
    List<File> out = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      double p = r.nextDouble();
      String lang = p < 0.4 ? "typescript" : p < 0.7 ? "tsx" : "javascript";
      out.add(new File(lang, file(lang, i, r)));
    }
    return out;
  }

  private static String file(String lang, int i, Random r) {
    boolean ts = !lang.equals("javascript");
    String T = "Entity" + i;
    StringBuilder b = new StringBuilder();
    b.append("import { useState, useEffect } from \"react\";\n");
    b.append("import { api } from \"../lib/api").append(i % 17).append("\";\n");
    b.append("import { format, parse } from \"date-fns\";\n\n");
    if (ts) {
      b.append("export interface ").append(T).append(" {\n  id: string;\n  name: string;\n  createdAt: Date;\n  tags: string[];\n}\n\n");
      b.append("export type ").append(T).append("Filter = Partial<Pick<").append(T).append(", \"name\" | \"tags\">>;\n\n");
    }
    int methods = 6 + r.nextInt(6);
    b.append("export class ").append(T).append("Repository {\n");
    b.append(ts ? "  private cache = new Map<string, " + T + ">();\n\n" : "  cache = new Map();\n\n");
    for (int m = 0; m < methods; m++) {
      b.append("  async method").append(m).append(ts ? "(id: string, limit = 10): Promise<" + T + "[]> {\n" : "(id, limit = 10) {\n");
      b.append("    const cached = this.cache.get(id);\n");
      b.append("    if (cached && limit > ").append(m).append(") {\n      return [cached];\n    }\n");
      b.append("    const res = await api.get(`/").append(lang).append("/${id}?limit=${limit}`);\n");
      b.append("    const items = res.data.filter((x").append(ts ? ": " + T : "").append(") => x.name.length > ").append(m)
          .append(").map((x").append(ts ? ": " + T : "").append(") => ({ ...x, createdAt: parse(x.createdAt) }));\n");
      b.append("    for (const it of items) {\n      this.cache.set(it.id, it);\n    }\n    return items;\n  }\n\n");
    }
    b.append("}\n\n");
    b.append("export function use").append(T).append("(id").append(ts ? ": string" : "").append(") {\n");
    b.append("  const [data, setData] = useState").append(ts ? "<" + T + "[] | null>" : "").append("(null);\n");
    b.append("  useEffect(() => {\n    new ").append(T).append("Repository().method0(id).then(setData);\n  }, [id]);\n  return data;\n}\n\n");
    if (lang.equals("tsx") || (lang.equals("javascript") && r.nextBoolean())) {
      b.append("export const ").append(T).append("List = ({ id }").append(ts ? ": { id: string }" : "").append(") => {\n");
      b.append("  const items = use").append(T).append("(id);\n");
      b.append("  if (!items) return <Spinner size=\"sm\" />;\n");
      b.append("  return (\n    <ul className=\"list\">\n      {items.map((it) => (\n        <li key={it.id}>\n          <Card title={it.name} subtitle={format(it.createdAt, \"PP\")} />\n        </li>\n      ))}\n    </ul>\n  );\n};\n");
    } else {
      b.append("export const summarize = (items").append(ts ? ": " + T + "[]" : "").append(") =>\n  items.reduce((acc, it) => acc + it.tags.length, 0);\n");
    }
    return b.toString();
  }
}
