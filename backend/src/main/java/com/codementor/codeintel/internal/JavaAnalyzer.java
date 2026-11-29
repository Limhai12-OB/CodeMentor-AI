package com.codementor.codeintel.internal;

import com.codementor.codeintel.CodeModel.AnnotationDecl;
import com.codementor.codeintel.CodeModel.Diagnostic;
import com.codementor.codeintel.CodeModel.FileAnalysis;
import com.codementor.codeintel.CodeModel.ImportDecl;
import com.codementor.codeintel.CodeModel.ReferenceDecl;
import com.codementor.codeintel.CodeModel.RouteDecl;
import com.codementor.codeintel.CodeModel.SourceFile;
import com.codementor.codeintel.CodeModel.SymbolDecl;
import com.codementor.codeintel.LanguageAnalyzer;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Problem;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Modifier;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import com.github.javaparser.ast.expr.MemberValuePair;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.SuperExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.WhileStmt;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Java analyzer on JavaParser (REPOSITORY_PROCESSING.md §4.2): declarations, imports, annotations,
 * Javadoc, Spring stereotypes/routes/injection/beans, JPA, Spring Data, Lombok synthetics, and
 * unresolved references (calls with receiver-type hints, instantiations, type uses). Parsing only.
 */
@Component
public class JavaAnalyzer implements LanguageAnalyzer {

  /** Bump when the output changes (keys file_analysis_cache). */
  static final String VERSION = "java-1";

  private static final Map<String, String> STEREOTYPES =
      Map.ofEntries(
          Map.entry("SpringBootApplication", "SPRING_BOOT_APP"),
          Map.entry("RestController", "REST_CONTROLLER"),
          Map.entry("Controller", "CONTROLLER"),
          Map.entry("Service", "SPRING_SERVICE"),
          Map.entry("Repository", "SPRING_REPOSITORY"),
          Map.entry("Component", "SPRING_COMPONENT"),
          Map.entry("Configuration", "SPRING_CONFIGURATION"),
          Map.entry("ControllerAdvice", "CONTROLLER_ADVICE"),
          Map.entry("RestControllerAdvice", "CONTROLLER_ADVICE"),
          Map.entry("Entity", "ENTITY"),
          Map.entry("Embeddable", "EMBEDDABLE"),
          Map.entry("Transactional", "TRANSACTIONAL"));

  private static final Set<String> INJECTABLE_ROLES =
      Set.of(
          "REST_CONTROLLER",
          "CONTROLLER",
          "SPRING_SERVICE",
          "SPRING_REPOSITORY",
          "SPRING_COMPONENT",
          "SPRING_CONFIGURATION",
          "CONTROLLER_ADVICE",
          "SPRING_BOOT_APP");

  private static final Map<String, String> MAPPINGS =
      Map.of(
          "GetMapping",
          "GET",
          "PostMapping",
          "POST",
          "PutMapping",
          "PUT",
          "DeleteMapping",
          "DELETE",
          "PatchMapping",
          "PATCH",
          "RequestMapping",
          "");

  private static final Set<String> JPA_RELATIONS =
      Set.of("OneToMany", "ManyToOne", "OneToOne", "ManyToMany");
  private static final Set<String> DATA_REPOSITORIES =
      Set.of(
          "JpaRepository",
          "CrudRepository",
          "PagingAndSortingRepository",
          "ListCrudRepository",
          "ListPagingAndSortingRepository",
          "Repository",
          "MongoRepository",
          "R2dbcRepository",
          "ReactiveCrudRepository");
  private static final Set<String> PRIMITIVES =
      Set.of("void", "boolean", "byte", "short", "int", "long", "char", "float", "double", "var");

  @Override
  public Set<String> languages() {
    return Set.of("java");
  }

  @Override
  public String version() {
    return VERSION;
  }

  @Override
  public FileAnalysis analyze(SourceFile file) {
    ParserConfiguration config =
        new ParserConfiguration()
            .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21)
            .setAttributeComments(true)
            .setStoreTokens(true);
    ParseResult<CompilationUnit> result = new JavaParser(config).parse(file.text());
    List<Diagnostic> diagnostics = new ArrayList<>();
    for (Problem p : result.getProblems()) {
      Integer line =
          p.getLocation().flatMap(l -> l.getBegin().getRange()).map(r -> r.begin.line).orElse(null);
      String message = p.getMessage().lines().findFirst().orElse("Syntax error");
      diagnostics.add(new Diagnostic("WARNING", "PARSE_ERROR", abbreviate(message, 300), line));
      if (diagnostics.size() >= 20) break;
    }
    Optional<CompilationUnit> cu = result.getResult();
    if (cu.isEmpty()) {
      return new FileAnalysis(
          List.of(), List.of(), List.of(), List.of(), diagnostics, Map.of(), "FAILED");
    }
    Extraction x = new Extraction(file.text());
    x.run(cu.get());
    String status = diagnostics.isEmpty() ? "PARSED" : "PARTIAL";
    return new FileAnalysis(
        List.copyOf(x.symbols),
        List.copyOf(x.imports),
        List.copyOf(x.references),
        List.copyOf(x.routes),
        List.copyOf(diagnostics),
        Map.copyOf(x.facts),
        status);
  }

  /** One pass over one compilation unit. */
  private static final class Extraction {
    final String[] lines;
    final List<SymbolDecl> symbols = new ArrayList<>();
    final List<ImportDecl> imports = new ArrayList<>();
    final List<ReferenceDecl> references = new ArrayList<>();
    final List<RouteDecl> routes = new ArrayList<>();
    final Map<String, String> facts = new LinkedHashMap<>();
    String pkg = "";

    /** {@code static final String X = "..."} constants of this file (route paths may use them). */
    final Map<String, String> constants = new LinkedHashMap<>();

    int nextId = 1;

    Extraction(String text) {
      this.lines = text.split("\\R", -1);
    }

    void run(CompilationUnit cu) {
      cu.getPackageDeclaration()
          .ifPresent(p -> {
            pkg = p.getNameAsString();
            facts.put("package", pkg);
          });
      for (FieldDeclaration f : cu.findAll(FieldDeclaration.class)) {
        if (f.isStatic() && f.isFinal()) {
          for (VariableDeclarator v : f.getVariables()) {
            v.getInitializer()
                .filter(StringLiteralExpr.class::isInstance)
                .ifPresent(init ->
                    constants.put(v.getNameAsString(), ((StringLiteralExpr) init).getValue()));
          }
        }
      }
      for (var imp : cu.getImports()) {
        String kind =
            (imp.isStatic() ? "STATIC" : "")
                + (imp.isAsterisk()
                    ? (imp.isStatic() ? "_ON_DEMAND" : "ON_DEMAND")
                    : (imp.isStatic() ? "" : "SINGLE"));
        imports.add(new ImportDecl(imp.getNameAsString(), kind, line(imp)));
      }
      for (TypeDeclaration<?> type : cu.getTypes()) {
        type(type, null, pkg.isEmpty() ? "" : pkg + ".");
      }
    }

    // ------------------------------------------------------------------ types

    void type(TypeDeclaration<?> t, @Nullable Integer parent, String prefix) {
      int id = nextId++;
      String qn = prefix + t.getNameAsString();
      String kind =
          t instanceof EnumDeclaration
              ? "ENUM"
              : t instanceof RecordDeclaration
                  ? "RECORD"
                  : t instanceof AnnotationDeclaration
                      ? "ANNOTATION_TYPE"
                      : t instanceof ClassOrInterfaceDeclaration c && c.isInterface()
                          ? "INTERFACE"
                          : "CLASS";
      List<AnnotationDecl> annotations = annotations(t);
      List<String> roles = new ArrayList<>();
      for (AnnotationDecl a : annotations) {
        String role = STEREOTYPES.get(a.name());
        if (role != null && !roles.contains(role)) roles.add(role);
      }
      List<ClassOrInterfaceType> supers = new ArrayList<>();
      StringBuilder signature =
          new StringBuilder(
              modifiers(t.getModifiers()).isEmpty()
                  ? ""
                  : String.join(" ", modifiers(t.getModifiers())) + " ");
      signature
          .append(kind.toLowerCase(Locale.ROOT).replace("_type", ""))
          .append(' ')
          .append(t.getNameAsString());
      if (t instanceof ClassOrInterfaceDeclaration c) {
        if (!c.getTypeParameters().isEmpty())
          signature.append(c.getTypeParameters().toString().replace("[", "<").replace("]", ">"));
        for (ClassOrInterfaceType e : c.getExtendedTypes()) {
          supers.add(e);
          reference(id, c.isInterface() ? "EXTENDS" : "EXTENDS", e, line(e));
        }
        for (ClassOrInterfaceType i : c.getImplementedTypes()) {
          supers.add(i);
          reference(id, "IMPLEMENTS", i, line(i));
        }
        if (!c.getExtendedTypes().isEmpty())
          signature.append(" extends ").append(join(c.getExtendedTypes()));
        if (!c.getImplementedTypes().isEmpty())
          signature.append(" implements ").append(join(c.getImplementedTypes()));
      } else if (t instanceof EnumDeclaration e) {
        for (ClassOrInterfaceType i : e.getImplementedTypes())
          reference(id, "IMPLEMENTS", i, line(i));
      } else if (t instanceof RecordDeclaration r) {
        for (ClassOrInterfaceType i : r.getImplementedTypes())
          reference(id, "IMPLEMENTS", i, line(i));
      }
      // Spring Data repositories: interface X extends JpaRepository<Entity, Id>
      for (ClassOrInterfaceType s : supers) {
        if (DATA_REPOSITORIES.contains(s.getNameAsString())
            && s.getTypeArguments().isPresent()
            && !s.getTypeArguments().get().isEmpty()) {
          if (!roles.contains("SPRING_DATA_REPOSITORY")) roles.add("SPRING_DATA_REPOSITORY");
          Type entity = s.getTypeArguments().get().get(0);
          references.add(
              new ReferenceDecl(
                  id, "REPOSITORY_FOR", baseName(entity), null, null, line(s), Map.of()));
        }
      }
      for (AnnotationDecl a : annotations) {
        references.add(
            new ReferenceDecl(id, "ANNOTATED_WITH", a.name(), null, null, a.line(), Map.of()));
      }
      symbols.add(
          new SymbolDecl(
              id,
              parent,
              kind,
              t.getNameAsString(),
              qn,
              signature.toString(),
              begin(t),
              end(t),
              modifiers(t.getModifiers()),
              annotations,
              List.copyOf(roles),
              javadoc(t),
              false,
              false,
              null,
              List.of(),
              loc(t),
              null));

      // Members
      Map<String, String> fieldTypes = new LinkedHashMap<>();
      List<FieldInfo> fields = new ArrayList<>();
      for (BodyDeclaration<?> m : t.getMembers()) {
        if (m instanceof FieldDeclaration f) {
          for (VariableDeclarator v : f.getVariables()) {
            fieldTypes.put(v.getNameAsString(), typeText(v.getType()));
            fields.add(
                new FieldInfo(
                    v.getNameAsString(), typeText(v.getType()), f.isFinal(), f.isStatic()));
          }
        }
      }
      if (t instanceof RecordDeclaration r) {
        for (Parameter p : r.getParameters()) {
          int fid = nextId++;
          String type = typeText(p.getType());
          fieldTypes.put(p.getNameAsString(), type);
          symbols.add(
              new SymbolDecl(
                  fid,
                  id,
                  "FIELD",
                  p.getNameAsString(),
                  qn + "#" + p.getNameAsString(),
                  type + " " + p.getNameAsString(),
                  begin(p),
                  end(p),
                  List.of("private", "final"),
                  annotations(p),
                  List.of(),
                  null,
                  false,
                  false,
                  type,
                  List.of(),
                  null,
                  null));
          typeUses(fid, "HAS_FIELD_OF_TYPE", p.getType(), line(p));
        }
      }
      String routeBase = classRoutePrefix(annotations);
      boolean injectable = roles.stream().anyMatch(INJECTABLE_ROLES::contains);
      List<ConstructorDeclaration> constructors =
          t.getMembers().stream()
              .filter(ConstructorDeclaration.class::isInstance)
              .map(ConstructorDeclaration.class::cast)
              .toList();
      for (BodyDeclaration<?> m : t.getMembers()) {
        if (m instanceof FieldDeclaration f) {
          field(f, id, qn, roles.contains("ENTITY"));
        } else if (m instanceof MethodDeclaration md) {
          callable(md, id, qn, fieldTypes, routeBase, roles);
        } else if (m instanceof ConstructorDeclaration cd) {
          int cid = callable(cd, id, qn, fieldTypes, null, roles);
          if (injectable && (constructors.size() == 1 || cd.isAnnotationPresent("Autowired"))) {
            for (Parameter p : cd.getParameters()) {
              references.add(
                  new ReferenceDecl(
                      cid,
                      "INJECTS",
                      baseName(p.getType()),
                      p.getNameAsString(),
                      null,
                      line(p),
                      Map.of()));
            }
          }
        } else if (m instanceof EnumConstantDeclaration ec) {
          symbols.add(
              new SymbolDecl(
                  nextId++,
                  id,
                  "ENUM_CONSTANT",
                  ec.getNameAsString(),
                  qn + "#" + ec.getNameAsString(),
                  ec.getNameAsString(),
                  begin(ec),
                  end(ec),
                  List.of(),
                  annotations(ec),
                  List.of(),
                  javadoc(ec),
                  false,
                  false,
                  null,
                  List.of(),
                  null,
                  null));
        } else if (m instanceof TypeDeclaration<?> nested) {
          type(nested, id, qn + ".");
        }
      }
      if (t instanceof EnumDeclaration e) {
        for (EnumConstantDeclaration ec : e.getEntries()) {
          symbols.add(
              new SymbolDecl(
                  nextId++,
                  id,
                  "ENUM_CONSTANT",
                  ec.getNameAsString(),
                  qn + "#" + ec.getNameAsString(),
                  ec.getNameAsString(),
                  begin(ec),
                  end(ec),
                  List.of(),
                  annotations(ec),
                  List.of(),
                  javadoc(ec),
                  false,
                  false,
                  null,
                  List.of(),
                  null,
                  null));
        }
      }
      lombok(t, id, qn, annotations, fields, injectable, constructors.isEmpty());
    }

    record FieldInfo(String name, String type, boolean isFinal, boolean isStatic) {}

    void field(FieldDeclaration f, int parent, String owner, boolean entity) {
      List<AnnotationDecl> annotations = annotations(f);
      boolean inject =
          f.isAnnotationPresent("Autowired")
              || f.isAnnotationPresent("Inject")
              || f.isAnnotationPresent("Resource");
      for (VariableDeclarator v : f.getVariables()) {
        int id = nextId++;
        String type = typeText(v.getType());
        symbols.add(
            new SymbolDecl(
                id,
                parent,
                "FIELD",
                v.getNameAsString(),
                owner + "#" + v.getNameAsString(),
                type + " " + v.getNameAsString(),
                begin(f),
                end(f),
                modifiers(f.getModifiers()),
                annotations,
                List.of(),
                javadoc(f),
                false,
                false,
                type,
                List.of(),
                null,
                null));
        typeUses(id, "HAS_FIELD_OF_TYPE", v.getType(), line(v));
        if (inject) {
          references.add(
              new ReferenceDecl(
                  id,
                  "INJECTS",
                  baseName(v.getType()),
                  v.getNameAsString(),
                  null,
                  line(v),
                  Map.of()));
        }
        if (entity && annotations.stream().anyMatch(a -> JPA_RELATIONS.contains(a.name()))) {
          String target = elementType(v.getType());
          String rel =
              annotations.stream()
                  .map(AnnotationDecl::name)
                  .filter(JPA_RELATIONS::contains)
                  .findFirst()
                  .orElse("");
          references.add(
              new ReferenceDecl(
                  id, "MAPS_ENTITY", target, null, null, line(v), Map.of("relation", rel)));
        }
        v.getInitializer().ifPresent(init -> expressions(init, id, Map.of()));
      }
    }

    int callable(
        CallableDeclaration<?> c,
        int parent,
        String owner,
        Map<String, String> fieldTypes,
        @Nullable String routeBase,
        List<String> ownerRoles) {
      int id = nextId++;
      boolean ctor = c instanceof ConstructorDeclaration;
      List<String> paramTypes = c.getParameters().stream().map(p -> typeText(p.getType())).toList();
      String params = String.join(",", paramTypes);
      String returnType = c instanceof MethodDeclaration md ? typeText(md.getType()) : null;
      List<AnnotationDecl> annotations = annotations(c);
      List<String> roles = new ArrayList<>();
      for (AnnotationDecl a : annotations) {
        if (a.name().equals("Transactional")) roles.add("TRANSACTIONAL");
        if (a.name().equals("Bean")) roles.add("BEAN");
        if (a.name().equals("Test") || a.name().equals("ParameterizedTest")) roles.add("TEST");
        if (MAPPINGS.containsKey(a.name())) roles.add("REQUEST_HANDLER");
      }
      if (c instanceof MethodDeclaration md
          && md.isStatic()
          && md.getNameAsString().equals("main")
          && paramTypes.size() == 1
          && paramTypes.get(0).replace(" ", "").matches("String(\\[\\]|\\.\\.\\.)")) {
        roles.add("MAIN_METHOD");
      }
      String signature = String.join(" ", modifiers(c.getModifiers()));
      signature =
          (signature.isEmpty() ? "" : signature + " ")
              + (returnType == null ? "" : returnType + " ")
              + c.getNameAsString()
              + "("
              + c.getParameters().stream()
                  .map(p -> typeText(p.getType()) + " " + p.getNameAsString())
                  .reduce((a, b) -> a + ", " + b)
                  .orElse("")
              + ")";
      Node body =
          c instanceof MethodDeclaration md
              ? md.getBody().orElse(null)
              : ((ConstructorDeclaration) c).getBody();
      symbols.add(
          new SymbolDecl(
              id,
              parent,
              ctor ? "CONSTRUCTOR" : "METHOD",
              c.getNameAsString(),
              owner + "#" + c.getNameAsString() + "(" + params + ")",
              signature,
              begin(c),
              end(c),
              modifiers(c.getModifiers()),
              annotations,
              List.copyOf(roles),
              javadoc(c),
              false,
              false,
              returnType,
              paramTypes,
              loc(c),
              body == null ? null : complexity(body)));
      if (c instanceof MethodDeclaration md) {
        if (!PRIMITIVES.contains(baseName(md.getType())))
          typeUses(id, "RETURNS", md.getType(), line(md.getType()));
        if (roles.contains("BEAN"))
          references.add(
              new ReferenceDecl(
                  id, "PROVIDES_BEAN", baseName(md.getType()), null, null, line(md), Map.of()));
        if (routeBase != null
            || annotations.stream()
                .anyMatch(a -> MAPPINGS.containsKey(a.name()) && !a.name().equals("RequestMapping"))
            || annotations.stream().anyMatch(a -> a.name().equals("RequestMapping"))) {
          if (ownerRoles.contains("REST_CONTROLLER") || ownerRoles.contains("CONTROLLER")) {
            methodRoutes(annotations, routeBase == null ? "" : routeBase, id, line(md));
          }
        }
        // @Autowired setter injection
        if (md.isAnnotationPresent("Autowired") || md.isAnnotationPresent("Inject")) {
          for (Parameter p : md.getParameters()) {
            references.add(
                new ReferenceDecl(
                    id,
                    "INJECTS",
                    baseName(p.getType()),
                    p.getNameAsString(),
                    null,
                    line(p),
                    Map.of()));
          }
        }
      }
      if (body != null) {
        Map<String, String> scopeTypes = new LinkedHashMap<>(fieldTypes);
        for (Parameter p : c.getParameters())
          scopeTypes.put(p.getNameAsString(), typeText(p.getType()));
        body.findAll(VariableDeclarator.class)
            .forEach(v -> {
              if (!v.getType().isVarType())
                scopeTypes.put(v.getNameAsString(), typeText(v.getType()));
              else
                scopeTypes.remove(
                    v.getNameAsString()); // `var` receivers stay unresolved (§5.3 rule 5)
            });
        expressions(body, id, scopeTypes);
      }
      return id;
    }

    /** Calls and instantiations inside a body; receiver types from declared variables only. */
    void expressions(Node body, int from, Map<String, String> scopeTypes) {
      for (MethodCallExpr call : body.findAll(MethodCallExpr.class)) {
        Map<String, String> hints = new LinkedHashMap<>();
        String scope = null;
        if (call.getScope().isPresent()) {
          Expression s = call.getScope().get();
          scope = abbreviate(s.toString(), 200);
          if (s instanceof ThisExpr) hints.put("receiver", "this");
          else if (s instanceof SuperExpr) hints.put("receiver", "super");
          else if (s instanceof NameExpr n) {
            String type = scopeTypes.get(n.getNameAsString());
            if (type != null) {
              hints.put("receiver", "variable");
              hints.put("receiverType", stripGenerics(type));
            } else if (Character.isUpperCase(n.getNameAsString().charAt(0))) {
              hints.put("receiver", "type");
              hints.put("receiverType", n.getNameAsString());
            } else {
              hints.put("receiver", "unknown");
            }
          } else if (s instanceof FieldAccessExpr fa && fa.getScope() instanceof ThisExpr) {
            String type = scopeTypes.get(fa.getNameAsString());
            hints.put("receiver", type == null ? "unknown" : "variable");
            if (type != null) hints.put("receiverType", stripGenerics(type));
          } else {
            hints.put("receiver", "expression"); // chained calls etc.: unresolved
          }
        } else {
          hints.put("receiver", "none");
        }
        references.add(
            new ReferenceDecl(
                from,
                "CALLS",
                call.getNameAsString(),
                scope,
                call.getArguments().size(),
                line(call),
                Map.copyOf(hints)));
      }
      for (ObjectCreationExpr n : body.findAll(ObjectCreationExpr.class)) {
        references.add(
            new ReferenceDecl(
                from,
                "INSTANTIATES",
                baseName(n.getType()),
                null,
                n.getArguments().size(),
                line(n),
                Map.of()));
      }
    }

    // ------------------------------------------------------------------ Spring routes

    @Nullable String classRoutePrefix(List<AnnotationDecl> annotations) {
      for (AnnotationDecl a : annotations) {
        if (a.name().equals("RequestMapping")) {
          List<String> paths = paths(a);
          return paths.isEmpty() ? "" : paths.get(0);
        }
      }
      return null;
    }

    void methodRoutes(List<AnnotationDecl> annotations, String base, int handler, int line) {
      for (AnnotationDecl a : annotations) {
        String method = MAPPINGS.get(a.name());
        if (method == null) continue;
        if (a.name().equals("RequestMapping")) {
          Object m = a.values().get("method");
          String text = m instanceof Map<?, ?> expr ? String.valueOf(expr.get("expression")) : null;
          method =
              text == null
                  ? null
                  : text.replaceAll("[\\[\\]{}\\s]", "").replace("RequestMethod.", "");
          if (method != null && method.contains(",")) method = null;
        }
        List<String> paths = paths(a);
        if (paths.isEmpty()) paths = List.of("");
        for (String p : paths) {
          String path =
              p.equals("<dynamic>") || base.equals("<dynamic>") ? "<dynamic>" : joinPath(base, p);
          routes.add(
              new RouteDecl(
                  "SPRING_MVC",
                  method == null || method.isEmpty() ? null : method,
                  path,
                  handler,
                  a.line()));
        }
      }
    }

    static List<String> paths(AnnotationDecl a) {
      Object v = a.values().containsKey("value") ? a.values().get("value") : a.values().get("path");
      if (v == null) return List.of();
      if (v instanceof List<?> list)
        return list.stream().map(o -> o instanceof String s ? s : "<dynamic>").toList();
      return List.of(v instanceof String s ? s : "<dynamic>");
    }

    static String joinPath(String base, String path) {
      String b = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
      String p = path.isEmpty() || path.startsWith("/") ? path : "/" + path;
      String joined = b + p;
      return joined.isEmpty() ? "/" : (joined.startsWith("/") ? joined : "/" + joined);
    }

    // ------------------------------------------------------------------ Lombok

    void lombok(
        TypeDeclaration<?> t,
        int owner,
        String qn,
        List<AnnotationDecl> annotations,
        List<FieldInfo> fields,
        boolean injectable,
        boolean noExplicitConstructors) {
      Map<String, Integer> lombok = new LinkedHashMap<>();
      for (AnnotationDecl a : annotations) lombok.put(a.name(), a.line());
      boolean data = lombok.containsKey("Data") || lombok.containsKey("Value");
      int getterLine =
          lombok.getOrDefault(
              "Getter", lombok.getOrDefault("Data", lombok.getOrDefault("Value", -1)));
      int setterLine = lombok.getOrDefault("Setter", lombok.getOrDefault("Data", -1));
      for (FieldInfo f : fields) {
        if (f.isStatic()) continue;
        String cap = Character.toUpperCase(f.name().charAt(0)) + f.name().substring(1);
        if (getterLine > 0) {
          String getter = (f.type().equals("boolean") ? "is" : "get") + cap;
          synthetic(
              owner,
              "METHOD",
              getter,
              qn + "#" + getter + "()",
              f.type() + " " + getter + "()",
              getterLine,
              f.type(),
              List.of());
        }
        if (setterLine > 0 && !f.isFinal() && !lombok.containsKey("Value")) {
          String setter = "set" + cap;
          synthetic(
              owner,
              "METHOD",
              setter,
              qn + "#" + setter + "(" + f.type() + ")",
              "void " + setter + "(" + f.type() + " " + f.name() + ")",
              setterLine,
              "void",
              List.of(f.type()));
        }
      }
      String ctorAnn =
          lombok.containsKey("AllArgsConstructor")
              ? "AllArgsConstructor"
              : lombok.containsKey("RequiredArgsConstructor")
                  ? "RequiredArgsConstructor"
                  : (data && !lombok.containsKey("NoArgsConstructor") ? "Data" : null);
      if (ctorAnn != null) {
        List<FieldInfo> params =
            fields.stream()
                .filter(f -> !f.isStatic() && (ctorAnn.equals("AllArgsConstructor") || f.isFinal()))
                .toList();
        List<String> types = params.stream().map(FieldInfo::type).toList();
        int cid =
            synthetic(
                owner,
                "CONSTRUCTOR",
                t.getNameAsString(),
                qn + "#" + t.getNameAsString() + "(" + String.join(",", types) + ")",
                t.getNameAsString() + "(" + String.join(", ", types) + ")",
                lombok.get(ctorAnn),
                null,
                types);
        if (injectable && noExplicitConstructors) {
          for (FieldInfo p : params) {
            references.add(
                new ReferenceDecl(
                    cid,
                    "INJECTS",
                    stripGenerics(p.type()),
                    p.name(),
                    null,
                    lombok.get(ctorAnn),
                    Map.of("synthetic", "true")));
          }
        }
      }
      if (lombok.containsKey("Builder")) {
        synthetic(
            owner,
            "METHOD",
            "builder",
            qn + "#builder()",
            "static " + t.getNameAsString() + "Builder builder()",
            lombok.get("Builder"),
            t.getNameAsString() + "Builder",
            List.of());
      }
    }

    int synthetic(
        int owner,
        String kind,
        String name,
        String qn,
        String signature,
        int line,
        @Nullable String type,
        List<String> params) {
      int id = nextId++;
      symbols.add(
          new SymbolDecl(
              id,
              owner,
              kind,
              name,
              qn,
              signature,
              line,
              line,
              List.of("public"),
              List.of(),
              List.of(),
              null,
              false,
              true,
              type,
              params,
              null,
              null));
      return id;
    }

    // ------------------------------------------------------------------ helpers

    void reference(int from, String kind, ClassOrInterfaceType t, int line) {
      Map<String, String> hints = new LinkedHashMap<>();
      t.getTypeArguments()
          .ifPresent(args ->
              hints.put(
                  "typeArgs",
                  String.join(",", args.stream().map(JavaAnalyzer::baseName).toList())));
      t.getScope().ifPresent(s -> hints.put("qualifier", s.asString()));
      references.add(
          new ReferenceDecl(from, kind, t.getNameAsString(), null, null, line, Map.copyOf(hints)));
    }

    /** The type and its type arguments (e.g. List<Pet> → Pet), skipping primitives. */
    void typeUses(int from, String kind, Type type, int line) {
      String base = baseName(type);
      if (!PRIMITIVES.contains(base)) {
        references.add(new ReferenceDecl(from, kind, base, null, null, line, Map.of()));
      }
      if (type instanceof ClassOrInterfaceType c && c.getTypeArguments().isPresent()) {
        for (Type arg : c.getTypeArguments().get()) {
          String a = baseName(arg);
          if (!PRIMITIVES.contains(a) && !a.equals("?")) {
            references.add(
                new ReferenceDecl(from, kind, a, null, null, line, Map.of("typeArgument", "true")));
          }
        }
      }
    }

    List<AnnotationDecl> annotations(Node node) {
      if (!(node instanceof NodeWithAnnotations<?> n)) return List.of();
      List<AnnotationDecl> out = new ArrayList<>();
      for (AnnotationExpr a : n.getAnnotations()) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (a instanceof SingleMemberAnnotationExpr s)
          values.put("value", value(s.getMemberValue()));
        else if (a instanceof NormalAnnotationExpr na) {
          for (MemberValuePair p : na.getPairs())
            values.put(p.getNameAsString(), value(p.getValue()));
        }
        out.add(new AnnotationDecl(a.getName().getIdentifier(), values, line(a)));
      }
      return out;
    }

    /** Literals as Java values; this file's constants resolved; anything else as {expression}. */
    Object value(Expression e) {
      if (e instanceof StringLiteralExpr s) return s.getValue();
      if (e instanceof NameExpr n && constants.containsKey(n.getNameAsString()))
        return constants.get(n.getNameAsString());
      if (e instanceof BooleanLiteralExpr b) return b.getValue();
      if (e instanceof IntegerLiteralExpr i) return i.asNumber();
      if (e instanceof LongLiteralExpr l) return l.asNumber();
      if (e instanceof ArrayInitializerExpr a)
        return a.getValues().stream().map(this::value).toList();
      if (e instanceof BinaryExpr b
          && b.getOperator() == BinaryExpr.Operator.PLUS
          && value(b.getLeft()) instanceof String l
          && value(b.getRight()) instanceof String r) return l + r;
      return Map.of(
          "expression", abbreviate(e.toString(), 200)); // class literals, enums, other constants
    }

    int complexity(Node body) {
      int c = 1;
      c +=
          body.findAll(IfStmt.class).size()
              + body.findAll(ForStmt.class).size()
              + body.findAll(ForEachStmt.class).size()
              + body.findAll(WhileStmt.class).size()
              + body.findAll(DoStmt.class).size()
              + body.findAll(CatchClause.class).size()
              + body.findAll(ConditionalExpr.class).size();
      c +=
          (int)
              body.findAll(SwitchEntry.class).stream()
                  .filter(e -> !e.getLabels().isEmpty())
                  .count();
      c +=
          (int)
              body.findAll(BinaryExpr.class).stream()
                  .filter(b ->
                      b.getOperator() == BinaryExpr.Operator.AND
                          || b.getOperator() == BinaryExpr.Operator.OR)
                  .count();
      return c;
    }

    Integer loc(Node n) {
      int from = begin(n), to = end(n), count = 0;
      for (int i = from; i <= to && i <= lines.length; i++) {
        if (i >= 1 && !lines[i - 1].isBlank()) count++;
      }
      return count;
    }

    static @Nullable String javadoc(Node n) {
      if (n instanceof com.github.javaparser.ast.nodeTypes.NodeWithJavadoc<?> j) {
        return j.getJavadoc()
            .map(d -> abbreviate(d.getDescription().toText().strip(), 4000))
            .filter(s -> !s.isEmpty())
            .orElse(null);
      }
      return null;
    }

    static List<String> modifiers(NodeList<Modifier> mods) {
      return mods.stream().map(m -> m.getKeyword().asString()).toList();
    }

    static int begin(Node n) {
      return n.getBegin().map(p -> p.line).orElse(0);
    }

    static int end(Node n) {
      return n.getEnd().map(p -> p.line).orElse(begin(n));
    }

    static int line(Node n) {
      return begin(n);
    }

    static String join(NodeList<ClassOrInterfaceType> types) {
      return String.join(", ", types.stream().map(Node::toString).toList());
    }
  }

  // ------------------------------------------------------------------ static type helpers

  static String typeText(Type t) {
    return t.asString();
  }

  /**
   * {@code java.util.List<Pet>} → {@code List}; {@code Pet[]} → {@code Pet}; {@code Outer.Inner} →
   * {@code Outer.Inner}.
   */
  static String baseName(Type t) {
    Type type = t;
    while (type.isArrayType()) type = type.asArrayType().getComponentType();
    if (type instanceof ClassOrInterfaceType c) {
      String scope = c.getScope().map(s -> s.asString()).orElse(null);
      // qualified package names (lowercase scope) collapse to the simple name; nested types keep
      // Outer.Inner
      if (scope != null && Character.isUpperCase(scope.charAt(scope.lastIndexOf('.') + 1))) {
        return stripGenerics(scope) + "." + c.getNameAsString();
      }
      return c.getNameAsString();
    }
    return stripGenerics(type.asString());
  }

  /** Element type of a collection field ({@code List<Pet>} → Pet), else the type itself. */
  static String elementType(Type t) {
    if (t instanceof ClassOrInterfaceType c
        && c.getTypeArguments().isPresent()
        && !c.getTypeArguments().get().isEmpty()) {
      NodeList<Type> args = c.getTypeArguments().get();
      return baseName(args.get(args.size() - 1));
    }
    return baseName(t);
  }

  static String stripGenerics(String type) {
    int lt = type.indexOf('<');
    String s = lt < 0 ? type : type.substring(0, lt);
    s = s.replace("[]", "").replace("...", "").strip();
    int dot = s.lastIndexOf('.');
    return dot >= 0 && Character.isLowerCase(s.charAt(0)) ? s.substring(dot + 1) : s;
  }

  static String abbreviate(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max - 3) + "...";
  }
}
