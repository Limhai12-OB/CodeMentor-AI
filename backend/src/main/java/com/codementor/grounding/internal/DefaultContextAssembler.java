package com.codementor.grounding.internal;

import com.codementor.grounding.ContextAssembler;
import com.codementor.grounding.EvidenceBlock;
import com.codementor.grounding.PromptText;
import com.codementor.grounding.TokenBudget;
import com.codementor.security.MaskedRange;
import com.codementor.security.SecretScanner;
import com.codementor.workspace.PathGuard;
import com.codementor.workspace.TextFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@Service
class DefaultContextAssembler implements ContextAssembler {

  private static final TypeReference<List<MaskedRange>> RANGES = new TypeReference<>() {};

  private final JdbcClient jdbc;
  private final PathGuard guard;
  private final JsonMapper json;

  DefaultContextAssembler(JdbcClient jdbc, PathGuard guard, JsonMapper json) {
    this.jdbc = jdbc;
    this.guard = guard;
    this.json = json;
  }

  private record FileRow(
      String path,
      @Nullable String encoding,
      List<MaskedRange> masked,
      boolean sensitive,
      boolean ignored,
      boolean binary) {}

  @Override
  public @Nullable EvidenceBlock evidence(
      UUID projectId,
      UUID fileId,
      int start,
      int end,
      String id,
      String kind,
      @Nullable String symbol,
      String retrievedVia) {
    MaskedFile mf = masked(projectId, fileId);
    if (mf == null) return null;
    FileRow f = mf.row();
    String text = mf.text();
    String[] lines = text.split("\\R", -1);
    int last = lines.length;
    while (last > 1 && lines[last - 1].isEmpty()) last--;
    int from = Math.max(1, Math.min(start, last));
    int to = Math.max(from, Math.min(end, last));
    int width = String.valueOf(to).length();
    StringBuilder b = new StringBuilder();
    for (int l = from; l <= to; l++) {
      if (l > from) b.append('\n');
      b.append(String.format("%" + width + "d | ", l)).append(PromptText.escape(lines[l - 1]));
    }
    String body = b.toString();
    return new EvidenceBlock(
        id,
        fileId,
        f.path(),
        from,
        to,
        kind,
        symbol,
        retrievedVia,
        body,
        TokenBudget.code(body) + 20);
  }

  private record MaskedFile(FileRow row, String text) {}

  /**
   * Reads a project file with its secrets masked; null if unreadable; throws for sensitive files.
   */
  private @Nullable MaskedFile masked(UUID projectId, UUID fileId) {
    FileRow f =
        jdbc.sql(
                """
                SELECT path, encoding, masked_ranges::text AS masked, sensitive_reason IS NOT NULL AS sensitive,
                       ignore_reason IS NOT NULL AS ignored, is_binary
                FROM project_file WHERE id = :f AND project_id = :p AND kind = 'FILE'
                """)
            .param("f", fileId)
            .param("p", projectId)
            .query((rs, n) ->
                new FileRow(
                    rs.getString("path"),
                    rs.getString("encoding"),
                    json.readValue(rs.getString("masked"), RANGES),
                    rs.getBoolean("sensitive"),
                    rs.getBoolean("ignored"),
                    rs.getBoolean("is_binary")))
            .optional()
            .orElse(null);
    if (f == null) return null;
    if (f.sensitive())
      throw new SensitiveContentException("Sensitive file can't be used as evidence: " + f.path());
    if (f.ignored() || f.binary()) return null;
    String text;
    try {
      byte[] bytes = Files.readAllBytes(guard.resolve(projectId, f.path()).path());
      text = SecretScanner.applyMasks(TextFiles.decode(bytes, f.encoding()), f.masked());
    } catch (IOException | PathGuard.Denied e) {
      return null;
    }
    return new MaskedFile(f, text);
  }

  @Override
  public @Nullable String maskedText(UUID projectId, UUID fileId) {
    MaskedFile mf = masked(projectId, fileId);
    return mf == null ? null : mf.text();
  }

  @Override
  public Packed pack(List<Candidate> candidates, int budgetTokens) {
    Map<Integer, List<Candidate>> byPriority = new TreeMap<>();
    for (Candidate c : candidates)
      byPriority.computeIfAbsent(c.priority(), k -> new ArrayList<>()).add(c);
    List<EvidenceBlock> chosen = new ArrayList<>();
    int used = 0;
    int carry = 0; // unused share cascades to later priorities
    boolean truncated = false;
    for (List<Candidate> group : byPriority.values()) {
      double cap = group.stream().mapToDouble(Candidate::shareCap).max().orElse(1.0);
      int allowance = (int) Math.floor(budgetTokens * cap) + carry;
      int spent = 0;
      for (Candidate c : group) {
        int t = c.block().tokens();
        if (spent + t <= allowance && used + t <= budgetTokens) {
          chosen.add(c.block());
          spent += t;
          used += t;
        } else {
          truncated = true;
        }
      }
      carry = Math.max(0, allowance - spent);
    }
    chosen.sort(
        Comparator.comparing(
            EvidenceBlock::id, Comparator.comparingInt(DefaultContextAssembler::idNumber)));
    return new Packed(List.copyOf(chosen), used, truncated);
  }

  private static int idNumber(String id) {
    String digits = id.replaceAll("\\D", "");
    return digits.isEmpty() ? Integer.MAX_VALUE : Integer.parseInt(digits);
  }

  @Override
  public String facts(Object facts) {
    JsonNode tree = json.valueToTree(facts);
    return json.writeValueAsString(escapeStrings(tree));
  }

  private JsonNode escapeStrings(JsonNode n) {
    if (n.isString()) return json.getNodeFactory().stringNode(PromptText.escape(n.asString()));
    if (n.isArray()) {
      ArrayNode out = json.createArrayNode();
      n.forEach(c -> out.add(escapeStrings(c)));
      return out;
    }
    if (n.isObject()) {
      ObjectNode out = json.createObjectNode();
      n.properties().forEach(e -> out.set(e.getKey(), escapeStrings(e.getValue())));
      return out;
    }
    return n;
  }
}
