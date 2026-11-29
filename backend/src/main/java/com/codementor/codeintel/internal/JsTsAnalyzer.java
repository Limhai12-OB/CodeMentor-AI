package com.codementor.codeintel.internal;

import com.codementor.codeintel.Analyzers;
import com.codementor.codeintel.CodeModel.AnnotationDecl;
import com.codementor.codeintel.CodeModel.Diagnostic;
import com.codementor.codeintel.CodeModel.FileAnalysis;
import com.codementor.codeintel.CodeModel.ImportDecl;
import com.codementor.codeintel.CodeModel.ReferenceDecl;
import com.codementor.codeintel.CodeModel.RouteDecl;
import com.codementor.codeintel.CodeModel.SourceFile;
import com.codementor.codeintel.CodeModel.SymbolDecl;
import com.codementor.codeintel.LanguageAnalyzer;
import com.codementor.codeintel.internal.TreeSitterParser.Dialect;
import com.codementor.codeintel.internal.TreeSitterParser.Parsed;
import com.codementor.codeintel.internal.TreeSitterParser.SyntaxNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * JavaScript / TypeScript / TSX analyzer on Tree-sitter (REPOSITORY_PROCESSING.md §4.3; P4-29,
 * P4-30). A typed walk over the syntax tree (nesting and enclosing scopes are needed, which plain
 * queries can't express) extracts modules, imports/exports (ESM + literal CommonJS), classes,
 * functions, React components and hooks, TS types, JSX usage, calls, and Express / Next.js / NestJS
 * routes. Import bindings and exports go into {@code fileFacts} for the resolver. Parse only: no
 * code is evaluated.
 */
@Component
public class JsTsAnalyzer implements LanguageAnalyzer {

  public static final String VERSION = "jsts-2";

  /** Below the registry's 5 s guard, so the native parse stops itself (spike condition 3). */
  static final long PARSE_BUDGET_NANOS = Analyzers.TIMEOUT.toNanos() - 500_000_000L;

  private static final Set<String> FUNCTION_VALUES =
      Set.of("arrow_function", "function_expression", "function", "generator_function");
  private static final Set<String> CLASS_DECLS =
      Set.of("class_declaration", "abstract_class_declaration");
  private static final Set<String> JSX =
      Set.of("jsx_element", "jsx_self_closing_element", "jsx_fragment");
  private static final Set<String> BRANCHES =
      Set.of(
          "if_statement",
          "for_statement",
          "for_in_statement",
          "while_statement",
          "do_statement",
          "switch_case",
          "catch_clause",
          "ternary_expression");
  private static final Set<String> HTTP =
      Set.of("get", "post", "put", "patch", "delete", "all", "use", "options", "head");
  private static final Set<String> NEXT_HANDLERS =
      Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS");
  private static final Set<String> NEST_CLASS_DECORATORS =
      Set.of("Controller", "Injectable", "Module", "Resolver", "WebSocketGateway");
  private static final Map<String, String> NEST_METHODS =
      Map.of(
          "Get", "GET", "Post", "POST", "Put", "PUT", "Patch", "PATCH", "Delete", "DELETE", "All",
          "ALL", "Options", "OPTIONS", "Head", "HEAD");
  private static final Pattern HOOK = Pattern.compile("use[A-Z0-9].*");

  @Override
  public Set<String> languages() {
    return Set.of("javascript", "typescript");
  }

  @Override
  public String version() {
    return VERSION;
  }

  @Override
  public FileAnalysis analyze(SourceFile file) {
    Parsed parsed =
        TreeSitterParser.parse(
            dialect(file.path(), file.language()),
            file.text(),
            System.nanoTime() + PARSE_BUDGET_NANOS);
    if (parsed == null) {
      return FileAnalysis.failed(
          "TIMEOUT",
          new Diagnostic(
              "WARNING",
              "PARSE_TIMEOUT",
              "Parsing took longer than the time limit; the file is searched by lines only",
              null));
    }
    return new Walk(file, parsed).run();
  }

  static Dialect dialect(String path, String language) {
    String lower = path.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".tsx")) return Dialect.TSX;
    if (language.equals("typescript")) return Dialect.TYPESCRIPT;
    return Dialect.JAVASCRIPT; // the JavaScript grammar includes JSX
  }

  /** One file's extraction state. */
  static final class Walk {
    final SourceFile file;
    final Parsed p;
    final String module;
    final List<SymbolDecl> symbols = new ArrayList<>();
    final List<ImportDecl> imports = new ArrayList<>();
    final List<ReferenceDecl> refs = new ArrayList<>();
    final List<RouteDecl> routes = new ArrayList<>();
    final List<Diagnostic> diagnostics = new ArrayList<>();
    final Map<String, String> facts = new TreeMap<>();
    final Map<String, Integer> topLevel = new LinkedHashMap<>(); // name → localId
    final Set<String> exportedLocals = new HashSet<>();
    final Set<String> routerInstances = new HashSet<>();
    final Set<String> moduleRoles = new LinkedHashSet<>();
    int moduleId;
    int nextId;

    Walk(SourceFile file, Parsed p) {
      this.file = file;
      this.p = p;
      String path = file.path();
      int dot = path.lastIndexOf('.');
      this.module = dot > path.lastIndexOf('/') ? path.substring(0, dot) : path;
    }

    FileAnalysis run() {
      SyntaxNode root = p.root();
      int lines = Math.max(1, root.endLine());
      moduleId =
          add(
              null,
              "MODULE",
              module.substring(module.lastIndexOf('/') + 1),
              module,
              null,
              1,
              lines,
              List.of(),
              List.of(),
              List.of(),
              null,
              false,
              true,
              null,
              List.of(),
              lines,
              null);
      directive(root);
      List<SyntaxNode> top = root.named();
      for (int i = 0; i < top.size(); i++)
        statement(top.get(i), i > 0 ? top.get(i - 1) : null, moduleId, false);
      markExports();
      nextRoutes();
      if ("use client".equals(facts.get("directive"))) moduleRoles.add("USE_CLIENT");
      if ("use server".equals(facts.get("directive"))) moduleRoles.add("USE_SERVER");
      if (!moduleRoles.isEmpty()) {
        SymbolDecl m = symbols.get(0);
        symbols.set(0, withRoles(m, new ArrayList<>(moduleRoles)));
      }
      String status = "PARSED";
      if (p.hasError()) {
        status = "PARTIAL";
        SyntaxNode err = firstError(root);
        diagnostics.add(
            new Diagnostic(
                "WARNING",
                "PARSE_ERROR",
                "Syntax error; facts after it may be incomplete",
                err == null ? null : err.startLine()));
      }
      return new FileAnalysis(
          List.copyOf(symbols),
          List.copyOf(imports),
          List.copyOf(refs),
          List.copyOf(routes),
          List.copyOf(diagnostics),
          Map.copyOf(facts),
          status);
    }

    // ------------------------------------------------------------------ statements

    void statement(SyntaxNode n, @Nullable SyntaxNode prev, int owner, boolean exported) {
      switch (n.type()) {
        case "import_statement" -> importStatement(n);
        case "export_statement" -> exportStatement(n, prev, owner);
        case "function_declaration", "generator_function_declaration" ->
            function(n, n.child("name"), n, prev, owner, exported);
        case "lexical_declaration", "variable_declaration" -> variables(n, prev, owner, exported);
        case "class_declaration", "abstract_class_declaration" ->
            clazz(n, prev, owner, exported, List.of());
        case "interface_declaration" -> typeDecl(n, "INTERFACE", prev, owner, exported);
        case "type_alias_declaration" -> typeDecl(n, "TYPE_ALIAS", prev, owner, exported);
        case "enum_declaration" -> typeDecl(n, "ENUM", prev, owner, exported);
        case "expression_statement" -> expressionStatement(n, owner);
        case "comment" -> {}
        default -> scan(n, owner);
      }
    }

    void importStatement(SyntaxNode n) {
      SyntaxNode source = n.child("source");
      if (source == null) return;
      String spec = unquote(text(source));
      SyntaxNode clause = n.firstOfType("import_clause");
      imports.add(new ImportDecl(spec, clause == null ? "SIDE_EFFECT" : "IMPORT", n.startLine()));
      if (clause == null) return;
      for (SyntaxNode c : clause.named()) {
        switch (c.type()) {
          case "identifier" -> bind(text(c), spec, "default");
          case "namespace_import" -> {
            SyntaxNode id = c.firstOfType("identifier");
            if (id != null) bind(text(id), spec, "*");
          }
          case "named_imports" -> {
            for (SyntaxNode s : c.named()) {
              if (!s.type().equals("import_specifier")) continue;
              SyntaxNode name = s.child("name");
              SyntaxNode alias = s.child("alias");
              if (name != null) bind(text(alias != null ? alias : name), spec, text(name));
            }
          }
          default -> {}
        }
      }
    }

    void bind(String local, String spec, String imported) {
      facts.put("binding:" + local, spec + "|" + imported);
    }

    void exportStatement(SyntaxNode n, @Nullable SyntaxNode prev, int owner) {
      SyntaxNode source = n.child("source");
      boolean isDefault =
          n.children().stream().anyMatch(c -> !c.isNamed() && c.type().equals("default"));
      SyntaxNode clause = n.firstOfType("export_clause");
      if (source != null) { // re-export
        String spec = unquote(text(source));
        imports.add(new ImportDecl(spec, "REEXPORT", n.startLine()));
        if (clause != null) {
          for (SyntaxNode s : clause.named()) {
            SyntaxNode name = s.child("name");
            SyntaxNode alias = s.child("alias");
            if (name != null)
              facts.put("reexport:" + text(alias != null ? alias : name), spec + "|" + text(name));
          }
        } else {
          SyntaxNode ns = n.firstOfType("namespace_export");
          if (ns != null && ns.firstOfType("identifier") != null) {
            facts.put("reexport:" + text(ns.firstOfType("identifier")), spec + "|*");
          } else {
            int k = 0;
            while (facts.containsKey("reexportall:" + k)) k++;
            facts.put("reexportall:" + k, spec);
          }
        }
        return;
      }
      if (clause != null) {
        for (SyntaxNode s : clause.named()) {
          SyntaxNode name = s.child("name");
          SyntaxNode alias = s.child("alias");
          if (name == null) continue;
          String exportedAs = text(alias != null ? alias : name);
          facts.put("export:" + exportedAs, text(name));
          exportedLocals.add(text(name));
        }
        return;
      }
      SyntaxNode decl = n.child("declaration");
      List<SyntaxNode> decorators = n.children("decorator");
      if (decl != null) {
        int before = symbols.size();
        if (CLASS_DECLS.contains(decl.type())) clazz(decl, prev, owner, true, decorators);
        else statement(decl, prev, owner, true);
        if (isDefault && symbols.size() > before)
          facts.put("export:default", symbols.get(before).name());
        return;
      }
      SyntaxNode value = n.child("value");
      if (value != null && isDefault) {
        if (value.type().equals("identifier")) {
          facts.put("export:default", text(value));
          exportedLocals.add(text(value));
        } else if (FUNCTION_VALUES.contains(value.type()) || value.type().equals("class")) {
          SyntaxNode name = value.child("name");
          int before = symbols.size();
          if (value.type().equals("class")) clazz(value, prev, owner, true, decorators);
          else function(value, name, n, prev, owner, true);
          if (symbols.size() > before) facts.put("export:default", symbols.get(before).name());
        } else {
          scan(value, owner);
        }
      }
    }

    void variables(SyntaxNode n, @Nullable SyntaxNode prev, int owner, boolean exported) {
      for (SyntaxNode d : n.named()) {
        if (!d.type().equals("variable_declarator")) continue;
        SyntaxNode name = d.child("name");
        SyntaxNode value = d.child("value");
        if (name == null) continue;
        if (value != null
            && requireCall(value) != null) { // const x = require('y') / const {a} = require('y')
          String spec = requireCall(value);
          imports.add(new ImportDecl(spec, "REQUIRE", d.startLine()));
          if (name.type().equals("identifier")) bind(text(name), spec, "default");
          else if (name.type().equals("object_pattern")) destructure(name, spec);
          continue;
        }
        if (value != null && expressInstance(value)) routerInstances.add(text(name));
        if (!name.type().equals("identifier")) {
          if (value != null) scan(value, owner);
          continue;
        }
        if (value != null && FUNCTION_VALUES.contains(value.type())) {
          function(value, name, n, prev, owner, exported);
        } else if (value != null && value.type().equals("class")) {
          clazz(value, prev, owner, exported, List.of(), text(name));
        } else if (owner == moduleId) {
          String type = typeName(d.child("type"));
          int id =
              add(
                  owner,
                  "VARIABLE",
                  text(name),
                  qn(text(name), owner),
                  null,
                  d.startLine(),
                  d.endLine(),
                  List.of(kindOf(n)),
                  List.of(),
                  List.of(),
                  doc(prev),
                  exported,
                  false,
                  type,
                  List.of(),
                  d.endLine() - d.startLine() + 1,
                  null);
          topLevel.putIfAbsent(text(name), id);
          if (value != null) scan(value, id);
        } else if (value != null) {
          scan(value, owner);
        }
      }
    }

    void destructure(SyntaxNode pattern, String spec) {
      for (SyntaxNode c : pattern.named()) {
        if (c.type().equals("shorthand_property_identifier_pattern")) bind(text(c), spec, text(c));
        else if (c.type().equals("pair_pattern")
            && c.child("key") != null
            && c.child("value") != null) {
          bind(text(c.child("value")), spec, text(c.child("key")));
        }
      }
    }

    void expressionStatement(SyntaxNode n, int owner) {
      SyntaxNode e = n.named().isEmpty() ? null : n.named().get(0);
      if (e != null && e.type().equals("assignment_expression")) {
        SyntaxNode left = e.child("left");
        SyntaxNode right = e.child("right");
        String l = left == null ? "" : text(left);
        if (right != null
            && (l.equals("module.exports")
                || l.startsWith("module.exports.")
                || l.startsWith("exports."))) {
          commonJsExport(l, right, owner);
          return;
        }
      }
      scan(n, owner);
    }

    void commonJsExport(String left, SyntaxNode right, int owner) {
      String name =
          left.equals("module.exports") ? "default" : left.substring(left.lastIndexOf('.') + 1);
      if (right.type().equals("identifier")) {
        facts.put("export:" + name, text(right));
        exportedLocals.add(text(right));
      } else if (right.type().equals("object") && name.equals("default")) {
        for (SyntaxNode prop : right.named()) {
          if (prop.type().equals("shorthand_property_identifier")) {
            facts.put("export:" + text(prop), text(prop));
            exportedLocals.add(text(prop));
          } else if (prop.type().equals("pair")
              && prop.child("key") != null
              && prop.child("value") != null
              && prop.child("value").type().equals("identifier")) {
            facts.put("export:" + unquote(text(prop.child("key"))), text(prop.child("value")));
            exportedLocals.add(text(prop.child("value")));
          }
        }
      } else if (FUNCTION_VALUES.contains(right.type())) {
        String fn = name.equals("default") ? module.substring(module.lastIndexOf('/') + 1) : name;
        int before = symbols.size();
        function(right, null, right, null, owner, true, fn);
        if (symbols.size() > before) facts.put("export:" + name, symbols.get(before).name());
      } else {
        scan(right, owner);
      }
    }

    // ------------------------------------------------------------------ declarations

    void function(
        SyntaxNode fn,
        @Nullable SyntaxNode nameNode,
        SyntaxNode span,
        @Nullable SyntaxNode prev,
        int owner,
        boolean exported) {
      function(fn, nameNode, span, prev, owner, exported, null);
    }

    void function(
        SyntaxNode fn,
        @Nullable SyntaxNode nameNode,
        SyntaxNode span,
        @Nullable SyntaxNode prev,
        int owner,
        boolean exported,
        @Nullable String fallbackName) {
      String name =
          nameNode != null ? text(nameNode) : fallbackName != null ? fallbackName : "default";
      boolean component = Character.isUpperCase(name.charAt(0)) && containsJsx(fn);
      List<String> roles = new ArrayList<>();
      if (component) roles.add("REACT_COMPONENT");
      if (HOOK.matcher(name).matches()) roles.add("HOOK");
      List<String> modifiers = new ArrayList<>();
      if (fn.children().stream().anyMatch(c -> !c.isNamed() && c.type().equals("async")))
        modifiers.add("async");
      if (fn.type().contains("generator")) modifiers.add("generator");
      SyntaxNode params =
          fn.child("parameters") != null ? fn.child("parameters") : fn.child("parameter");
      SyntaxNode returnType = fn.child("return_type");
      String signature =
          name
              + (params == null
                  ? "()"
                  : params.type().equals("formal_parameters")
                      ? text(params)
                      : "(" + text(params) + ")")
              + (returnType == null ? "" : text(returnType));
      int id =
          add(
              owner,
              component ? "COMPONENT" : "FUNCTION",
              name,
              qn(name, owner),
              clip(signature),
              span.startLine(),
              span.endLine(),
              modifiers,
              List.of(),
              roles,
              doc(prev),
              exported,
              false,
              typeName(returnType),
              paramTypes(params),
              span.endLine() - span.startLine() + 1,
              complexity(fn));
      if (owner == moduleId) topLevel.putIfAbsent(name, id);
      SyntaxNode body = fn.child("body");
      if (body != null) scan(body, id);
      if (params != null) scan(params, id);
    }

    void clazz(
        SyntaxNode n,
        @Nullable SyntaxNode prev,
        int owner,
        boolean exported,
        List<SyntaxNode> outerDecorators) {
      clazz(n, prev, owner, exported, outerDecorators, null);
    }

    void clazz(
        SyntaxNode n,
        @Nullable SyntaxNode prev,
        int owner,
        boolean exported,
        List<SyntaxNode> outerDecorators,
        @Nullable String assignedName) {
      SyntaxNode nameNode = n.child("name");
      String name =
          nameNode != null ? text(nameNode) : assignedName != null ? assignedName : "default";
      List<SyntaxNode> decoratorNodes = new ArrayList<>(outerDecorators);
      decoratorNodes.addAll(n.children("decorator"));
      for (SyntaxNode c : n.children())
        if (c.type().equals("decorator") && c.field() == null) decoratorNodes.add(c);
      List<AnnotationDecl> decorators = decorators(decoratorNodes);
      List<String> roles = new ArrayList<>();
      Set<String> decoratorNames = new HashSet<>();
      decorators.forEach(d -> decoratorNames.add(d.name()));
      if (decoratorNames.contains("Controller")) roles.add("NEST_CONTROLLER");
      if (decoratorNames.contains("Injectable")) roles.add("NEST_SERVICE");
      if (decoratorNames.contains("Module")) roles.add("NEST_MODULE");
      if (decoratorNames.contains("Entity")) roles.add("ENTITY");
      List<String> modifiers = new ArrayList<>();
      if (n.type().equals("abstract_class_declaration")) modifiers.add("abstract");
      SyntaxNode heritage = n.firstOfType("class_heritage");
      List<String[]> supers = new ArrayList<>(); // {kind, target, scope}
      if (heritage != null) {
        SyntaxNode ext = heritage.firstOfType("extends_clause");
        if (ext != null) {
          SyntaxNode value =
              ext.child("value") != null
                  ? ext.child("value")
                  : ext.named().isEmpty() ? null : ext.named().get(0);
          if (value != null) supers.add(new String[] {"EXTENDS", text(value)});
        } else if (!heritage
            .named()
            .isEmpty()) { // JavaScript: class_heritage holds the expression directly
          supers.add(new String[] {"EXTENDS", text(heritage.named().get(0))});
        }
        SyntaxNode impl = heritage.firstOfType("implements_clause");
        if (impl != null)
          for (SyntaxNode t : impl.named()) supers.add(new String[] {"IMPLEMENTS", baseType(t)});
      }
      for (String[] s : supers) {
        String base = s[1].replaceAll("<.*", "");
        if (s[0].equals("EXTENDS")
            && (base.equals("Component")
                || base.equals("React.Component")
                || base.equals("PureComponent")
                || base.equals("React.PureComponent"))) {
          roles.add("REACT_COMPONENT");
        }
      }
      int id =
          add(
              owner,
              "CLASS",
              name,
              qn(name, owner),
              null,
              n.startLine(),
              n.endLine(),
              modifiers,
              decorators,
              roles,
              doc(prev),
              exported,
              false,
              null,
              List.of(),
              n.endLine() - n.startLine() + 1,
              null);
      if (owner == moduleId) topLevel.putIfAbsent(name, id);
      for (String[] s : supers) {
        String target = s[1].replaceAll("<.*", "").strip();
        int dot = target.lastIndexOf('.');
        refs.add(
            new ReferenceDecl(
                id,
                s[0],
                dot < 0 ? target : target.substring(dot + 1),
                dot < 0 ? null : target.substring(0, dot),
                null,
                n.startLine(),
                Map.of()));
      }
      for (AnnotationDecl d : decorators)
        refs.add(new ReferenceDecl(id, "ANNOTATED_WITH", d.name(), null, null, d.line(), Map.of()));
      boolean nest = decoratorNames.stream().anyMatch(NEST_CLASS_DECORATORS::contains);
      String prefix =
          nest && decoratorNames.contains("Controller")
              ? decoratorValue(decorators, "Controller")
              : null;
      SyntaxNode body = n.child("body");
      if (body == null) return;
      Map<String, String> fieldTypes = new HashMap<>();
      List<SyntaxNode> pending = new ArrayList<>();
      SyntaxNode prevMember = null;
      for (SyntaxNode m : body.named()) {
        switch (m.type()) {
          case "decorator" -> pending.add(m);
          case "method_definition" -> {
            List<SyntaxNode> md = new ArrayList<>(pending);
            md.addAll(m.children("decorator"));
            method(m, prevMember, id, md, nest, prefix, fieldTypes);
            pending.clear();
          }
          case "public_field_definition", "field_definition" -> {
            SyntaxNode fname = m.child("name") != null ? m.child("name") : m.child("property");
            if (fname != null) {
              String type = typeName(m.child("type"));
              if (type != null) fieldTypes.put(text(fname), type);
              int fid =
                  add(
                      id,
                      "FIELD",
                      text(fname),
                      qn(name + "." + text(fname), moduleId),
                      null,
                      m.startLine(),
                      m.endLine(),
                      List.of(),
                      decorators(pending),
                      List.of(),
                      doc(prevMember),
                      false,
                      false,
                      type,
                      List.of(),
                      null,
                      null);
              if (type != null)
                refs.add(
                    new ReferenceDecl(
                        fid, "HAS_FIELD_OF_TYPE", type, null, null, m.startLine(), Map.of()));
              SyntaxNode value = m.child("value");
              if (value != null) scan(value, fid);
            }
            pending.clear();
          }
          default -> scan(m, id);
        }
        if (!m.type().equals("comment")) prevMember = m;
        else prevMember = m;
      }
    }

    void method(
        SyntaxNode m,
        @Nullable SyntaxNode prev,
        int classId,
        List<SyntaxNode> decoratorNodes,
        boolean nest,
        @Nullable String prefix,
        Map<String, String> fieldTypes) {
      SyntaxNode nameNode = m.child("name");
      String name = nameNode == null ? "anonymous" : text(nameNode);
      String className = symbols.get(classId).name();
      boolean ctor = name.equals("constructor");
      List<AnnotationDecl> decorators = decorators(decoratorNodes);
      SyntaxNode params = m.child("parameters");
      SyntaxNode returnType = m.child("return_type");
      List<String> modifiers = new ArrayList<>();
      for (SyntaxNode c : m.children()) {
        if (c.type().equals("accessibility_modifier")) modifiers.add(text(c));
        if (!c.isNamed() && Set.of("static", "async", "get", "set").contains(c.type()))
          modifiers.add(c.type());
      }
      List<String> roles = new ArrayList<>();
      String route = null;
      String httpMethod = null;
      for (AnnotationDecl d : decorators) {
        if (nest && NEST_METHODS.containsKey(d.name())) {
          httpMethod = NEST_METHODS.get(d.name()).equals("ALL") ? null : NEST_METHODS.get(d.name());
          Object v = d.values().get("value");
          route = joinPath(prefix, v == null ? "" : v.toString());
          roles.add("REQUEST_HANDLER");
        }
      }
      int id =
          add(
              classId,
              ctor ? "CONSTRUCTOR" : "METHOD",
              name,
              qn(className + "." + name, moduleId),
              clip(
                  name
                      + (params == null ? "()" : text(params))
                      + (returnType == null ? "" : text(returnType))),
              m.startLine(),
              m.endLine(),
              modifiers,
              decorators,
              roles,
              doc(prev),
              false,
              false,
              typeName(returnType),
              paramTypes(params),
              m.endLine() - m.startLine() + 1,
              complexity(m));
      for (AnnotationDecl d : decorators)
        refs.add(new ReferenceDecl(id, "ANNOTATED_WITH", d.name(), null, null, d.line(), Map.of()));
      if (route != null) routes.add(new RouteDecl("NESTJS", httpMethod, route, id, m.startLine()));
      if (ctor && params != null) {
        // TS parameter properties (`private readonly repo: Repo`) are fields; their types are
        // injection points.
        for (SyntaxNode param : params.named()) {
          boolean property =
              param.children().stream()
                  .anyMatch(c ->
                      c.type().equals("accessibility_modifier") || c.type().equals("readonly"));
          SyntaxNode pattern = param.child("pattern");
          String type = typeName(param.child("type"));
          if (pattern == null || type == null) continue;
          if (property) {
            fieldTypes.put(text(pattern), type);
            int fid =
                add(
                    classId,
                    "FIELD",
                    text(pattern),
                    qn(className + "." + text(pattern), moduleId),
                    null,
                    param.startLine(),
                    param.endLine(),
                    List.of(),
                    List.of(),
                    List.of(),
                    null,
                    false,
                    false,
                    type,
                    List.of(),
                    null,
                    null);
            refs.add(
                new ReferenceDecl(
                    fid, "HAS_FIELD_OF_TYPE", type, null, null, param.startLine(), Map.of()));
          }
          if (nest)
            refs.add(
                new ReferenceDecl(
                    classId,
                    "INJECTS",
                    type,
                    null,
                    null,
                    param.startLine(),
                    Map.of("via", "constructor")));
        }
      }
      SyntaxNode body = m.child("body");
      if (body != null) scan(body, id, fieldTypes);
    }

    void typeDecl(
        SyntaxNode n, String kind, @Nullable SyntaxNode prev, int owner, boolean exported) {
      SyntaxNode nameNode = n.child("name");
      if (nameNode == null) return;
      String name = text(nameNode);
      int id =
          add(
              owner,
              kind,
              name,
              qn(name, owner),
              null,
              n.startLine(),
              n.endLine(),
              List.of(),
              List.of(),
              List.of(),
              doc(prev),
              exported,
              false,
              null,
              List.of(),
              n.endLine() - n.startLine() + 1,
              null);
      if (owner == moduleId) topLevel.putIfAbsent(name, id);
      SyntaxNode ext = n.firstOfType("extends_type_clause");
      if (ext != null) {
        for (SyntaxNode t : ext.named())
          refs.add(
              new ReferenceDecl(id, "EXTENDS", baseType(t), null, null, n.startLine(), Map.of()));
      }
    }

    // ------------------------------------------------------------------ expressions

    void scan(SyntaxNode n, int owner) {
      scan(n, owner, Map.of());
    }

    /** References inside a subtree (calls, hooks, JSX, `new`, routes, nested functions). */
    void scan(SyntaxNode root, int owner, Map<String, String> fieldTypes) {
      java.util.Deque<SyntaxNode> stack = new java.util.ArrayDeque<>();
      stack.push(root);
      while (!stack.isEmpty()) {
        SyntaxNode n = stack.pop();
        switch (n.type()) {
          case "call_expression" -> call(n, owner, fieldTypes);
          case "new_expression" -> {
            SyntaxNode ctor = n.child("constructor");
            if (ctor != null) {
              String t = text(ctor);
              int dot = t.lastIndexOf('.');
              refs.add(
                  new ReferenceDecl(
                      owner,
                      "INSTANTIATES",
                      dot < 0 ? t : t.substring(dot + 1),
                      dot < 0 ? null : t.substring(0, dot),
                      arity(n.child("arguments")),
                      n.startLine(),
                      Map.of()));
            }
          }
          case "jsx_opening_element", "jsx_self_closing_element" -> {
            SyntaxNode name = n.child("name");
            if (name != null) {
              String t = text(name);
              if (Character.isUpperCase(t.charAt(0)) || t.contains(".")) {
                int dot = t.lastIndexOf('.');
                refs.add(
                    new ReferenceDecl(
                        owner,
                        "RENDERS",
                        dot < 0 ? t : t.substring(dot + 1),
                        dot < 0 ? null : t.substring(0, dot),
                        null,
                        n.startLine(),
                        Map.of()));
              }
            }
          }
          case "class" -> {
            clazz(n, null, owner, false, List.of());
            continue;
          }
          case "variable_declarator" -> { // app/router instances created inside functions
            // (createApp())
            SyntaxNode name = n.child("name");
            SyntaxNode value = n.child("value");
            if (name != null
                && value != null
                && name.type().equals("identifier")
                && expressInstance(value)) {
              routerInstances.add(text(name));
            }
          }
          default -> {}
        }
        // Children in source order (stack: push reversed).
        List<SyntaxNode> kids = n.children();
        for (int i = kids.size() - 1; i >= 0; i--) {
          if (kids.get(i).isNamed()) stack.push(kids.get(i));
        }
      }
    }

    void call(SyntaxNode n, int owner, Map<String, String> fieldTypes) {
      SyntaxNode fn = n.child("function");
      SyntaxNode args = n.child("arguments");
      if (fn == null) return;
      Integer arity = arity(args);
      if (fn.type().equals("identifier")) {
        String name = text(fn);
        if (name.equals("require")) {
          String spec = firstStringArg(args);
          if (spec == null) dynamicImport(n);
          else if (!imports.stream()
              .anyMatch(i -> i.specifier().equals(spec) && i.line() == n.startLine())) {
            imports.add(new ImportDecl(spec, "REQUIRE", n.startLine()));
          }
          return;
        }
        refs.add(
            new ReferenceDecl(
                owner,
                HOOK.matcher(name).matches() ? "USES_HOOK" : "CALLS",
                name,
                null,
                arity,
                n.startLine(),
                Map.of()));
        return;
      }
      if (fn.type().equals("import")) {
        String spec = firstStringArg(args);
        if (spec == null) dynamicImport(n);
        else imports.add(new ImportDecl(spec, "DYNAMIC_IMPORT", n.startLine()));
        return;
      }
      if (fn.type().equals("member_expression")) {
        SyntaxNode object = fn.child("object");
        SyntaxNode property = fn.child("property");
        if (object == null || property == null) return;
        String obj = text(object);
        String method = text(property);
        if (routerInstances.contains(obj) && HTTP.contains(method)) expressRoute(n, method, args);
        if (method.equals("listen") && (routerInstances.contains(obj) || portLike(args))) {
          facts.put("entry:server", String.valueOf(n.startLine()));
          moduleRoles.add("SERVER_BOOTSTRAP");
        }
        if (obj.equals("NestFactory") && method.startsWith("create")) {
          facts.put("entry:nest", String.valueOf(n.startLine()));
          moduleRoles.add("NEST_BOOTSTRAP");
        }
        Map<String, String> hints = new LinkedHashMap<>();
        if (object.type().equals("member_expression")
            && "this"
                .equals(object.child("object") == null ? null : text(object.child("object")))) {
          String field = text(object.child("property"));
          if (fieldTypes.containsKey(field)) hints.put("receiverType", fieldTypes.get(field));
        }
        refs.add(
            new ReferenceDecl(
                owner,
                HOOK.matcher(method).matches() ? "USES_HOOK" : "CALLS",
                method,
                clip(obj),
                arity,
                n.startLine(),
                Map.copyOf(hints)));
      }
    }

    /** `server.listen(3000)` / `app.listen(port)` / `listen(process.env.PORT)`: a server start. */
    boolean portLike(@Nullable SyntaxNode args) {
      if (args == null || args.named().isEmpty()) return false;
      SyntaxNode first = args.named().get(0);
      if (first.type().equals("number")) return true;
      return text(first).toLowerCase(Locale.ROOT).contains("port");
    }

    void dynamicImport(SyntaxNode n) {
      diagnostics.add(
          new Diagnostic(
              "INFO",
              "DYNAMIC_IMPORT",
              "Import with a computed module name can't be resolved",
              n.startLine()));
    }

    void expressRoute(SyntaxNode call, String method, @Nullable SyntaxNode args) {
      if (args == null) return;
      List<SyntaxNode> list = args.named();
      if (list.isEmpty()) return;
      SyntaxNode first = list.get(0);
      String path = literal(first);
      if (path == null) {
        if (method.equals("use")) return; // middleware without a path
        path = "<dynamic>";
      }
      Integer handler = null;
      String handlerName = null;
      SyntaxNode last = list.get(list.size() - 1);
      if (list.size() > 1
          && (last.type().equals("identifier") || last.type().equals("member_expression"))) {
        Integer local = last.type().equals("identifier") ? topLevel.get(text(last)) : null;
        // Only functions handle requests; anything else (imported function, mounted router) is
        // resolved later.
        if (local != null && Set.of("FUNCTION", "COMPONENT").contains(symbols.get(local).kind()))
          handler = local;
        else handlerName = clip(text(last));
      }
      String verb =
          method.equals("use") || method.equals("all") ? null : method.toUpperCase(Locale.ROOT);
      routes.add(new RouteDecl("EXPRESS", verb, path, handler, call.startLine(), handlerName));
      moduleRoles.add("EXPRESS_ROUTES");
    }

    // ------------------------------------------------------------------ Next.js (file-system
    // routes)

    void nextRoutes() {
      String path = file.path();
      String name = path.substring(path.lastIndexOf('/') + 1);
      String base = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
      int app = segmentIndex(path, "app");
      int pages = segmentIndex(path, "pages");
      if (app >= 0 && Set.of("page", "route", "layout").contains(base)) {
        String route =
            nextPath(path.substring(app + "app/".length(), path.length() - name.length()));
        if (route == null) return;
        Integer def = defaultExport();
        if (base.equals("page")) {
          routes.add(new RouteDecl("NEXT_APP", "GET", route, def, 1));
          role(def, "NEXT_PAGE");
          facts.put("next:route", route);
        } else if (base.equals("layout")) {
          role(def, "NEXT_LAYOUT");
        } else {
          for (String verb : NEXT_HANDLERS) {
            Integer fn = topLevel.get(verb);
            if (fn != null && symbols.get(fn).exported()) {
              routes.add(new RouteDecl("NEXT_APP", verb, route, fn, symbols.get(fn).startLine()));
              role(fn, "NEXT_ROUTE_HANDLER");
            }
          }
          if (routes.stream().anyMatch(r -> r.framework().equals("NEXT_APP")))
            facts.put("next:route", route);
        }
      } else if (pages >= 0 && !base.startsWith("_")) {
        String rel = path.substring(pages + "pages/".length(), path.length() - name.length());
        String route = nextPath(rel + (base.equals("index") ? "" : base));
        if (route == null) return;
        boolean api = rel.startsWith("api/") || rel.equals("api");
        Integer def = defaultExport();
        if (def == null) return;
        routes.add(new RouteDecl("NEXT_PAGES", api ? null : "GET", route, def, 1));
        role(def, api ? "NEXT_ROUTE_HANDLER" : "NEXT_PAGE");
        facts.put("next:route", route);
      }
    }

    /**
     * App Router folders → URL path: (group) and @slot dropped, [id] → :id, [...x] → :x*; _private
     * → not routable.
     */
    static @Nullable String nextPath(String folders) {
      List<String> out = new ArrayList<>();
      for (String seg : folders.split("/")) {
        if (seg.isEmpty() || (seg.startsWith("(") && seg.endsWith(")")) || seg.startsWith("@"))
          continue;
        if (seg.startsWith("_")) return null;
        if (seg.startsWith("[[...") || seg.startsWith("[..."))
          out.add(":" + seg.replaceAll("[\\[\\].]", "") + "*");
        else if (seg.startsWith("[")) out.add(":" + seg.replaceAll("[\\[\\]]", ""));
        else out.add(seg);
      }
      return "/" + String.join("/", out);
    }

    static int segmentIndex(String path, String segment) {
      if (path.startsWith(segment + "/")) return 0;
      int i = path.lastIndexOf("/" + segment + "/");
      return i < 0 ? -1 : i + 1;
    }

    @Nullable Integer defaultExport() {
      String name = facts.get("export:default");
      return name == null ? null : topLevel.get(name);
    }

    void role(@Nullable Integer id, String role) {
      if (id == null) return;
      SymbolDecl s = symbols.get(id);
      if (!s.roles().contains(role)) {
        List<String> roles = new ArrayList<>(s.roles());
        roles.add(role);
        symbols.set(id, withRoles(s, roles));
      }
    }

    // ------------------------------------------------------------------ helpers

    void directive(SyntaxNode root) {
      for (SyntaxNode c : root.named()) {
        if (c.type().equals("comment")) continue;
        if (c.type().equals("expression_statement")
            && !c.named().isEmpty()
            && c.named().get(0).type().equals("string")) {
          String d = unquote(text(c.named().get(0)));
          if (d.equals("use client") || d.equals("use server")) facts.put("directive", d);
        }
        return;
      }
    }

    void markExports() {
      for (int i = 0; i < symbols.size(); i++) {
        SymbolDecl s = symbols.get(i);
        if (!s.exported()
            && s.parentLocalId() != null
            && s.parentLocalId() == moduleId
            && exportedLocals.contains(s.name())) {
          symbols.set(
              i,
              new SymbolDecl(
                  s.localId(),
                  s.parentLocalId(),
                  s.kind(),
                  s.name(),
                  s.qualifiedName(),
                  s.signature(),
                  s.startLine(),
                  s.endLine(),
                  s.modifiers(),
                  s.annotations(),
                  s.roles(),
                  s.doc(),
                  true,
                  s.synthetic(),
                  s.declaredType(),
                  s.paramTypes(),
                  s.loc(),
                  s.complexity()));
        }
      }
    }

    int add(
        @Nullable Integer parent,
        String kind,
        String name,
        String qn,
        @Nullable String signature,
        int start,
        int end,
        List<String> modifiers,
        List<AnnotationDecl> annotations,
        List<String> roles,
        @Nullable String doc,
        boolean exported,
        boolean synthetic,
        @Nullable String declaredType,
        List<String> paramTypes,
        @Nullable Integer loc,
        @Nullable Integer complexity) {
      int id = nextId++;
      symbols.add(
          new SymbolDecl(
              id,
              parent,
              kind,
              clip(name),
              clip(qn),
              signature,
              start,
              Math.max(start, end),
              List.copyOf(modifiers),
              List.copyOf(annotations),
              List.copyOf(roles),
              doc,
              exported,
              synthetic,
              declaredType,
              List.copyOf(paramTypes),
              loc,
              complexity));
      return id;
    }

    static SymbolDecl withRoles(SymbolDecl s, List<String> roles) {
      return new SymbolDecl(
          s.localId(),
          s.parentLocalId(),
          s.kind(),
          s.name(),
          s.qualifiedName(),
          s.signature(),
          s.startLine(),
          s.endLine(),
          s.modifiers(),
          s.annotations(),
          List.copyOf(roles),
          s.doc(),
          s.exported(),
          s.synthetic(),
          s.declaredType(),
          s.paramTypes(),
          s.loc(),
          s.complexity());
    }

    String qn(String name, int owner) {
      if (owner == moduleId) return module + "#" + name;
      SymbolDecl o = symbols.get(owner);
      String ownerName =
          o.qualifiedName().contains("#")
              ? o.qualifiedName().substring(o.qualifiedName().indexOf('#') + 1)
              : o.name();
      return module + "#" + ownerName + "." + name;
    }

    List<AnnotationDecl> decorators(List<SyntaxNode> nodes) {
      List<AnnotationDecl> out = new ArrayList<>();
      for (SyntaxNode d : nodes) {
        SyntaxNode e = d.named().isEmpty() ? null : d.named().get(0);
        if (e == null) continue;
        Map<String, Object> values = new LinkedHashMap<>();
        String name;
        if (e.type().equals("call_expression") && e.child("function") != null) {
          name = text(e.child("function"));
          String v = firstStringArg(e.child("arguments"));
          if (v != null) values.put("value", v);
        } else {
          name = text(e);
        }
        out.add(
            new AnnotationDecl(name.substring(name.lastIndexOf('.') + 1), values, d.startLine()));
      }
      return out;
    }

    static @Nullable String decoratorValue(List<AnnotationDecl> decorators, String name) {
      for (AnnotationDecl d : decorators)
        if (d.name().equals(name) && d.values().get("value") != null)
          return d.values().get("value").toString();
      return null;
    }

    static String joinPath(@Nullable String prefix, String path) {
      String a = prefix == null ? "" : prefix.replaceAll("^/+|/+$", "");
      String b = path.replaceAll("^/+|/+$", "");
      String joined = (a.isEmpty() ? "" : "/" + a) + (b.isEmpty() ? "" : "/" + b);
      return joined.isEmpty() ? "/" : joined;
    }

    @Nullable String requireCall(SyntaxNode value) {
      SyntaxNode v = value;
      // require('x').Router() → not a binding of the module
      if (!v.type().equals("call_expression")) return null;
      SyntaxNode fn = v.child("function");
      if (fn == null || !fn.type().equals("identifier") || !text(fn).equals("require")) return null;
      return firstStringArg(v.child("arguments"));
    }

    boolean expressInstance(SyntaxNode value) {
      if (!value.type().equals("call_expression") || value.child("function") == null) return false;
      String callee = text(value.child("function")).replaceAll("\\s", "");
      return callee.equals("express")
          || callee.equals("express.Router")
          || callee.equals("Router")
          || callee.equals("require(\"express\").Router")
          || callee.equals("require('express').Router")
          || callee.equals("require(\"express\")")
          || callee.equals("require('express')")
          || callee.equals("http.createServer")
          || callee.equals("https.createServer")
          || callee.equals("createServer");
    }

    @Nullable String firstStringArg(@Nullable SyntaxNode args) {
      if (args == null || args.named().isEmpty()) return null;
      return literal(args.named().get(0));
    }

    /** String literal value, or a template string without substitutions; otherwise null. */
    @Nullable String literal(SyntaxNode n) {
      if (n.type().equals("string")) return unquote(text(n));
      if (n.type().equals("template_string") && n.firstOfType("template_substitution") == null)
        return unquote(text(n));
      return null;
    }

    static @Nullable Integer arity(@Nullable SyntaxNode args) {
      if (args == null) return null;
      return (int) args.named().stream().filter(a -> !a.type().equals("comment")).count();
    }

    @Nullable String typeName(@Nullable SyntaxNode annotation) {
      if (annotation == null) return null;
      SyntaxNode t =
          annotation.type().equals("type_annotation") && !annotation.named().isEmpty()
              ? annotation.named().get(0)
              : annotation;
      return switch (t.type()) {
        case "type_identifier" -> text(t);
        case "generic_type" -> t.child("name") == null ? null : text(t.child("name"));
        case "nested_type_identifier" -> text(t);
        default -> null; // primitives, unions, object types: not a project type reference
      };
    }

    String baseType(SyntaxNode t) {
      if (t.type().equals("generic_type") && t.child("name") != null) return text(t.child("name"));
      return text(t).replaceAll("<.*", "");
    }

    List<String> paramTypes(@Nullable SyntaxNode params) {
      if (params == null || !params.type().equals("formal_parameters")) return List.of();
      List<String> out = new ArrayList<>();
      for (SyntaxNode param : params.named()) {
        String t = typeName(param.child("type"));
        out.add(t == null ? "?" : t);
      }
      return out;
    }

    boolean containsJsx(SyntaxNode n) {
      java.util.Deque<SyntaxNode> stack = new java.util.ArrayDeque<>();
      stack.push(n);
      while (!stack.isEmpty()) {
        SyntaxNode c = stack.pop();
        if (JSX.contains(c.type())) return true;
        c.children().forEach(stack::push);
      }
      return false;
    }

    /** 1 + branches + short-circuit operators (REPOSITORY_PROCESSING §5.4). */
    Integer complexity(SyntaxNode fn) {
      int count = 1;
      java.util.Deque<SyntaxNode> stack = new java.util.ArrayDeque<>();
      stack.push(fn);
      while (!stack.isEmpty()) {
        SyntaxNode c = stack.pop();
        if (BRANCHES.contains(c.type())) count++;
        if (c.type().equals("binary_expression")) {
          SyntaxNode op = c.child("operator");
          String o = op == null ? "" : op.type();
          if (o.equals("&&") || o.equals("||") || o.equals("??")) count++;
        }
        c.children().forEach(stack::push);
      }
      return count;
    }

    @Nullable String doc(@Nullable SyntaxNode prev) {
      if (prev == null || !prev.type().equals("comment")) return null;
      String t = text(prev);
      if (!t.startsWith("/**")) return null;
      String body = t.substring(3, t.length() - 2).replaceAll("(?m)^\\s*\\* ?", "").strip();
      return body.isEmpty() ? null : clip(body);
    }

    static String kindOf(SyntaxNode decl) {
      for (SyntaxNode c : decl.children())
        if (!c.isNamed() && Set.of("const", "let", "var").contains(c.type())) return c.type();
      return "var";
    }

    @Nullable SyntaxNode firstError(SyntaxNode root) {
      java.util.Deque<SyntaxNode> stack = new java.util.ArrayDeque<>();
      stack.push(root);
      while (!stack.isEmpty()) {
        SyntaxNode c = stack.pop();
        if (c.error()) return c;
        List<SyntaxNode> kids = c.children();
        for (int i = kids.size() - 1; i >= 0; i--) stack.push(kids.get(i));
      }
      return null;
    }

    String text(SyntaxNode n) {
      return p.text(n);
    }

    static String unquote(String s) {
      if (s.length() >= 2 && (s.charAt(0) == '"' || s.charAt(0) == '\'' || s.charAt(0) == '`'))
        return s.substring(1, s.length() - 1);
      return s;
    }

    static String clip(String s) {
      String one = s.replaceAll("\\s+", " ").strip();
      return one.length() <= 250 ? one : one.substring(0, 247) + "...";
    }
  }
}
