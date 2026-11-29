package com.codementor.analysis.internal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Module graph, layers and metrics (REPOSITORY_PROCESSING.md §5.4, FR-030, FR-044). Java packages
 * are collapsed to {@code depth} segments below the project's common root package; edges aggregate
 * resolved cross-module references; centrality is PageRank-style (20 iterations, damping 0.85).
 * Layers are heuristics from symbol roles and package names, labelled "detected" in the UI.
 */
final class ModuleGraph {

  /**
   * @param moduleKey a precomputed module (JS/TS directories); null for Java, where the package is
   *     collapsed below the common root
   */
  record FileInfo(
      UUID fileId,
      String pkg,
      int loc,
      List<String> roles,
      boolean test,
      @Nullable String moduleKey) {
    FileInfo(UUID fileId, String pkg, int loc, List<String> roles, boolean test) {
      this(fileId, pkg, loc, roles, test, null);
    }
  }

  record Node(
      String key,
      String label,
      String layer,
      int fileCount,
      int loc,
      int fanIn,
      int fanOut,
      double centrality,
      List<UUID> fileIds) {}

  record Edge(String from, String to, int weight) {}

  record Graph(List<Node> nodes, List<Edge> edges, Map<UUID, String> moduleOfFile) {}

  static final int DEFAULT_DEPTH = 3;

  private static final List<String> LAYER_PRIORITY =
      List.of(
          "CONTROLLER",
          "PAGE",
          "API",
          "SERVICE",
          "REPOSITORY",
          "ENTITY",
          "COMPONENT",
          "HOOK",
          "LIB",
          "CONFIG");

  private static final Map<String, String> ROLE_LAYER =
      Map.ofEntries(
          Map.entry("REST_CONTROLLER", "CONTROLLER"),
          Map.entry("CONTROLLER", "CONTROLLER"),
          Map.entry("CONTROLLER_ADVICE", "CONTROLLER"),
          Map.entry("SPRING_SERVICE", "SERVICE"),
          Map.entry("SPRING_REPOSITORY", "REPOSITORY"),
          Map.entry("SPRING_DATA_REPOSITORY", "REPOSITORY"),
          Map.entry("ENTITY", "ENTITY"),
          Map.entry("EMBEDDABLE", "ENTITY"),
          Map.entry("SPRING_CONFIGURATION", "CONFIG"),
          Map.entry("SPRING_BOOT_APP", "CONFIG"),
          Map.entry("NEST_CONTROLLER", "CONTROLLER"),
          Map.entry("EXPRESS_ROUTES", "CONTROLLER"),
          Map.entry("NEST_SERVICE", "SERVICE"),
          Map.entry("NEST_MODULE", "CONFIG"),
          Map.entry("SERVER_BOOTSTRAP", "CONFIG"),
          Map.entry("NEST_BOOTSTRAP", "CONFIG"),
          Map.entry("NEXT_PAGE", "PAGE"),
          Map.entry("NEXT_LAYOUT", "PAGE"),
          Map.entry("NEXT_ROUTE_HANDLER", "API"),
          Map.entry("REACT_COMPONENT", "COMPONENT"),
          Map.entry("HOOK", "HOOK"));

  private static final Map<String, String> NAME_LAYER =
      Map.ofEntries(
          Map.entry("controller", "CONTROLLER"),
          Map.entry("controllers", "CONTROLLER"),
          Map.entry("web", "CONTROLLER"),
          Map.entry("rest", "CONTROLLER"),
          Map.entry("api", "API"),
          Map.entry("service", "SERVICE"),
          Map.entry("services", "SERVICE"),
          Map.entry("repository", "REPOSITORY"),
          Map.entry("repositories", "REPOSITORY"),
          Map.entry("repo", "REPOSITORY"),
          Map.entry("dao", "REPOSITORY"),
          Map.entry("model", "ENTITY"),
          Map.entry("entity", "ENTITY"),
          Map.entry("entities", "ENTITY"),
          Map.entry("domain", "ENTITY"),
          Map.entry("config", "CONFIG"),
          Map.entry("configuration", "CONFIG"),
          Map.entry("components", "COMPONENT"),
          Map.entry("component", "COMPONENT"),
          Map.entry("hooks", "HOOK"),
          Map.entry("pages", "PAGE"),
          Map.entry("app", "PAGE"),
          Map.entry("lib", "LIB"),
          Map.entry("utils", "LIB"),
          Map.entry("routes", "CONTROLLER"),
          Map.entry("models", "ENTITY"));

  private ModuleGraph() {}

  /** Layer of one file from its symbols' roles (null if none apply). */
  static @Nullable String fileLayer(Collection<String> roles) {
    for (String layer :
        List.of(
            "CONTROLLER",
            "PAGE",
            "API",
            "SERVICE",
            "REPOSITORY",
            "ENTITY",
            "COMPONENT",
            "HOOK",
            "CONFIG")) {
      for (String r : roles) {
        if (layer.equals(ROLE_LAYER.get(r))) return layer;
      }
    }
    return null;
  }

  /**
   * @param refs cross-file references as (fromFileId, toFileId) pairs, one per resolved relation
   */
  static Graph build(List<FileInfo> files, List<UUID[]> refs, int depth) {
    List<FileInfo> main = files.stream().filter(f -> !f.test()).toList();
    String root =
        commonRoot(
            main.stream()
                .filter(f -> f.moduleKey() == null)
                .map(FileInfo::pkg)
                .filter(p -> !p.isEmpty())
                .toList());
    String pathRoot =
        commonPathPrefix(
            main.stream().map(FileInfo::moduleKey).filter(java.util.Objects::nonNull).toList());
    Map<String, List<FileInfo>> byModule = new TreeMap<>();
    Map<UUID, String> moduleOfFile = new LinkedHashMap<>();
    for (FileInfo f : main) {
      String key = f.moduleKey() != null ? f.moduleKey() : moduleKey(f.pkg(), root, depth);
      byModule.computeIfAbsent(key, k -> new ArrayList<>()).add(f);
      moduleOfFile.put(f.fileId(), key);
    }
    Map<String, Map<String, Integer>> weights = new TreeMap<>();
    for (UUID[] r : refs) {
      String a = moduleOfFile.get(r[0]);
      String b = moduleOfFile.get(r[1]);
      if (a == null || b == null || a.equals(b)) continue;
      weights.computeIfAbsent(a, k -> new TreeMap<>()).merge(b, 1, Integer::sum);
    }
    List<Edge> edges = new ArrayList<>();
    weights.forEach((a, targets) -> targets.forEach((b, w) -> edges.add(new Edge(a, b, w))));
    Map<String, Double> rank = pageRank(byModule.keySet(), edges);
    List<Node> nodes = new ArrayList<>();
    for (Map.Entry<String, List<FileInfo>> e : byModule.entrySet()) {
      String key = e.getKey();
      int fanOut = (int) edges.stream().filter(x -> x.from().equals(key)).count();
      int fanIn = (int) edges.stream().filter(x -> x.to().equals(key)).count();
      nodes.add(
          new Node(
              key,
              key.contains("/") || key.equals("(root)")
                  ? pathLabel(key, pathRoot)
                  : label(key, root),
              layer(key, e.getValue()),
              e.getValue().size(),
              e.getValue().stream().mapToInt(FileInfo::loc).sum(),
              fanIn,
              fanOut,
              Math.round(rank.getOrDefault(key, 0.0) * 10000) / 10000.0,
              e.getValue().stream().map(FileInfo::fileId).toList()));
    }
    return new Graph(nodes, edges, moduleOfFile);
  }

  /** Common leading directories of path keys (labels drop them: "blog/src/lib" → "src/lib"). */
  static String commonPathPrefix(List<String> keys) {
    if (keys.isEmpty()) return "";
    String[] first = keys.getFirst().split("/");
    int common = first.length;
    for (String k : keys) {
      String[] parts = k.split("/");
      int i = 0;
      while (i < common && i < parts.length && parts[i].equals(first[i])) i++;
      common = i;
    }
    if (keys.size() == 1) common = Math.max(0, first.length - 1);
    return String.join("/", java.util.Arrays.copyOf(first, common));
  }

  private static String pathLabel(String key, String prefix) {
    if (key.equals(prefix)) return key.substring(key.lastIndexOf('/') + 1);
    if (prefix.isEmpty() || !key.startsWith(prefix + "/")) return key;
    return key.substring(prefix.length() + 1);
  }

  static String commonRoot(List<String> packages) {
    if (packages.isEmpty()) return "";
    String[] first = packages.getFirst().split("\\.");
    int common = first.length;
    for (String p : packages) {
      String[] parts = p.split("\\.");
      int i = 0;
      while (i < common && i < parts.length && parts[i].equals(first[i])) i++;
      common = i;
    }
    return String.join(".", java.util.Arrays.copyOf(first, common));
  }

  static String moduleKey(String pkg, String root, int depth) {
    if (pkg.isEmpty()) return "(default package)";
    if (root.isEmpty() || !pkg.startsWith(root)) {
      String[] parts = pkg.split("\\.");
      return String.join(".", java.util.Arrays.copyOf(parts, Math.min(parts.length, depth)));
    }
    String rest = pkg.length() > root.length() ? pkg.substring(root.length() + 1) : "";
    if (rest.isEmpty()) return root;
    String[] parts = rest.split("\\.");
    return root
        + "."
        + String.join(".", java.util.Arrays.copyOf(parts, Math.min(parts.length, depth)));
  }

  private static String label(String key, String root) {
    if (key.equals(root) || root.isEmpty() || !key.startsWith(root + ".")) {
      return key.contains(".") ? key.substring(key.lastIndexOf('.') + 1) : key;
    }
    return key.substring(root.length() + 1);
  }

  /** Majority layer of the files' roles; otherwise from the package name; else OTHER. */
  private static String layer(String key, List<FileInfo> files) {
    Map<String, Integer> votes = new HashMap<>();
    for (FileInfo f : files) {
      String l = fileLayer(f.roles());
      if (l != null) votes.merge(l, 1, Integer::sum);
    }
    if (!votes.isEmpty()) {
      return votes.entrySet().stream()
          .sorted(
              Map.Entry.<String, Integer>comparingByValue()
                  .reversed()
                  // ties go to the more central layer (a feature folder with a controller, a
                  // service
                  // and a module file is a controller module), not alphabetical order
                  .thenComparing(e -> LAYER_PRIORITY.indexOf(e.getKey())))
          .findFirst()
          .get()
          .getKey();
    }
    String last =
        key.substring(Math.max(key.lastIndexOf('.'), key.lastIndexOf('/')) + 1)
            .toLowerCase(Locale.ROOT);
    return NAME_LAYER.getOrDefault(last, "OTHER");
  }

  private static Map<String, Double> pageRank(Set<String> nodes, List<Edge> edges) {
    int n = nodes.size();
    Map<String, Double> rank = new HashMap<>();
    if (n == 0) return rank;
    nodes.forEach(k -> rank.put(k, 1.0 / n));
    Map<String, Integer> outWeight = new HashMap<>();
    edges.forEach(e -> outWeight.merge(e.from(), e.weight(), Integer::sum));
    for (int iter = 0; iter < 20; iter++) {
      Map<String, Double> next = new HashMap<>();
      double dangling =
          nodes.stream().filter(k -> !outWeight.containsKey(k)).mapToDouble(rank::get).sum();
      for (String k : nodes) next.put(k, (1 - 0.85) / n + 0.85 * dangling / n);
      for (Edge e : edges) {
        next.merge(
            e.to(), 0.85 * rank.get(e.from()) * e.weight() / outWeight.get(e.from()), Double::sum);
      }
      rank.clear();
      rank.putAll(next);
    }
    return rank;
  }
}
