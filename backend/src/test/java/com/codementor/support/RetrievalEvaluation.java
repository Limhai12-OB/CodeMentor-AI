package com.codementor.support;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Retrieval metrics over a YAML query set (AI_EVALUATION.md §4, TESTING_STRATEGY.md §8): recall@5,
 * recall@10 and MRR, file-level relevance, per mode and per query type.
 */
public final class RetrievalEvaluation {

  /** One query with its relevant file paths (absolute within the project). */
  public record Query(String id, String type, String query, List<String> relevant) {}

  /** Metrics of one mode, overall and per query type. */
  public record Metrics(
      double recallAt5,
      double recallAt10,
      double mrr,
      Map<String, double[]> byType,
      List<String> misses) {}

  /** A search function: query → result file paths in ranked order (duplicates allowed). */
  @FunctionalInterface
  public interface Search {
    List<String> run(String query) throws Exception;
  }

  private RetrievalEvaluation() {}

  @SuppressWarnings("unchecked")
  public static List<Query> load(String resource, String projectBase) throws IOException {
    try (InputStream in = RetrievalEvaluation.class.getResourceAsStream(resource)) {
      if (in == null) throw new IOException("missing " + resource);
      Map<String, Object> doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
      String fixture = (String) doc.get("fixture");
      List<Query> out = new ArrayList<>();
      for (Map<String, Object> q : (List<Map<String, Object>>) doc.get("queries")) {
        List<String> relevant = new ArrayList<>();
        for (String r : (List<String>) q.get("relevant")) {
          relevant.add(r.startsWith(fixture + "/") ? r : projectBase + r);
        }
        out.add(
            new Query(
                (String) q.get("id"), (String) q.get("type"), (String) q.get("query"), relevant));
      }
      return out;
    }
  }

  public static Metrics evaluate(List<Query> queries, Search search) throws Exception {
    double r5 = 0;
    double r10 = 0;
    double mrr = 0;
    Map<String, double[]> byType = new LinkedHashMap<>(); // type → {r5, r10, mrr, count}
    List<String> misses = new ArrayList<>();
    for (Query q : queries) {
      List<String> files = new ArrayList<>(new LinkedHashSet<>(search.run(q.query())));
      double qr5 = recall(files, q.relevant(), 5);
      double qr10 = recall(files, q.relevant(), 10);
      double rr = 0;
      for (int i = 0; i < files.size(); i++) {
        if (q.relevant().contains(files.get(i))) {
          rr = 1.0 / (i + 1);
          break;
        }
      }
      r5 += qr5;
      r10 += qr10;
      mrr += rr;
      double[] t = byType.computeIfAbsent(q.type(), k -> new double[4]);
      t[0] += qr5;
      t[1] += qr10;
      t[2] += rr;
      t[3]++;
      if (qr10 < 1.0) {
        misses.add(
            q.id()
                + " \""
                + q.query()
                + "\" recall@10="
                + fmt(qr10)
                + " top="
                + files.stream().limit(3).map(RetrievalEvaluation::shortPath).toList());
      }
    }
    int n = queries.size();
    byType
        .values()
        .forEach(t -> {
          t[0] /= t[3];
          t[1] /= t[3];
          t[2] /= t[3];
        });
    return new Metrics(r5 / n, r10 / n, mrr / n, byType, misses);
  }

  static double recall(List<String> files, List<String> relevant, int k) {
    Set<String> top = new LinkedHashSet<>(files.subList(0, Math.min(k, files.size())));
    long hit = relevant.stream().filter(top::contains).count();
    return (double) hit / relevant.size();
  }

  public static String report(String title, Map<String, Metrics> byMode) {
    StringBuilder b =
        new StringBuilder("## ")
            .append(title)
            .append("\n\n| Mode | recall@5 | recall@10 | MRR |\n|---|---|---|---|\n");
    byMode.forEach((mode, m) ->
        b.append("| ")
            .append(mode)
            .append(" | ")
            .append(fmt(m.recallAt5()))
            .append(" | ")
            .append(fmt(m.recallAt10()))
            .append(" | ")
            .append(fmt(m.mrr()))
            .append(" |\n"));
    b.append(
        "\n| Mode | Query type | recall@5 | recall@10 | MRR | n |\n|---|---|---|---|---|---|\n");
    byMode.forEach((mode, m) ->
        m.byType()
            .forEach((type, t) ->
                b.append("| ")
                    .append(mode)
                    .append(" | ")
                    .append(type)
                    .append(" | ")
                    .append(fmt(t[0]))
                    .append(" | ")
                    .append(fmt(t[1]))
                    .append(" | ")
                    .append(fmt(t[2]))
                    .append(" | ")
                    .append((int) t[3])
                    .append(" |\n")));
    byMode.forEach((mode, m) -> {
      if (!m.misses().isEmpty()) {
        b.append("\n**").append(mode).append(" — queries below full recall@10:**\n");
        m.misses().forEach(x -> b.append("- ").append(x).append('\n'));
      }
    });
    return b.toString();
  }

  public static void write(Path file, String content) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }

  static String fmt(double v) {
    return String.format(Locale.ROOT, "%.3f", v);
  }

  private static String shortPath(String p) {
    return p.substring(p.lastIndexOf('/') + 1);
  }
}
