package com.codementor.codeintel.internal;

import com.codementor.codeintel.Mutations;
import com.codementor.codeintel.internal.TreeSitterParser.Dialect;
import com.codementor.codeintel.internal.TreeSitterParser.Parsed;
import com.codementor.codeintel.internal.TreeSitterParser.SyntaxNode;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Range;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NullLiteralExpr;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.stmt.ThrowStmt;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** ASSESSMENT_ENGINE §4.4 operators: Java via JavaParser, JS/TS/React/Express via Tree-sitter. */
@Service
class DefaultMutations implements Mutations {

  static final Set<String> REMOVABLE_ANNOTATIONS =
      Set.of("Transactional", "Valid", "Override", "Id", "Column");
  private static final long PARSE_BUDGET_NANOS =
      5_000_000_000L; // includes loading the native grammar on first use

  @Override
  public List<Mutation> candidates(String path, String source, int startLine, int endLine) {
    String p = path.toLowerCase(Locale.ROOT);
    List<Mutation> out;
    if (p.endsWith(".java")) out = java(source, startLine, endLine);
    else if (p.endsWith(".tsx")) out = js(Dialect.TSX, source, startLine, endLine);
    else if (p.endsWith(".ts")) out = js(Dialect.TYPESCRIPT, source, startLine, endLine);
    else if (p.endsWith(".js") || p.endsWith(".jsx") || p.endsWith(".mjs") || p.endsWith(".cjs"))
      out = js(Dialect.JAVASCRIPT, source, startLine, endLine);
    else return List.of();
    List<Mutation> sorted = new ArrayList<>(out);
    sorted.sort(Comparator.comparingInt(Mutation::line).thenComparing(Mutation::operator));
    return sorted;
  }

  // ------------------------------------------------------------------------------------- Java

  private List<Mutation> java(String source, int startLine, int endLine) {
    JavaParser parser =
        new JavaParser(
            new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));
    Optional<CompilationUnit> cu = parser.parse(source).getResult();
    if (cu.isEmpty()) return List.of();
    String[] lines = source.split("\n", -1);
    List<Mutation> out = new ArrayList<>();

    for (AnnotationExpr a : cu.get().findAll(AnnotationExpr.class)) {
      String name = a.getName().getIdentifier();
      if (!REMOVABLE_ANNOTATIONS.contains(name)) continue;
      if (name.equals("Column") && !a.toString().replace(" ", "").contains("nullable=false"))
        continue;
      singleLine(a, startLine, endLine)
          .ifPresent(r -> {
            String line = lines[r.begin.line - 1];
            String rest = line.substring(Math.min(line.length(), r.end.column));
            // Drop the space that separated the annotation from the code after it.
            if (rest.startsWith(" ")) rest = rest.substring(1);
            String after = (line.substring(0, r.begin.column - 1) + rest).stripTrailing();
            if (after.isBlank()) after = "";
            out.add(
                new Mutation(
                    "REMOVE_ANNOTATION",
                    r.begin.line,
                    line,
                    after,
                    "Removes the @" + name + " annotation"));
          });
    }

    for (IfStmt s : cu.get().findAll(IfStmt.class)) {
      // REMOVE_NULL_CHECK: a one-line guard `if (x == null) return/throw …;` is deleted.
      if (s.getCondition() instanceof BinaryExpr b
          && b.getOperator() == BinaryExpr.Operator.EQUALS
          && (b.getRight() instanceof NullLiteralExpr || b.getLeft() instanceof NullLiteralExpr)
          && (s.getThenStmt() instanceof ReturnStmt
              || s.getThenStmt() instanceof ThrowStmt
              || s.getThenStmt().isBlockStmt()
                  && s.getThenStmt().asBlockStmt().getStatements().size() == 1
                  && (s.getThenStmt().asBlockStmt().getStatement(0) instanceof ReturnStmt
                      || s.getThenStmt().asBlockStmt().getStatement(0) instanceof ThrowStmt))
          && s.getElseStmt().isEmpty()) {
        singleLine(s, startLine, endLine)
            .ifPresent(r ->
                out.add(
                    new Mutation(
                        "REMOVE_NULL_CHECK",
                        r.begin.line,
                        lines[r.begin.line - 1],
                        "",
                        "Removes the null check " + b)));
      }
    }

    for (BinaryExpr b : cu.get().findAll(BinaryExpr.class)) {
      BinaryExpr.Operator op = b.getOperator();
      boolean inCondition =
          b.getParentNode()
              .filter(n ->
                  n instanceof IfStmt
                      || n instanceof com.github.javaparser.ast.stmt.ForStmt
                      || n instanceof com.github.javaparser.ast.stmt.WhileStmt)
              .isPresent();
      if (!inCondition) continue;
      String replacement =
          switch (op) {
            case EQUALS -> "!=";
            case NOT_EQUALS -> "==";
            default -> null;
          };
      if (replacement != null)
        replaceOperator(
            b,
            op.asString(),
            replacement,
            "NEGATE_CONDITION",
            "Negates the condition " + b,
            lines,
            startLine,
            endLine,
            out);
      String shifted =
          switch (op) {
            case LESS -> "<=";
            case GREATER -> ">=";
            case LESS_EQUALS -> "<";
            case GREATER_EQUALS -> ">";
            default -> null;
          };
      if (shifted != null)
        replaceOperator(
            b,
            op.asString(),
            shifted,
            "BOUNDARY_SHIFT",
            "Changes " + op.asString() + " to " + shifted + " in " + b,
            lines,
            startLine,
            endLine,
            out);
    }

    for (MethodCallExpr m : cu.get().findAll(MethodCallExpr.class)) {
      if (!m.getNameAsString().equals("equals")
          || m.getArguments().size() != 1
          || m.getScope().isEmpty()) continue;
      singleLine(m, startLine, endLine)
          .ifPresent(r -> {
            String line = lines[r.begin.line - 1];
            String replaced = m.getScope().get() + " == " + m.getArgument(0);
            String after =
                line.substring(0, r.begin.column - 1)
                    + replaced
                    + line.substring(Math.min(line.length(), r.end.column));
            out.add(
                new Mutation(
                    "EQUALS_TO_IDENTITY",
                    r.begin.line,
                    line,
                    after,
                    "Compares with == instead of equals(): " + m));
          });
    }
    return out;
  }

  /** Replaces the operator token between the operands, on the operator's own line. */
  private static void replaceOperator(
      BinaryExpr b,
      String op,
      String replacement,
      String operator,
      String description,
      String[] lines,
      int startLine,
      int endLine,
      List<Mutation> out) {
    Optional<Range> left = b.getLeft().getRange();
    Optional<Range> right = b.getRight().getRange();
    if (left.isEmpty() || right.isEmpty() || left.get().end.line != right.get().begin.line) return;
    int lineNo = left.get().end.line;
    if (lineNo < startLine || lineNo > endLine) return;
    String line = lines[lineNo - 1];
    int from = left.get().end.column; // 1-based inclusive end → index after the left operand
    int to = right.get().begin.column - 1;
    if (from < 0 || to > line.length() || from > to) return;
    String between = line.substring(from, to);
    int at = between.indexOf(op);
    if (at < 0) return;
    String after =
        line.substring(0, from)
            + between.substring(0, at)
            + replacement
            + between.substring(at + op.length())
            + line.substring(to);
    out.add(new Mutation(operator, lineNo, line, after, description));
  }

  private static Optional<Range> singleLine(Node n, int startLine, int endLine) {
    return n.getRange()
        .filter(r ->
            r.begin.line == r.end.line && r.begin.line >= startLine && r.begin.line <= endLine);
  }

  // -------------------------------------------------------------------------------- JS / TS

  private List<Mutation> js(Dialect dialect, String source, int startLine, int endLine) {
    Parsed parsed = TreeSitterParser.parse(dialect, source, System.nanoTime() + PARSE_BUDGET_NANOS);
    if (parsed == null) return List.of();
    String[] lines = source.split("\n", -1);
    List<Mutation> out = new ArrayList<>();
    walk(
        parsed.root(),
        n -> {
          if (n.startLine() != n.endLine()
              || n.startLine() < startLine
              || n.startLine() > endLine
              || n.error()) return;
          String line = lines[n.startLine() - 1];
          switch (n.type()) {
            case "await_expression" -> {
              SyntaxNode arg = lastNamed(n);
              if (arg != null)
                out.add(
                    replace(
                        parsed,
                        lines,
                        n,
                        parsed.text(arg),
                        "REMOVE_AWAIT",
                        "Removes await before " + parsed.text(arg)));
            }
            case "binary_expression" -> {
              SyntaxNode op = n.child("operator");
              if (op != null && (op.type().equals("===") || op.type().equals("!=="))) {
                String loose = op.type().equals("===") ? "==" : "!=";
                out.add(
                    replaceNode(
                        parsed,
                        lines,
                        op,
                        loose,
                        "STRICT_TO_LOOSE_EQUALITY",
                        "Uses " + loose + " instead of " + op.type()));
              }
            }
            case "expression_statement" -> {
              SyntaxNode call = n.named().isEmpty() ? null : n.named().get(0);
              if (call != null && call.type().equals("call_expression")) {
                SyntaxNode fn = call.child("function");
                SyntaxNode args = call.child("arguments");
                if (fn != null
                    && parsed.text(fn).equals("next")
                    && args != null
                    && args.named().isEmpty()
                    && line.strip().equals(parsed.text(n).strip())) {
                  out.add(
                      new Mutation(
                          "REMOVE_NEXT_CALL",
                          n.startLine(),
                          line,
                          "",
                          "Removes the call to next() in this middleware"));
                }
              }
            }
            case "call_expression" -> {
              SyntaxNode fn = n.child("function");
              SyntaxNode args = n.child("arguments");
              if (fn == null || args == null) return;
              String name = parsed.text(fn);
              List<SyntaxNode> a = args.named();
              if ((name.equals("useEffect") || name.equals("useLayoutEffect"))
                  && a.size() == 2
                  && a.get(1).type().equals("array")) {
                List<SyntaxNode> deps = a.get(1).named();
                if (!deps.isEmpty()) {
                  SyntaxNode removed = deps.get(deps.size() - 1);
                  List<String> kept =
                      deps.subList(0, deps.size() - 1).stream().map(parsed::text).toList();
                  out.add(
                      replaceNode(
                          parsed,
                          lines,
                          a.get(1),
                          "[" + String.join(", ", kept) + "]",
                          "REMOVE_EFFECT_DEPENDENCY",
                          "Removes " + parsed.text(removed) + " from the effect's dependencies"));
                }
              }
              // setItems([...items, x]) → items.push(x)
              if (name.matches("set[A-Z]\\w*")
                  && a.size() == 1
                  && a.get(0).type().equals("array")) {
                List<SyntaxNode> el = a.get(0).named();
                if (el.size() == 2 && el.get(0).type().equals("spread_element")) {
                  SyntaxNode spread = lastNamed(el.get(0));
                  if (spread != null && spread.type().equals("identifier")) {
                    out.add(
                        replace(
                            parsed,
                            lines,
                            n,
                            parsed.text(spread) + ".push(" + parsed.text(el.get(1)) + ")",
                            "MUTATE_STATE_DIRECTLY",
                            "Changes "
                                + parsed.text(spread)
                                + " in place instead of calling "
                                + name));
                  }
                }
              }
            }
            default -> {}
          }
        });
    return out;
  }

  private static Mutation replace(
      Parsed p,
      String[] lines,
      SyntaxNode n,
      String replacement,
      String operator,
      String description) {
    return replaceNode(p, lines, n, replacement, operator, description);
  }

  /** Replaces a node's text within its (single) line, using byte offsets of that line. */
  private static Mutation replaceNode(
      Parsed p,
      String[] lines,
      SyntaxNode n,
      String replacement,
      String operator,
      String description) {
    String line = lines[n.startLine() - 1];
    int lineStartByte = lineStartByte(p.bytes(), n.startLine());
    byte[] lb = line.getBytes(StandardCharsets.UTF_8);
    int a = n.startByte() - lineStartByte;
    int b = n.endByte() - lineStartByte;
    String after =
        new String(lb, 0, a, StandardCharsets.UTF_8)
            + replacement
            + new String(lb, b, lb.length - b, StandardCharsets.UTF_8);
    return new Mutation(operator, n.startLine(), line, after, description);
  }

  private static int lineStartByte(byte[] bytes, int line) {
    int current = 1;
    for (int i = 0; i < bytes.length && current < line; i++)
      if (bytes[i] == '\n') {
        current++;
        if (current == line) return i + 1;
      }
    return 0;
  }

  private static @Nullable SyntaxNode lastNamed(SyntaxNode n) {
    List<SyntaxNode> named = n.named();
    return named.isEmpty() ? null : named.get(named.size() - 1);
  }

  private static void walk(SyntaxNode n, java.util.function.Consumer<SyntaxNode> visit) {
    visit.accept(n);
    for (SyntaxNode c : n.children()) walk(c, visit);
  }
}
