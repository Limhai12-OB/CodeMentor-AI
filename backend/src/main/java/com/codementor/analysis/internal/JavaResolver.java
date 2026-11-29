package com.codementor.analysis.internal;

import com.codementor.analysis.internal.Facts.AnalyzedFile;
import com.codementor.analysis.internal.Facts.EntryPointRow;
import com.codementor.analysis.internal.Facts.FileDependencyRow;
import com.codementor.analysis.internal.Facts.RelationRow;
import com.codementor.analysis.internal.Facts.Resolved;
import com.codementor.analysis.internal.Facts.RouteRow;
import com.codementor.analysis.internal.Facts.SymbolRow;
import com.codementor.codeintel.CodeModel.ImportDecl;
import com.codementor.codeintel.CodeModel.ReferenceDecl;
import com.codementor.codeintel.CodeModel.RouteDecl;
import com.codementor.codeintel.CodeModel.SymbolDecl;
import com.codementor.shared.Ids;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Java cross-file resolution (REPOSITORY_PROCESSING.md §5.1–5.3). Builds the project's type and
 * member tables, resolves imports, type references and calls with a confidence label. Pure and
 * deterministic for a given input order (files sorted by path).
 */
final class JavaResolver {

  private static final Set<String> TYPE_KINDS =
      Set.of("CLASS", "INTERFACE", "ENUM", "RECORD", "ANNOTATION_TYPE");
  private static final Set<String> MEMBER_KINDS = Set.of("METHOD", "CONSTRUCTOR");

  /** A symbol with its file context. */
  private record Sym(UUID id, AnalyzedFile file, SymbolDecl decl, @Nullable Sym parent) {}

  /** Outcome of resolving a name: a project symbol, an external name, or nothing. */
  private record Target(@Nullable Sym symbol, @Nullable String external) {
    static final Target NONE = new Target(null, null);
  }

  private final List<AnalyzedFile> files;
  private final Map<String, Sym> typesByFqn = new HashMap<>();
  private final Map<String, List<Sym>> typesBySimple = new HashMap<>();
  private final Map<String, Set<String>> packagesTypes = new HashMap<>();
  private final Map<UUID, List<Sym>> membersByType = new HashMap<>();
  private final Map<UUID, List<ReferenceDecl>> superRefs = new HashMap<>();
  private final List<Sym> all = new ArrayList<>();
  private final Map<UUID, Sym> byId = new HashMap<>();

  JavaResolver(List<AnalyzedFile> files) {
    this.files = files.stream().sorted(Comparator.comparing(AnalyzedFile::path)).toList();
  }

  Resolved resolve() {
    // 1. symbol table
    Map<AnalyzedFile, Map<Integer, Sym>> local = new LinkedHashMap<>();
    for (AnalyzedFile f : files) {
      Map<Integer, Sym> byLocal = new HashMap<>();
      for (SymbolDecl d : f.analysis().symbols()) {
        Sym parent = d.parentLocalId() == null ? null : byLocal.get(d.parentLocalId());
        Sym s = new Sym(Ids.newId(), f, d, parent);
        byLocal.put(d.localId(), s);
        all.add(s);
        byId.put(s.id(), s);
        if (TYPE_KINDS.contains(d.kind())) {
          typesByFqn.put(d.qualifiedName(), s);
          typesBySimple.computeIfAbsent(d.name(), k -> new ArrayList<>()).add(s);
          packagesTypes.computeIfAbsent(pkg(f), k -> new LinkedHashSet<>()).add(d.qualifiedName());
        } else if (parent != null && TYPE_KINDS.contains(parent.decl().kind())) {
          membersByType.computeIfAbsent(parent.id(), k -> new ArrayList<>()).add(s);
        }
      }
      local.put(f, byLocal);
      for (ReferenceDecl r : f.analysis().references()) {
        if (r.kind().equals("EXTENDS") || r.kind().equals("IMPLEMENTS")) {
          Sym from = byLocal.get(r.fromLocalId());
          if (from != null) superRefs.computeIfAbsent(from.id(), k -> new ArrayList<>()).add(r);
        }
      }
    }

    List<SymbolRow> symbols = new ArrayList<>();
    for (Sym s : all) {
      symbols.add(
          new SymbolRow(
              s.id(), s.file().fileId(), s.parent() == null ? null : s.parent().id(), s.decl()));
    }

    // 2. relations
    List<RelationRow> relations = new ArrayList<>();
    for (AnalyzedFile f : files) {
      Map<Integer, Sym> byLocal = local.get(f);
      for (ReferenceDecl r : f.analysis().references()) {
        Sym from = byLocal.get(r.fromLocalId());
        if (from == null) continue;
        relations.add(r.kind().equals("CALLS") ? call(f, from, r) : typeRelation(f, from, r));
      }
    }

    // 3. file dependencies from imports
    List<FileDependencyRow> deps = new ArrayList<>();
    for (AnalyzedFile f : files) {
      for (ImportDecl i : f.analysis().imports()) {
        deps.addAll(importDependencies(f, i, relations));
      }
    }

    // 4. routes + entry points
    List<RouteRow> routes = new ArrayList<>();
    List<EntryPointRow> entries = new ArrayList<>();
    for (AnalyzedFile f : files) {
      Map<Integer, Sym> byLocal = local.get(f);
      for (RouteDecl r : f.analysis().routes()) {
        Sym handler = r.handlerLocalId() == null ? null : byLocal.get(r.handlerLocalId());
        routes.add(
            new RouteRow(
                r.framework(),
                r.httpMethod(),
                r.path(),
                handler == null ? null : handler.id(),
                f.fileId(),
                r.line()));
      }
      for (Sym s :
          byLocal.values().stream()
              .sorted(Comparator.comparingInt(x -> x.decl().localId()))
              .toList()) {
        if (s.decl().roles().contains("SPRING_BOOT_APP")) {
          entries.add(
              new EntryPointRow(
                  "SPRING_BOOT_APP",
                  f.fileId(),
                  s.id(),
                  Map.of("class", s.decl().qualifiedName())));
        }
        if (s.decl().roles().contains("MAIN_METHOD")) {
          entries.add(
              new EntryPointRow(
                  "MAIN_METHOD", f.fileId(), s.id(), Map.of("method", s.decl().qualifiedName())));
        }
      }
    }
    return new Resolved(symbols, relations, deps, routes, entries);
  }

  // ------------------------------------------------------------------ type references

  private RelationRow typeRelation(AnalyzedFile f, Sym from, ReferenceDecl r) {
    String name =
        r.hints().containsKey("qualifier")
            ? r.hints().get("qualifier") + "." + r.target()
            : r.target();
    Target t = resolveType(f, name);
    if (t.symbol() != null) {
      return relation(from, r.kind(), "EXACT", t.symbol().id(), null, f, r.line(), List.of());
    }
    return relation(
        from,
        r.kind(),
        "UNRESOLVED",
        null,
        t.external() != null ? t.external() : name,
        f,
        r.line(),
        List.of());
  }

  /**
   * Resolves a type name as written in {@code f}: FQN, nested, single import, same package,
   * on-demand.
   */
  private Target resolveType(AnalyzedFile f, String written) {
    String name = written.replaceAll("<.*", "").strip();
    if (typesByFqn.containsKey(name)) return new Target(typesByFqn.get(name), null);
    String head = name.contains(".") ? name.substring(0, name.indexOf('.')) : name;
    String tail = name.contains(".") ? name.substring(name.indexOf('.')) : "";
    // a type nested in the current file's types (Outer.Inner written as Inner inside Outer)
    for (ImportDecl i : f.analysis().imports()) {
      if (i.kind().equals("SINGLE")
          && (i.specifier().endsWith("." + head) || i.specifier().equals(head))) {
        String fqn = i.specifier() + tail;
        Sym s = typesByFqn.get(fqn);
        return s != null ? new Target(s, null) : new Target(null, fqn);
      }
    }
    String samePackage = pkg(f).isEmpty() ? name : pkg(f) + "." + name;
    if (typesByFqn.containsKey(samePackage)) return new Target(typesByFqn.get(samePackage), null);
    // nested types of types declared in this file
    for (SymbolDecl d : f.analysis().symbols()) {
      if (TYPE_KINDS.contains(d.kind()) && typesByFqn.containsKey(d.qualifiedName() + "." + name)) {
        return new Target(typesByFqn.get(d.qualifiedName() + "." + name), null);
      }
    }
    List<Sym> onDemand = new ArrayList<>();
    String externalWildcard = null;
    for (ImportDecl i : f.analysis().imports()) {
      if (i.kind().equals("ON_DEMAND")) {
        Sym s = typesByFqn.get(i.specifier() + "." + name);
        if (s != null) onDemand.add(s);
        else if (!packagesTypes.containsKey(i.specifier()) && externalWildcard == null) {
          externalWildcard = i.specifier(); // the type may come from this external package
        }
      }
    }
    if (onDemand.size() == 1) return new Target(onDemand.getFirst(), null);
    if (onDemand.isEmpty() && externalWildcard != null && !isJavaLang(head)) {
      return new Target(null, externalWildcard + ".*:" + name);
    }
    return new Target(null, isJavaLang(head) ? "java.lang." + name : name);
  }

  // ------------------------------------------------------------------ calls

  private RelationRow call(AnalyzedFile f, Sym from, ReferenceDecl r) {
    String receiver = r.hints().getOrDefault("receiver", "unknown");
    int arity = r.arity() == null ? -1 : r.arity();
    Sym ownerType = enclosingType(from);
    switch (receiver) {
      case "none", "this" -> {
        if (ownerType != null) {
          List<Sym> found = methodsInHierarchy(ownerType, r.target(), arity, new LinkedHashSet<>());
          if (!found.isEmpty()) return byCount(from, f, r, found, "EXACT");
        }
        if (receiver.equals("none")) {
          Optional<Sym> staticImport = staticImport(f, r.target(), arity);
          if (staticImport.isPresent())
            return relation(
                from, "CALLS", "EXACT", staticImport.get().id(), null, f, r.line(), List.of());
        }
        if (receiver.equals("none")) {
          // a statically imported external method: name it by its import
          for (ImportDecl i : f.analysis().imports()) {
            if (i.kind().equals("STATIC") && i.specifier().endsWith("." + r.target())) {
              return unresolved(from, f, r, i.specifier());
            }
          }
        }
        return unresolved(from, f, r, r.target());
      }
      case "super" -> {
        Sym sup = ownerType == null ? null : superclass(ownerType);
        if (sup != null) {
          List<Sym> found = methodsInHierarchy(sup, r.target(), arity, new LinkedHashSet<>());
          if (!found.isEmpty()) return byCount(from, f, r, found, "EXACT");
        }
        return unresolved(from, f, r, "super." + r.target());
      }
      case "variable", "type" -> {
        String typeName = r.hints().get("receiverType");
        Target t = typeName == null ? Target.NONE : resolveType(f, typeName);
        if (t.symbol() != null) {
          List<Sym> found =
              methodsInHierarchy(t.symbol(), r.target(), arity, new LinkedHashSet<>());
          if (!found.isEmpty())
            return byCount(from, f, r, found, receiver.equals("type") ? "EXACT" : "NAME_MATCH");
          return unresolved(from, f, r, t.symbol().decl().qualifiedName() + "#" + r.target());
        }
        String ext = t.external() != null ? t.external() : typeName;
        return unresolved(from, f, r, (ext == null ? "?" : ext) + "#" + r.target());
      }
      default -> {
        return unresolved(from, f, r, (r.scope() == null ? "" : r.scope() + ".") + r.target());
      }
    }
  }

  private RelationRow byCount(
      Sym from, AnalyzedFile f, ReferenceDecl r, List<Sym> found, String confidence) {
    // Prefer the most specific declarations: members of the receiver type over supertypes.
    if (found.size() == 1)
      return relation(
          from, "CALLS", confidence, found.getFirst().id(), null, f, r.line(), List.of());
    List<UUID> candidates = found.stream().limit(10).map(Sym::id).toList();
    return relation(from, "CALLS", "AMBIGUOUS", null, null, f, r.line(), candidates);
  }

  private RelationRow unresolved(Sym from, AnalyzedFile f, ReferenceDecl r, String external) {
    return relation(
        from, "CALLS", "UNRESOLVED", null, abbreviate(external), f, r.line(), List.of());
  }

  /**
   * Methods named {@code name} with compatible arity on the type, else on its project supertypes.
   */
  private List<Sym> methodsInHierarchy(Sym type, String name, int arity, Set<UUID> seen) {
    if (!seen.add(type.id())) return List.of();
    List<Sym> own = new ArrayList<>();
    for (Sym m : membersByType.getOrDefault(type.id(), List.of())) {
      if (m.decl().kind().equals("METHOD")
          && m.decl().name().equals(name)
          && arityMatches(m.decl(), arity)) own.add(m);
    }
    if (!own.isEmpty()) return own;
    List<Sym> inherited = new ArrayList<>();
    for (ReferenceDecl sup : superRefs.getOrDefault(type.id(), List.of())) {
      Target t = resolveType(type.file(), sup.target());
      if (t.symbol() != null) inherited.addAll(methodsInHierarchy(t.symbol(), name, arity, seen));
    }
    return inherited;
  }

  private static boolean arityMatches(SymbolDecl method, int arity) {
    int n = method.paramTypes().size();
    if (arity < 0 || n == arity) return true;
    return n > 0 && method.paramTypes().get(n - 1).endsWith("...") && arity >= n - 1;
  }

  private @Nullable Sym superclass(Sym type) {
    for (ReferenceDecl sup : superRefs.getOrDefault(type.id(), List.of())) {
      if (sup.kind().equals("EXTENDS")) {
        return resolveType(type.file(), sup.target()).symbol();
      }
    }
    return null;
  }

  private Optional<Sym> staticImport(AnalyzedFile f, String method, int arity) {
    for (ImportDecl i : f.analysis().imports()) {
      if (i.kind().equals("STATIC") && i.specifier().endsWith("." + method)) {
        Sym type = typesByFqn.get(i.specifier().substring(0, i.specifier().lastIndexOf('.')));
        if (type != null) {
          List<Sym> found = methodsInHierarchy(type, method, arity, new LinkedHashSet<>());
          if (found.size() == 1) return Optional.of(found.getFirst());
        }
      }
    }
    return Optional.empty();
  }

  private static @Nullable Sym enclosingType(Sym s) {
    Sym p = s;
    while (p != null && !TYPE_KINDS.contains(p.decl().kind())) p = p.parent();
    return p;
  }

  // ------------------------------------------------------------------ imports → file dependencies

  private List<FileDependencyRow> importDependencies(
      AnalyzedFile f, ImportDecl i, List<RelationRow> relations) {
    String kind = i.kind().startsWith("STATIC") ? "STATIC_IMPORT" : "IMPORT";
    List<FileDependencyRow> rows = new ArrayList<>();
    switch (i.kind()) {
      case "SINGLE" -> {
        Sym s = typesByFqn.get(i.specifier());
        rows.add(
            s != null
                ? new FileDependencyRow(
                    f.fileId(), s.file().fileId(), i.specifier(), kind, "RESOLVED", null, i.line())
                : new FileDependencyRow(
                    f.fileId(),
                    null,
                    i.specifier(),
                    kind,
                    "EXTERNAL",
                    packageOf(i.specifier()),
                    i.line()));
      }
      case "STATIC", "STATIC_ON_DEMAND" -> {
        String typeName =
            i.kind().equals("STATIC")
                ? i.specifier().substring(0, Math.max(i.specifier().lastIndexOf('.'), 0))
                : i.specifier();
        Sym s = typesByFqn.get(typeName);
        rows.add(
            s != null
                ? new FileDependencyRow(
                    f.fileId(), s.file().fileId(), i.specifier(), kind, "RESOLVED", null, i.line())
                : new FileDependencyRow(
                    f.fileId(),
                    null,
                    i.specifier(),
                    kind,
                    "EXTERNAL",
                    packageOf(typeName),
                    i.line()));
      }
      default -> { // ON_DEMAND
        Set<String> types = packagesTypes.get(i.specifier());
        if (types == null) {
          rows.add(
              new FileDependencyRow(
                  f.fileId(),
                  null,
                  i.specifier() + ".*",
                  kind,
                  "EXTERNAL",
                  i.specifier(),
                  i.line()));
        } else {
          // one row per project file of that package that this file actually references
          Set<UUID> referencedFiles = new LinkedHashSet<>();
          for (RelationRow r : relations) {
            if (!r.sourceFileId().equals(f.fileId()) || r.toSymbolId() == null) continue;
            Sym target = byId.get(r.toSymbolId());
            Sym type = target == null ? null : enclosingType(target);
            if (type != null && types.contains(type.decl().qualifiedName()))
              referencedFiles.add(type.file().fileId());
          }
          for (UUID to : referencedFiles) {
            rows.add(
                new FileDependencyRow(
                    f.fileId(), to, i.specifier() + ".*", kind, "RESOLVED", null, i.line()));
          }
        }
      }
    }
    return rows;
  }

  // ------------------------------------------------------------------ helpers

  private static RelationRow relation(
      Sym from,
      String kind,
      String confidence,
      @Nullable UUID to,
      @Nullable String external,
      AnalyzedFile f,
      int line,
      List<UUID> candidates) {
    return new RelationRow(
        Ids.newId(),
        from.id(),
        kind,
        confidence,
        to,
        external == null ? null : abbreviate(external),
        f.fileId(),
        line > 0 ? line : null,
        candidates);
  }

  private static String pkg(AnalyzedFile f) {
    return f.analysis().fileFacts().getOrDefault("package", "");
  }

  private static @Nullable String packageOf(String fqn) {
    int dot = fqn.lastIndexOf('.');
    return dot < 0 ? null : fqn.substring(0, dot);
  }

  private static final Set<String> JAVA_LANG =
      Set.of(
          "String",
          "Object",
          "Integer",
          "Long",
          "Double",
          "Float",
          "Boolean",
          "Character",
          "Byte",
          "Short",
          "Math",
          "System",
          "Thread",
          "Runnable",
          "Exception",
          "RuntimeException",
          "IllegalArgumentException",
          "IllegalStateException",
          "Override",
          "Deprecated",
          "FunctionalInterface",
          "SuppressWarnings",
          "Iterable",
          "Comparable",
          "CharSequence",
          "StringBuilder",
          "Number",
          "Void",
          "Class",
          "Enum",
          "Record",
          "Error",
          "NullPointerException",
          "UnsupportedOperationException",
          "Throwable",
          "AutoCloseable",
          "Cloneable");

  private static boolean isJavaLang(String simple) {
    return JAVA_LANG.contains(simple);
  }

  private static String abbreviate(String s) {
    return s.length() <= 300 ? s : s.substring(0, 297) + "...";
  }
}
