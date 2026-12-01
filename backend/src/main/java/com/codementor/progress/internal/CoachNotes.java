package com.codementor.progress.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.GenerationRequest;
import com.codementor.ai.StructuredOutput;
import com.codementor.ai.TaskType;
import com.codementor.progress.internal.ProgressWeb.Recommendation;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Optional coach note (ASSESSMENT_ENGINE.md §7.2, FR-116): one sentence generated only from the
 * recommendation facts, off by default. A note that mentions a topic outside the recommendations or
 * claims mastery is dropped. Any failure means no note, never an error.
 */
@Component
class CoachNotes {

  private static final Logger log = LoggerFactory.getLogger(CoachNotes.class);
  static final int MAX_CHARS = 240;
  static final Pattern MASTERY_CLAIM =
      Pattern.compile("(?i)\\b(master(ed|y|s|ing)?|expert(s|ise)?|perfect(ly|ion)?)\\b");
  private static final int CACHE_SIZE = 64;

  record Note(String note) {}

  private final AiGateway ai;
  private final JsonMapper json;
  private final Map<String, String> cache =
      new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
          return size() > CACHE_SIZE;
        }
      };

  CoachNotes(AiGateway ai, JsonMapper json) {
    this.ai = ai;
    this.json = json;
  }

  /**
   * A note for this set of recommendations, or null (setting off, AI unavailable, or the note
   * failed validation). Cached per project and recommendation facts.
   */
  @Nullable String note(UUID projectId, List<Recommendation> recs, Collection<String> pathTitles) {
    if (recs.isEmpty() || !ai.coachNotesEnabled()) return null;
    List<Map<String, Object>> facts = new ArrayList<>();
    for (Recommendation r : recs) {
      Map<String, Object> f = new LinkedHashMap<>();
      f.put("kind", r.kind());
      f.put("topic", r.title());
      f.put("reasons", r.reasons());
      facts.add(f);
    }
    String factsJson = json.writeValueAsString(facts);
    String key = projectId + "|" + factsJson;
    synchronized (cache) {
      if (cache.containsKey(key)) return cache.get(key);
    }
    String note = null;
    try {
      Map<String, Object> vars = new LinkedHashMap<>();
      vars.put("facts_json", factsJson);
      vars.put("schema_summary", "{\"note\": string (at most 240 characters)}");
      String raw =
          ai.generateStructured(
                  GenerationRequest.ofTemplate(
                      TaskType.QUICK_TASK, projectId, "coach.note", vars, false),
                  new StructuredOutput<>("coach-note", Note.class))
              .value()
              .note();
      note = valid(raw, recs.stream().map(Recommendation::title).toList(), pathTitles);
      if (note == null) log.info("Coach note for project {} dropped by validation", projectId);
    } catch (RuntimeException e) {
      log.info("No coach note for project {}: {}", projectId, e.toString());
      return null; // not cached: try again next time
    }
    synchronized (cache) {
      cache.put(key, note);
    }
    return note;
  }

  /** §7.2 validation: length, no mastery claims, no topic outside the recommendation set. */
  static @Nullable String valid(
      @Nullable String raw, Collection<String> recommended, Collection<String> pathTitles) {
    if (raw == null) return null;
    String note = raw.strip();
    if (note.isEmpty() || note.length() > MAX_CHARS) return null;
    if (MASTERY_CLAIM.matcher(note).find()) return null;
    String lower = note.toLowerCase(Locale.ROOT);
    for (String title : pathTitles) {
      if (title.length() < 4 || recommended.contains(title)) continue;
      if (lower.contains(title.toLowerCase(Locale.ROOT))) return null;
    }
    return note;
  }
}
