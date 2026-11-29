package com.codementor.indexing.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.analysis.CodeFacts.SymbolFact;
import com.codementor.codeintel.CodeModel.SourceFile;
import com.codementor.codeintel.CodeModel.SymbolDecl;
import com.codementor.codeintel.internal.JavaAnalyzer;
import com.codementor.indexing.IdentifierSplitter;
import com.codementor.indexing.internal.Chunker.Draft;
import com.codementor.indexing.internal.Chunker.FileInput;
import com.codementor.indexing.internal.SearchService.Row;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Chunking rules (RAG_SPECIFICATION.md §3, RP §7; P4-15), FTS fields (P4-16), snippets. */
class ChunkerTest {

  /** Symbols as the analysis would persist them, from the real Java analyzer. */
  static List<SymbolFact> symbols(String path, String code) {
    var analysis =
        path.endsWith(".java")
            ? new JavaAnalyzer().analyze(new SourceFile(path, "java", code))
            : new com.codementor.codeintel.internal.JsTsAnalyzer()
                .analyze(
                    new SourceFile(
                        path, path.matches(".*\\.tsx?$") ? "typescript" : "javascript", code));
    Map<Integer, UUID> ids = new HashMap<>();
    for (SymbolDecl d : analysis.symbols()) ids.put(d.localId(), UUID.randomUUID());
    List<SymbolFact> out = new ArrayList<>();
    for (SymbolDecl d : analysis.symbols()) {
      out.add(
          new SymbolFact(
              ids.get(d.localId()),
              UUID.randomUUID(),
              d.parentLocalId() == null ? null : ids.get(d.parentLocalId()),
              d.kind(),
              d.name(),
              d.qualifiedName(),
              d.signature(),
              d.startLine(),
              d.endLine(),
              d.roles(),
              d.annotations().stream().map(a -> a.name()).toList(),
              d.doc(),
              d.synthetic()));
    }
    return out;
  }

  static List<Draft> chunkJava(String path, String code) {
    return Chunker.chunk(
        new FileInput(path, "java", code, "PARSED", symbols(path, code)), Map.of());
  }

  static String describe(Draft d) {
    return d.kind()
        + " "
        + d.startLine()
        + "-"
        + d.endLine()
        + (d.parts() > 1 ? " part " + d.part() + "/" + d.parts() : "");
  }

  @Test
  void smallTypesAreOneChunkWithMemberNamesInTheSymbolField() {
    String code =
        """
        package a;

        /** Keeps pets. */
        @Service
        public class PetService {
          private final PetRepository pets;

          public List<Pet> petsOf(Long ownerId) {
            return pets.findByOwner(ownerId);
          }
        }
        """;
    List<Draft> chunks = chunkJava("src/a/PetService.java", code);
    assertThat(chunks)
        .extracting(ChunkerTest::describe)
        .containsExactly("TYPE 3-11"); // Javadoc included
    Draft d = chunks.getFirst();
    assertThat(d.header()).isEqualTo("File: src/a/PetService.java · class PetService (@Service)");
    assertThat(d.searchA()).contains("petservice", "petsof", "pets", "of");
    assertThat(d.searchB()).contains("src", "service");
    assertThat(d.searchC()).contains("Keeps pets.");
    assertThat(d.searchD()).contains("find", "by", "owner", "findbyowner");
    assertThat(d.contentSha256()).isEqualTo(Chunker.sha256(d.header() + "\n" + d.content()));
  }

  @Test
  void largeTypesGetAHeaderAndOneChunkPerMethodWithDocAndAnnotations() {
    StringBuilder b =
        new StringBuilder(
            "package a;\n\n@RestController\npublic class Big {\n  private int count;\n\n");
    for (int m = 0; m < 6; m++) {
      b.append("  /** Method ")
          .append(m)
          .append(". */\n  @GetMapping(\"/m")
          .append(m)
          .append("\")\n  public int m")
          .append(m)
          .append("() {\n");
      for (int i = 0; i < 12; i++)
        b.append("    count = count + ").append(i).append("; // filler text to grow the method\n");
      b.append("    return count;\n  }\n\n");
    }
    b.append("}\n");
    List<Draft> chunks = chunkJava("Big.java", b.toString());
    assertThat(chunks.getFirst().kind()).isEqualTo("CLASS_HEADER");
    assertThat(chunks.getFirst().content())
        .contains("public class Big {", "private int count;", "public int m3()")
        .doesNotContain("count = count");
    List<Draft> methods = chunks.stream().filter(c -> c.kind().equals("METHOD")).toList();
    assertThat(methods).hasSize(6);
    assertThat(methods.getFirst().content())
        .startsWith("  /** Method 0. */\n  @GetMapping(\"/m0\")");
    assertThat(methods.getFirst().header())
        .isEqualTo(
            "File: Big.java · class Big (@RestController) · method public int m0() · @GetMapping");
    assertThat(methods.getFirst().roles()).contains("REST_CONTROLLER", "REQUEST_HANDLER");
  }

  @Test
  void largeMethodsSplitAtStatementBoundariesWithOverlapAndKeepTheSignatureInTheHeader() {
    StringBuilder b = new StringBuilder("package a;\nclass Long1 {\n  void run() {\n");
    for (int i = 0; i < 150; i++)
      b.append("    doSomethingInteresting(")
          .append(i)
          .append(", \"value number ")
          .append(i)
          .append("\");\n");
    b.append("  }\n}\n");
    List<Draft> parts =
        chunkJava("Long1.java", b.toString()).stream()
            .filter(c -> c.kind().equals("METHOD"))
            .toList();
    assertThat(parts.size()).isGreaterThan(2);
    for (int i = 0; i < parts.size(); i++) {
      Draft p = parts.get(i);
      assertThat(p.part()).isEqualTo(i + 1);
      assertThat(p.parts()).isEqualTo(parts.size());
      assertThat(p.header())
          .contains("method void run()")
          .endsWith("part " + (i + 1) + "/" + parts.size());
      assertThat(Chunker.tokens(p.content())).isLessThanOrEqualTo(Chunker.MAX_TOKENS + 40);
      assertThat(p.content().strip())
          .endsWith(i == parts.size() - 1 ? "}" : ";"); // never mid-statement
      if (i > 0) {
        assertThat(p.startLine()).isEqualTo(parts.get(i - 1).endLine() - Chunker.PART_OVERLAP + 1);
      }
    }
    assertThat(parts.getLast().endLine()).isEqualTo(154);
  }

  @Test
  void filesThatFailedToParseAndPlainTextUseOverlappingWindows() {
    String text =
        IntStream.rangeClosed(1, 130).mapToObj(i -> "line " + i).collect(Collectors.joining("\n"));
    List<Draft> windows =
        Chunker.chunk(new FileInput("x/Broken.java", "java", text, "FAILED", List.of()), Map.of());
    assertThat(windows)
        .extracting(ChunkerTest::describe)
        .containsExactly(
            "WINDOW 1-60 part 1/3", "WINDOW 51-110 part 2/3", "WINDOW 101-130 part 3/3");
    assertThat(windows.getFirst().symbolId()).isNull();
  }

  @Test
  void markdownSplitsByHeadingAndConfigStaysWholeWhenSmall() {
    String md = "# Title\nIntro text.\n\n## Install\nRun it.\n\n## Use\nCall the API.\n";
    List<Draft> docs =
        Chunker.chunk(
            new FileInput("README.md", "markdown", md, "NOT_APPLICABLE", List.of()), Map.of());
    assertThat(docs)
        .extracting(ChunkerTest::describe)
        .containsExactly("DOC 1-2", "DOC 4-5", "DOC 7-8");
    assertThat(docs).extracting(Draft::searchC).containsExactly("Title", "Install", "Use");

    List<Draft> config =
        Chunker.chunk(
            new FileInput(
                "src/main/resources/application.yml",
                "yaml",
                "server:\n  port: 8080\n",
                "NOT_APPLICABLE",
                List.of()),
            Map.of());
    assertThat(config).extracting(ChunkerTest::describe).containsExactly("CONFIG 1-2");
    assertThat(
            Chunker.chunk(
                new FileInput(
                    "Dockerfile", null, "FROM eclipse-temurin:21\n", "NOT_APPLICABLE", List.of()),
                Map.of()))
        .extracting(Draft::kind)
        .containsExactly("CONFIG");
    assertThat(
            Chunker.chunk(
                new FileInput("empty.txt", "text", "  \n\n", "NOT_APPLICABLE", List.of()),
                Map.of()))
        .isEmpty();
  }

  @Test
  void relatedSymbolsAreCappedAtTen() {
    String code = "package a;\nclass T {\n  void m() {}\n}\n";
    List<SymbolFact> syms = symbols("T.java", code);
    UUID type = syms.stream().filter(s -> s.kind().equals("CLASS")).findFirst().orElseThrow().id();
    List<UUID> many = IntStream.range(0, 15).mapToObj(i -> UUID.randomUUID()).toList();
    List<Draft> chunks =
        Chunker.chunk(new FileInput("T.java", "java", code, "PARSED", syms), Map.of(type, many));
    assertThat(chunks.getFirst().related()).hasSize(10).isEqualTo(many.subList(0, 10));
  }

  @Test
  void jsAndTsxFilesChunkByFunctionComponentTypeAndModuleCode() {
    String tsx =
        """
        "use client";
        import { useState } from "react";
        import { Card } from "@/components/Card";

        export interface Props { posts: string[] }

        /** Lists posts. */
        export function PostList({ posts }: Props) {
          const [open, setOpen] = useState(false);
          return <ul>{posts.map((p) => <Card key={p} title={p} />)}</ul>;
        }

        export const metadata = { title: "Posts" };
        """;
    List<Draft> chunks =
        Chunker.chunk(
            new FileInput(
                "blog/src/components/PostList.tsx",
                "typescript",
                tsx,
                "PARSED",
                symbols("blog/src/components/PostList.tsx", tsx)),
            Map.of());
    assertThat(chunks)
        .extracting(ChunkerTest::describe)
        .containsExactly("TYPE 5-5", "COMPONENT 7-11", "MODULE_CODE 1-3", "MODULE_CODE 13-13");
    Draft component = chunks.get(1);
    assertThat(component.content()).startsWith("/** Lists posts. */");
    assertThat(component.header())
        .startsWith("File: blog/src/components/PostList.tsx · component PostList(");
    assertThat(component.roles()).containsExactly("REACT_COMPONENT");
    assertThat(component.searchA()).contains("postlist", "post", "list");

    String js =
        """
        const express = require("express");
        const app = express();

        function health(req, res) { res.send("ok"); }

        app.get("/health", health);
        app.listen(3000);
        """;
    assertThat(
            Chunker.chunk(
                new FileInput(
                    "api/server.js", "javascript", js, "PARSED", symbols("api/server.js", js)),
                Map.of()))
        .extracting(ChunkerTest::describe)
        .containsExactly("FUNCTION 4-4", "MODULE_CODE 1-2", "MODULE_CODE 6-7");
  }

  @Test
  void identifierSplitterAndQueryTerms() {
    assertThat(IdentifierSplitter.split("getPetById")).isEqualTo("get pet by id getpetbyid");
    assertThat(IdentifierSplitter.split("snake_case_name"))
        .isEqualTo("snake case name snake_case_name");
    assertThat(IdentifierSplitter.split("src/main/HTTPServer.java"))
        .isEqualTo("src main http server httpserver java");
    assertThat(
            IdentifierSplitter.identifiers(
                "where is PetService.save called? and owner_id, plain words"))
        .containsExactly("petservice", "save", "owner_id");
    assertThat(SearchService.terms("how does the pet by id lookup work"))
        .startsWith("pet", "id", "lookup", "work")
        .contains("petby", "petbyid", "byid")
        .doesNotContain("how", "the");
    assertThat(SearchService.terms("the")).containsExactly("the"); // nothing else left: keep it
  }

  @Test
  void snippetsCentreOnTheBestLineAndHighlightTerms() {
    String content =
        IntStream.rangeClosed(1, 40)
            .mapToObj(i -> i == 30 ? "  return petRepository.findPet(id);" : "  noise();")
            .collect(Collectors.joining("\n"));
    Row row =
        new Row(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "A.java",
            null,
            null,
            null,
            "java",
            "METHOD",
            100,
            139,
            content,
            0.03,
            List.of("KEYWORD", "SEMANTIC"));
    var result = SearchService.toResult(row, List.of("pet", "find"));
    assertThat(result.snippet().split("\n")).hasSize(20);
    assertThat(result.startLine()).isEqualTo(119);
    assertThat(result.endLine()).isEqualTo(138);
    assertThat(result.matchType()).isEqualTo("BOTH");
    assertThat(result.highlights())
        .extracting(h -> h.line() + ":" + h.startCol() + "-" + h.endCol())
        .containsExactly("129:10-13", "129:24-28", "129:28-31");
  }

  @Test
  void vectorsRoundTripAndRejectNonFiniteValues() {
    float[] v = {0.25f, -1f, 3.5e-4f};
    assertThat(Vectors.parse(Vectors.literal(v))).containsExactly(v);
    assertThatThrownBy(() -> Vectors.literal(new float[] {Float.NaN}))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
