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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cross-file resolution for JavaScript / TypeScript (REPOSITORY_PROCESSING.md §5.1, §5.3; P4-31).
 * Import specifiers resolve relative paths (TS extension order, {@code /index.*}, {@code .js} →
 * {@code .ts}), tsconfig/jsconfig {@code baseUrl}/{@code paths} with {@code extends} chains, and
 * workspace packages; everything else is EXTERNAL with its package name. Calls follow the
 * documented rules: import-bound and local names → EXACT, {@code this.x()} and typed fields →
 * NAME_MATCH, any other receiver → UNRESOLVED. No type inference, never a guessed edge.
 */
final class JsResolver {

  static final List<String> EXTENSIONS =
      List.of(".ts", ".tsx", ".d.ts", ".js", ".jsx", ".mjs", ".cjs");
  private static final Set<String> TYPE_KINDS = Set.of("CLASS", "INTERFACE", "ENUM", "TYPE_ALIAS");
  private static final Set<String> NODE_BUILTINS =
      Set.of(
          "assert",
          "buffer",
          "child_process",
          "cluster",
          "crypto",
          "dns",
          "events",
          "fs",
          "fs/promises",
          "http",
          "https",
          "net",
          "os",
          "path",
          "process",
          "querystring",
          "readline",
          "stream",
          "timers",
          "url",
          "util",
          "zlib",
          "worker_threads");

  private record Sym(UUID id, AnalyzedFile file, SymbolDecl decl, @Nullable Sym parent) {}

  /** A resolved specifier: a project file, an external package, or nothing. */
  record Spec(@Nullable String path, @Nullable String externalPackage) {
    static final Spec NONE = new Spec(null, null);
  }

  private record Target(@Nullable Sym symbol, @Nullable String external, String confidence) {}

  /** compilerOptions that matter for resolution, after following {@code extends}. */
  record TsConfig(String dir, @Nullable String baseUrl, Map<String, List<String>> paths) {}

  private static final JsonMapper LENIENT =
      JsonMapper.builder()
          .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS, JsonReadFeature.ALLOW_TRAILING_COMMA)
          .build();

  private final List<AnalyzedFile> files;
  private final Map<String, UUID> fileIds;
  private final Map<String, String> configs;
  private final Map<String, AnalyzedFile> byPath = new HashMap<>();
  private final Map<AnalyzedFile, Map<String, Sym>> topLevel = new HashMap<>();
  private final Map<AnalyzedFile, Sym> moduleSym = new HashMap<>();
  private final Map<UUID, List<Sym>> members = new HashMap<>();
  private final Map<String, TsConfig> configByDir = new HashMap<>();
  private final Map<String, String> workspaces = new TreeMap<>(); // package name → directory

  /**
   * @param files analyzed JS/TS files
   * @param fileIds every inventory file path → id (imports may point at non-analyzed files)
   * @param configs path → text of tsconfig*.json, jsconfig.json, package.json, pnpm-workspace.yaml
   */
  JsResolver(List<AnalyzedFile> files, Map<String, UUID> fileIds, Map<String, String> configs) {
    this.files = files.stream().sorted(Comparator.comparing(AnalyzedFile::path)).toList();
    this.fileIds = fileIds;
    this.configs = configs;
    this.files.forEach(f -> byPath.put(f.path(), f));
    loadWorkspaces();
  }

  Resolved resolve() {
    Map<AnalyzedFile, Map<Integer, Sym>> local = new LinkedHashMap<>();
    List<SymbolRow> symbols = new ArrayList<>();
    for (AnalyzedFile f : files) {
      Map<Integer, Sym> byLocal = new HashMap<>();
      Map<String, Sym> top = new LinkedHashMap<>();
      for (SymbolDecl d : f.analysis().symbols()) {
        Sym parent = d.parentLocalId() == null ? null : byLocal.get(d.parentLocalId());
        Sym s = new Sym(Ids.newId(), f, d, parent);
        byLocal.put(d.localId(), s);
        symbols.add(new SymbolRow(s.id(), f.fileId(), parent == null ? null : parent.id(), d));
        if (d.kind().equals("MODULE") && parent == null) moduleSym.put(f, s);
        else if (parent != null && parent.decl().kind().equals("MODULE"))
          top.putIfAbsent(d.name(), s);
        else if (parent != null)
          members.computeIfAbsent(parent.id(), k -> new ArrayList<>()).add(s);
      }
      local.put(f, byLocal);
      topLevel.put(f, top);
    }

    List<RelationRow> relations = new ArrayList<>();
    for (AnalyzedFile f : files) {
      Map<Integer, Sym> byLocal = local.get(f);
      for (ReferenceDecl r : f.analysis().references()) {
        Sym from = byLocal.get(r.fromLocalId());
        if (from == null) continue;
        Target t = target(f, from, r);
        relations.add(
            new RelationRow(
                Ids.newId(),
                from.id(),
                r.kind(),
                t.confidence(),
                t.symbol() == null ? null : t.symbol().id(),
                t.symbol() == null ? clip(t.external()) : null,
                f.fileId(),
                r.line(),
                List.of()));
      }
    }

    List<FileDependencyRow> deps = new ArrayList<>();
    for (AnalyzedFile f : files) {
      for (ImportDecl i : f.analysis().imports()) {
        Spec s = resolveSpec(f.path(), i.specifier());
        UUID to = s.path() == null ? null : fileIds.get(s.path());
        String resolution =
            to != null ? "RESOLVED" : s.externalPackage() != null ? "EXTERNAL" : "UNRESOLVED";
        deps.add(
            new FileDependencyRow(
                f.fileId(),
                to,
                i.specifier(),
                i.kind(),
                resolution,
                s.externalPackage(),
                i.line()));
      }
    }

    // Express mounts: app.use("/api/todos", todosRouter) where todosRouter is another module's
    // router.
    Map<String, List<String>> mounts = new HashMap<>();
    Set<RouteDecl> consumed =
        java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    for (AnalyzedFile f : files) {
      for (RouteDecl r : f.analysis().routes()) {
        if (!r.framework().equals("EXPRESS") || r.httpMethod() != null || r.handlerName() == null)
          continue;
        Sym target = handlerTarget(f, r.handlerName());
        if (target != null
            && !target.file().equals(f)
            && moduleSym.get(target.file()).decl().roles().contains("EXPRESS_ROUTES")) {
          mounts.computeIfAbsent(target.file().path(), k -> new ArrayList<>()).add(r.path());
          consumed.add(r);
        }
      }
    }
    List<RouteRow> routes = new ArrayList<>();
    List<EntryPointRow> entries = new ArrayList<>();
    for (AnalyzedFile f : files) {
      Map<Integer, Sym> byLocal = local.get(f);
      for (RouteDecl r : f.analysis().routes()) {
        if (consumed.contains(r)) continue;
        Sym h =
            r.handlerLocalId() != null
                ? byLocal.get(r.handlerLocalId())
                : r.handlerName() != null ? handlerTarget(f, r.handlerName()) : null;
        for (String prefix : mounts.getOrDefault(f.path(), List.of(""))) {
          routes.add(
              new RouteRow(
                  r.framework(),
                  r.httpMethod(),
                  joinRoute(prefix, r.path()),
                  h == null ? null : h.id(),
                  f.fileId(),
                  r.line()));
        }
      }
      Map<String, String> facts = f.analysis().fileFacts();
      if (facts.containsKey("entry:server")) {
        entries.add(
            new EntryPointRow(
                "SERVER_BOOTSTRAP",
                f.fileId(),
                null,
                Map.of("line", Integer.parseInt(facts.get("entry:server")))));
      }
      if (facts.containsKey("entry:nest")) {
        entries.add(
            new EntryPointRow(
                "NEST_BOOTSTRAP",
                f.fileId(),
                null,
                Map.of("line", Integer.parseInt(facts.get("entry:nest")))));
      }
      if (facts.containsKey("next:route")) {
        Sym def = exportOf(f, "default", 0);
        entries.add(
            new EntryPointRow(
                "NEXT_ROUTE",
                f.fileId(),
                def == null ? null : def.id(),
                Map.of("route", facts.get("next:route"))));
      }
    }
    entries.addAll(packageEntries());
    return new Resolved(symbols, relations, deps, routes, entries);
  }

  // ------------------------------------------------------------------ references

  private Target target(AnalyzedFile f, Sym from, ReferenceDecl r) {
    String scope = r.scope();
    if (scope == null) {
      Target t = resolveName(f, r.target());
      return t;
    }
    // Namespace import: ns.fn() / <Ns.Comp/>
    String binding = f.analysis().fileFacts().get("binding:" + scope);
    if (binding != null && binding.endsWith("|*")) {
      Spec s = resolveSpec(f.path(), binding.substring(0, binding.lastIndexOf('|')));
      if (s.path() != null && byPath.containsKey(s.path())) {
        Sym sym = exportOf(byPath.get(s.path()), r.target(), 0);
        if (sym != null) return new Target(sym, null, "EXACT");
      }
      return new Target(null, external(s, scope + "." + r.target()), "UNRESOLVED");
    }
    if (scope.equals("this") || scope.equals("super")) {
      Sym cls = enclosingClass(from);
      Sym m = cls == null ? null : memberInHierarchy(cls, r.target(), scope.equals("super"), 0);
      return m != null
          ? new Target(m, null, "NAME_MATCH")
          : new Target(null, scope + "." + r.target(), "UNRESOLVED");
    }
    String receiverType = r.hints().get("receiverType");
    if (receiverType != null) {
      Target type = resolveName(f, receiverType);
      if (type.symbol() != null) {
        Sym m = memberInHierarchy(type.symbol(), r.target(), false, 0);
        if (m != null) return new Target(m, null, "NAME_MATCH");
      }
      return new Target(
          null,
          (type.external() != null ? type.external() : receiverType) + "." + r.target(),
          "UNRESOLVED");
    }
    return new Target(null, scope + "." + r.target(), "UNRESOLVED");
  }

  /**
   * An identifier in file scope: import binding → exported symbol, local top-level symbol, else
   * unresolved.
   */
  private Target resolveName(AnalyzedFile f, String name) {
    String binding = f.analysis().fileFacts().get("binding:" + name);
    if (binding != null) {
      int bar = binding.lastIndexOf('|');
      String spec = binding.substring(0, bar);
      String imported = binding.substring(bar + 1);
      Spec s = resolveSpec(f.path(), spec);
      if (s.path() != null && byPath.containsKey(s.path())) {
        AnalyzedFile target = byPath.get(s.path());
        Sym sym = imported.equals("*") ? moduleSym.get(target) : exportOf(target, imported, 0);
        if (sym != null) return new Target(sym, null, "EXACT");
        return new Target(null, spec + "#" + imported, "UNRESOLVED");
      }
      return new Target(
          null,
          external(s, imported.equals("default") || imported.equals("*") ? name : imported),
          "UNRESOLVED");
    }
    Sym localSym = topLevel.get(f).get(name);
    if (localSym != null) return new Target(localSym, null, "EXACT");
    return new Target(null, name, "UNRESOLVED");
  }

  /** A route handler written as `name` or `obj.name` (CommonJS module object or namespace). */
  private @Nullable Sym handlerTarget(AnalyzedFile f, String written) {
    int dot = written.lastIndexOf('.');
    if (dot < 0) return resolveName(f, written).symbol();
    String obj = written.substring(0, dot);
    String member = written.substring(dot + 1);
    String binding = f.analysis().fileFacts().get("binding:" + obj);
    if (binding == null) return null;
    String imported = binding.substring(binding.lastIndexOf('|') + 1);
    if (!imported.equals("default") && !imported.equals("*")) return null;
    Spec s = resolveSpec(f.path(), binding.substring(0, binding.lastIndexOf('|')));
    return s.path() != null && byPath.containsKey(s.path())
        ? exportOf(byPath.get(s.path()), member, 0)
        : null;
  }

  static String joinRoute(String prefix, String path) {
    if (prefix.isEmpty() || path.equals("<dynamic>")) return path;
    String a = prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix;
    if (path.equals("/") || path.isEmpty()) return a.isEmpty() ? "/" : a;
    return a + (path.startsWith("/") ? path : "/" + path);
  }

  private static String external(Spec s, String name) {
    return s.externalPackage() != null ? s.externalPackage() + "#" + name : name;
  }

  /** The symbol a module exports under {@code name}, following re-exports (depth-limited). */
  private @Nullable Sym exportOf(AnalyzedFile f, String name, int depth) {
    if (depth > 8) return null;
    Map<String, String> facts = f.analysis().fileFacts();
    Map<String, Sym> top = topLevel.get(f);
    String localName = facts.get("export:" + name);
    if (localName != null && top.containsKey(localName)) return top.get(localName);
    if (!name.equals("default")) {
      Sym s = top.get(name);
      if (s != null && s.decl().exported()) return s;
    }
    String re = facts.get("reexport:" + name);
    if (re != null) {
      int bar = re.lastIndexOf('|');
      Spec s = resolveSpec(f.path(), re.substring(0, bar));
      if (s.path() != null && byPath.containsKey(s.path())) {
        String imported = re.substring(bar + 1);
        AnalyzedFile target = byPath.get(s.path());
        return imported.equals("*") ? moduleSym.get(target) : exportOf(target, imported, depth + 1);
      }
    }
    if (!name.equals("default")) {
      for (int k = 0; facts.containsKey("reexportall:" + k); k++) {
        Spec s = resolveSpec(f.path(), facts.get("reexportall:" + k));
        if (s.path() != null && byPath.containsKey(s.path())) {
          Sym found = exportOf(byPath.get(s.path()), name, depth + 1);
          if (found != null) return found;
        }
      }
    }
    return null;
  }

  private @Nullable Sym enclosingClass(Sym s) {
    for (Sym p = s; p != null; p = p.parent()) if (p.decl().kind().equals("CLASS")) return p;
    return null;
  }

  /** A member of the class or its project superclasses (EXTENDS resolved through imports). */
  private @Nullable Sym memberInHierarchy(Sym cls, String name, boolean skipSelf, int depth) {
    if (depth > 8) return null;
    if (!skipSelf) {
      for (Sym m : members.getOrDefault(cls.id(), List.of()))
        if (m.decl().name().equals(name)) return m;
    }
    for (ReferenceDecl r : cls.file().analysis().references()) {
      if (!r.kind().equals("EXTENDS") || r.fromLocalId() != cls.decl().localId()) continue;
      Target sup = resolveName(cls.file(), r.scope() == null ? r.target() : r.scope());
      if (sup.symbol() != null && sup.symbol().decl().kind().equals("CLASS")) {
        Sym found = memberInHierarchy(sup.symbol(), name, false, depth + 1);
        if (found != null) return found;
      }
    }
    return null;
  }

  // ------------------------------------------------------------------ specifiers

  Spec resolveSpec(String fromPath, String spec) {
    String dir = parent(fromPath);
    if (spec.startsWith("./") || spec.startsWith("../") || spec.equals(".") || spec.equals("..")) {
      String found = file(normalize(dir + "/" + spec));
      return found != null ? new Spec(found, null) : Spec.NONE;
    }
    if (spec.startsWith("node:") || NODE_BUILTINS.contains(spec))
      return new Spec(null, spec.startsWith("node:") ? spec : "node:" + spec);
    TsConfig cfg = configFor(dir);
    if (cfg != null) {
      for (Map.Entry<String, List<String>> e : cfg.paths().entrySet()) {
        String pattern = e.getKey();
        String captured = match(pattern, spec);
        if (captured == null) continue;
        for (String sub : e.getValue()) { // already project-relative (see loadConfig)
          String found = file(normalize(sub.replace("*", captured)));
          if (found != null) return new Spec(found, null);
        }
      }
      if (cfg.baseUrl() != null) {
        String found = file(normalize(cfg.baseUrl() + "/" + spec));
        if (found != null) return new Spec(found, null);
      }
    }
    String pkg = packageName(spec);
    String wsDir = workspaces.get(pkg);
    if (wsDir != null) {
      String rest = spec.length() > pkg.length() ? spec.substring(pkg.length() + 1) : "";
      String found = rest.isEmpty() ? packageEntry(wsDir) : file(normalize(wsDir + "/" + rest));
      if (found == null && !rest.isEmpty()) found = file(normalize(wsDir + "/src/" + rest));
      return found != null ? new Spec(found, null) : Spec.NONE;
    }
    return new Spec(null, pkg);
  }

  /** A path as given, with JS/TS extensions, or as a directory with an index file. */
  private @Nullable String file(String p) {
    if (fileIds.containsKey(p) && !isDir(p)) return p;
    List<String> stems = new ArrayList<>(List.of(p));
    for (String js : List.of(".js", ".jsx", ".mjs", ".cjs")) {
      if (p.endsWith(js))
        stems.add(p.substring(0, p.length() - js.length())); // TS ESM: "./x.js" → x.ts
    }
    for (String stem : stems) {
      for (String ext : EXTENSIONS) if (fileIds.containsKey(stem + ext)) return stem + ext;
    }
    for (String ext : EXTENSIONS)
      if (fileIds.containsKey(p + "/index" + ext)) return p + "/index" + ext;
    return null;
  }

  private boolean isDir(String p) {
    return fileIds.keySet().stream().anyMatch(k -> k.startsWith(p + "/"));
  }

  static @Nullable String match(String pattern, String spec) {
    int star = pattern.indexOf('*');
    if (star < 0) return pattern.equals(spec) ? "" : null;
    String prefix = pattern.substring(0, star);
    String suffix = pattern.substring(star + 1);
    if (spec.startsWith(prefix)
        && spec.endsWith(suffix)
        && spec.length() >= prefix.length() + suffix.length()) {
      return spec.substring(prefix.length(), spec.length() - suffix.length());
    }
    return null;
  }

  static String packageName(String spec) {
    String[] parts = spec.split("/");
    return spec.startsWith("@") && parts.length > 1 ? parts[0] + "/" + parts[1] : parts[0];
  }

  static String normalize(String path) {
    List<String> out = new ArrayList<>();
    for (String seg : path.split("/")) {
      if (seg.isEmpty() || seg.equals(".")) continue;
      if (seg.equals("..")) {
        if (!out.isEmpty()) out.removeLast();
      } else {
        out.add(seg);
      }
    }
    return String.join("/", out);
  }

  static String parent(String path) {
    int slash = path.lastIndexOf('/');
    return slash < 0 ? "" : path.substring(0, slash);
  }

  // ------------------------------------------------------------------ tsconfig / jsconfig

  /** The nearest tsconfig.json / jsconfig.json at or above {@code dir}. */
  @Nullable TsConfig configFor(String dir) {
    for (String d = dir; ; d = parent(d)) {
      if (configByDir.containsKey(d)) return configByDir.get(d);
      for (String name : List.of("tsconfig.json", "jsconfig.json")) {
        String path = d.isEmpty() ? name : d + "/" + name;
        if (configs.containsKey(path)) {
          TsConfig c = loadConfig(path, 0);
          configByDir.put(d, c);
          return c;
        }
      }
      if (d.isEmpty()) return null;
    }
  }

  private TsConfig loadConfig(String path, int depth) {
    String dir = parent(path);
    String baseUrl = null;
    Map<String, List<String>> paths = new LinkedHashMap<>();
    try {
      JsonNode root = LENIENT.readTree(configs.get(path));
      String ext = root.path("extends").isString() ? root.path("extends").asString() : null;
      if (ext != null
          && depth < 5
          && (ext.startsWith("./") || ext.startsWith("../"))) { // only extends within the project
        String parentPath = normalize(dir + "/" + ext);
        if (!parentPath.endsWith(".json")) parentPath += ".json";
        if (configs.containsKey(parentPath)) {
          TsConfig inherited = loadConfig(parentPath, depth + 1);
          baseUrl = inherited.baseUrl();
          paths.putAll(inherited.paths());
        }
      }
      JsonNode opts = root.path("compilerOptions");
      if (opts.path("baseUrl").isString())
        baseUrl = normalize(dir + "/" + opts.path("baseUrl").asString());
      if (opts.path("paths").isObject()) {
        paths.clear();
        // paths are relative to baseUrl, or to this config's directory when there is none (TS
        // 4.1+).
        String pathsBase = baseUrl != null ? baseUrl : dir;
        for (var e : opts.path("paths").properties()) {
          List<String> subs = new ArrayList<>();
          e.getValue().forEach(v -> subs.add(normalize(pathsBase + "/" + v.asString())));
          paths.put(e.getKey(), subs);
        }
      }
    } catch (RuntimeException e) {
      // Invalid config: resolve without it (the file is still listed and searchable).
    }
    return new TsConfig(dir, baseUrl, paths);
  }

  // ------------------------------------------------------------------ workspaces + package.json

  private void loadWorkspaces() {
    List<String> globs = new ArrayList<>();
    for (Map.Entry<String, String> e : configs.entrySet()) {
      String root = parent(e.getKey());
      if (e.getKey().endsWith("package.json")) {
        try {
          JsonNode pkg = LENIENT.readTree(e.getValue());
          JsonNode ws =
              pkg.path("workspaces").isArray()
                  ? pkg.path("workspaces")
                  : pkg.path("workspaces").path("packages");
          ws.forEach(g -> globs.add(prefix(root) + g.asString()));
        } catch (RuntimeException ignored) {
          // not valid JSON: no workspaces from this file
        }
      } else if (e.getKey().endsWith("pnpm-workspace.yaml")) {
        for (String line : e.getValue().split("\\R")) {
          String t = line.strip();
          if (t.startsWith("- "))
            globs.add(prefix(root) + t.substring(2).strip().replaceAll("^['\"]|['\"]$", ""));
        }
      }
    }
    if (globs.isEmpty()) return;
    for (Map.Entry<String, String> e : configs.entrySet()) {
      if (!e.getKey().endsWith("package.json")) continue;
      String dir = parent(e.getKey());
      if (globs.stream().noneMatch(g -> globMatches(g, dir))) continue;
      try {
        JsonNode pkg = LENIENT.readTree(e.getValue());
        if (pkg.path("name").isString()) workspaces.put(pkg.path("name").asString(), dir);
      } catch (RuntimeException ignored) {
        // skip invalid package.json
      }
    }
  }

  private static String prefix(String root) {
    return root.isEmpty() ? "" : root + "/";
  }

  static boolean globMatches(String glob, String dir) {
    String g = normalize(glob.replaceAll("^!", ""));
    if (g.endsWith("/**")) return dir.startsWith(g.substring(0, g.length() - 3) + "/");
    if (g.endsWith("/*")) return parent(dir).equals(g.substring(0, g.length() - 2));
    return dir.equals(g);
  }

  /** main/module/types/source of a workspace package, else index or src/index. */
  private @Nullable String packageEntry(String dir) {
    String pj = configs.get(dir + "/package.json");
    if (pj != null) {
      try {
        JsonNode pkg = LENIENT.readTree(pj);
        for (String field : List.of("source", "types", "module", "main")) {
          if (pkg.path(field).isString()) {
            String found = file(normalize(dir + "/" + pkg.path(field).asString()));
            if (found != null) return found;
          }
        }
      } catch (RuntimeException ignored) {
        // fall through to index files
      }
    }
    String found = file(dir + "/index");
    return found != null ? found : file(dir + "/src/index");
  }

  /** package.json main/bin and start/dev/serve scripts (as data, never run) → entry points. */
  private List<EntryPointRow> packageEntries() {
    List<EntryPointRow> out = new ArrayList<>();
    for (String path : new TreeMap<>(configs).keySet()) {
      if (!path.endsWith("package.json") || !fileIds.containsKey(path)) continue;
      String dir = parent(path);
      try {
        JsonNode pkg = LENIENT.readTree(configs.get(path));
        if (pkg.path("main").isString()) {
          String main = file(normalize(dir + "/" + pkg.path("main").asString()));
          out.add(
              new EntryPointRow(
                  "PACKAGE_JSON_MAIN",
                  main != null ? fileIds.get(main) : fileIds.get(path),
                  null,
                  Map.of("main", pkg.path("main").asString())));
        }
        JsonNode bin = pkg.path("bin");
        Map<String, String> bins = new TreeMap<>();
        if (bin.isString()) bins.put(pkg.path("name").asString("bin"), bin.asString());
        else if (bin.isObject())
          bin.properties().forEach(e -> bins.put(e.getKey(), e.getValue().asString()));
        bins.forEach((name, target) -> {
          String f = file(normalize(dir + "/" + target));
          out.add(
              new EntryPointRow(
                  "PACKAGE_JSON_BIN",
                  f != null ? fileIds.get(f) : fileIds.get(path),
                  null,
                  new TreeMap<>(Map.of("name", name, "path", target))));
        });
        for (String script : List.of("start", "dev", "serve")) {
          if (pkg.path("scripts").path(script).isString()) {
            out.add(
                new EntryPointRow(
                    "PACKAGE_JSON_SCRIPT",
                    fileIds.get(path),
                    null,
                    new TreeMap<>(
                        Map.of(
                            "name",
                            script,
                            "command",
                            clip(pkg.path("scripts").path(script).asString())))));
          }
        }
      } catch (RuntimeException ignored) {
        // invalid package.json: no entry points from it
      }
    }
    return out;
  }

  private static @Nullable String clip(@Nullable String s) {
    if (s == null) return null;
    return s.length() <= 300 ? s : s.substring(0, 297) + "...";
  }
}
