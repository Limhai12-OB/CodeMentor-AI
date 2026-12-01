package com.codementor.learning.internal;

import com.codementor.learning.internal.CandidateBuilder.Anchor;
import com.codementor.learning.internal.CandidateBuilder.Candidate;
import com.codementor.learning.internal.LearningWeb.AnchorView;
import com.codementor.learning.internal.LearningWeb.Familiarity;
import com.codementor.learning.internal.LearningWeb.LessonState;
import com.codementor.learning.internal.LearningWeb.ModuleView;
import com.codementor.learning.internal.LearningWeb.PathDetail;
import com.codementor.learning.internal.LearningWeb.PathSummary;
import com.codementor.learning.internal.LearningWeb.PracticeState;
import com.codementor.learning.internal.LearningWeb.Progress;
import com.codementor.learning.internal.LearningWeb.ProgressView;
import com.codementor.learning.internal.LearningWeb.TopicSummary;
import com.codementor.learning.internal.LearningWeb.TopicView;
import com.codementor.learning.internal.PathPlanner.PlannedModule;
import com.codementor.learning.internal.PathPlanner.PlannedTopic;
import com.codementor.shared.Ids;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Learning data (DATABASE_DESIGN.md §7.1–7.6, §8.9). */
@Repository
class LearningRepository {

  private static final Set<String> DONE = Set.of("COMPLETED", "SKIPPED");

  private final JdbcClient jdbc;
  private final org.springframework.beans.factory.ObjectProvider<
          com.codementor.learning.LessonStates>
      lessons;
  private final org.springframework.beans.factory.ObjectProvider<
          com.codementor.learning.PracticeStates>
      practice;

  LearningRepository(
      JdbcClient jdbc,
      org.springframework.beans.factory.ObjectProvider<com.codementor.learning.LessonStates>
          lessons,
      org.springframework.beans.factory.ObjectProvider<com.codementor.learning.PracticeStates>
          practice) {
    this.jdbc = jdbc;
    this.lessons = lessons;
    this.practice = practice;
  }

  /** Ready quizzes of a topic (PracticeStates SPI). Mastery bands arrive with Phase 9. */
  private PracticeState practiceState(UUID topicId) {
    var provider = practice.getIfAvailable();
    return new PracticeState(provider == null ? 0 : provider.quizCount(topicId), null);
  }

  /**
   * The lesson module's state for a topic; none while lessons don't exist (P7, LessonStates SPI).
   */
  private LessonState lessonState(UUID topicId) {
    var provider = lessons.getIfAvailable();
    if (provider == null) return new LessonState(false, null, false);
    var st = provider.of(topicId);
    return new LessonState(st.exists(), st.version(), st.stale());
  }

  // ------------------------------------------------------------------ profile

  record ProfileRow(
      String level,
      @Nullable String goal,
      List<String> focusPaths,
      List<Familiarity> familiarity) {}

  Optional<ProfileRow> profile(UUID projectId, UUID userId) {
    return jdbc.sql(
            "SELECT level, goal, focus_paths FROM learner_profile WHERE project_id = :p AND user_id = :u")
        .param("p", projectId)
        .param("u", userId)
        .query((rs, n) ->
            new ProfileRow(
                rs.getString(1),
                rs.getString(2),
                strings(rs.getArray(3)),
                familiarity(projectId, userId)))
        .optional();
  }

  private List<Familiarity> familiarity(UUID projectId, UUID userId) {
    return jdbc.sql(
            "SELECT technology_name, rating FROM learner_familiarity WHERE project_id = :p AND user_id = :u ORDER BY technology_name")
        .param("p", projectId)
        .param("u", userId)
        .query((rs, n) -> new Familiarity(rs.getString(1), rs.getString(2)))
        .list();
  }

  @Transactional
  void saveProfile(UUID projectId, UUID userId, ProfileRow p) {
    jdbc.sql(
            """
            INSERT INTO learner_profile (project_id, user_id, level, goal, focus_paths) VALUES (:p, :u, :level, :goal, :focus)
            ON CONFLICT (project_id, user_id) DO UPDATE
              SET level = EXCLUDED.level, goal = EXCLUDED.goal, focus_paths = EXCLUDED.focus_paths, updated_at = now()
            """)
        .param("p", projectId)
        .param("u", userId)
        .param("level", p.level())
        .param("goal", p.goal())
        .param("focus", p.focusPaths().toArray(String[]::new))
        .update();
    jdbc.sql("DELETE FROM learner_familiarity WHERE project_id = :p AND user_id = :u")
        .param("p", projectId)
        .param("u", userId)
        .update();
    for (Familiarity f : p.familiarity()) {
      jdbc.sql(
              """
              INSERT INTO learner_familiarity (project_id, user_id, technology_name, rating) VALUES (:p, :u, :t, :r)
              ON CONFLICT DO NOTHING
              """)
          .param("p", projectId)
          .param("u", userId)
          .param("t", f.technology())
          .param("r", f.rating())
          .update();
    }
  }

  /** Technologies a learner can rate: frameworks, languages, data, testing, runtime. */
  List<String> detectedTechnologies(UUID projectId) {
    return jdbc.sql(
            """
            SELECT name FROM technology WHERE project_id = :p AND category IN ('LANGUAGE', 'FRAMEWORK', 'DATA', 'TESTING', 'RUNTIME')
            ORDER BY CASE category WHEN 'LANGUAGE' THEN 0 WHEN 'FRAMEWORK' THEN 1 ELSE 2 END, name
            """)
        .param("p", projectId)
        .query(String.class)
        .list();
  }

  // ------------------------------------------------------------------ candidates

  @Transactional
  void replaceCandidates(UUID projectId, String catalogueVersion, List<Candidate> candidates) {
    jdbc.sql("DELETE FROM concept_candidate WHERE project_id = :p").param("p", projectId).update();
    for (Candidate c : candidates) {
      if (c.anchors().isEmpty() && c.weight() == 0) continue; // foundational concepts aren't stored
      UUID id = Ids.newId();
      jdbc.sql(
              """
              INSERT INTO concept_candidate (id, project_id, concept_key, label, rule_id, catalogue_version, difficulty_prior, weight)
              VALUES (:id, :p, :k, :l, :r, :v, :d, :w)
              """)
          .param("id", id)
          .param("p", projectId)
          .param("k", c.key())
          .param("l", c.label())
          .param("r", c.ruleId())
          .param("v", catalogueVersion)
          .param("d", c.difficulty())
          .param("w", (float) c.weight())
          .update();
      short rank = 1;
      for (Anchor a : c.anchors()) {
        jdbc.sql(
                """
                INSERT INTO concept_candidate_anchor (id, candidate_id, file_id, symbol_id, start_line, end_line, rank, llm_ref)
                VALUES (:id, :c, :f, :s, :sl, :el, :rank, :ref)
                """)
            .param("id", Ids.newId())
            .param("c", id)
            .param("f", a.fileId())
            .param("s", a.symbolId())
            .param("sl", a.startLine())
            .param("el", a.endLine())
            .param("rank", rank++)
            .param("ref", a.ref())
            .update();
      }
    }
  }

  // ------------------------------------------------------------------ paths

  UUID createPath(UUID projectId, UUID userId, @Nullable String goal, String profileSnapshotJson) {
    UUID id = Ids.newId();
    jdbc.sql(
            """
            INSERT INTO learning_path (id, project_id, user_id, status, goal, profile_snapshot)
            VALUES (:id, :p, :u, 'GENERATING', :g, CAST(:snap AS jsonb))
            """)
        .param("id", id)
        .param("p", projectId)
        .param("u", userId)
        .param("g", goal)
        .param("snap", profileSnapshotJson)
        .update();
    return id;
  }

  void setJob(UUID pathId, UUID jobId) {
    jdbc.sql("UPDATE learning_path SET generation_job_id = :j WHERE id = :id")
        .param("j", jobId)
        .param("id", pathId)
        .update();
  }

  void fail(UUID pathId) {
    jdbc.sql("UPDATE learning_path SET status = 'FAILED' WHERE id = :id AND status = 'GENERATING'")
        .param("id", pathId)
        .update();
  }

  record PathRow(
      UUID id,
      UUID projectId,
      UUID userId,
      String status,
      @Nullable String goal,
      String profileSnapshot) {}

  Optional<PathRow> pathRow(UUID pathId) {
    return jdbc.sql(
            "SELECT id, project_id, user_id, status, goal, profile_snapshot::text FROM learning_path WHERE id = :id")
        .param("id", pathId)
        .query((rs, n) ->
            new PathRow(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getObject(3, UUID.class),
                rs.getString(4),
                rs.getString(5),
                rs.getString(6)))
        .optional();
  }

  /**
   * Persists the plan and activates it in one transaction (FR-061): the previous ACTIVE path of
   * this learner becomes ARCHIVED. Returns false if the path is no longer GENERATING.
   */
  @Transactional
  boolean saveAndActivate(
      UUID pathId, List<PlannedModule> modules, @Nullable String model, int promptVersion) {
    PathRow path = pathRow(pathId).orElse(null);
    if (path == null || !path.status().equals("GENERATING")) return false;
    Map<String, UUID> topicByConcept = new HashMap<>();
    List<Object[]> prereqs = new ArrayList<>();
    short mpos = 0;
    for (PlannedModule m : modules) {
      UUID moduleId = Ids.newId();
      jdbc.sql(
              "INSERT INTO learning_module (id, path_id, position, title, summary) VALUES (:id, :p, :pos, :t, :s)")
          .param("id", moduleId)
          .param("p", pathId)
          .param("pos", mpos++)
          .param("t", m.title())
          .param("s", m.summary())
          .update();
      short tpos = 0;
      for (PlannedTopic t : m.topics()) {
        UUID topicId = Ids.newId();
        topicByConcept.put(t.concept(), topicId);
        jdbc.sql(
                """
                INSERT INTO topic (id, module_id, path_id, position, title, description, objectives, difficulty, est_minutes,
                                   primary_concept_key, optional, general_concept)
                VALUES (:id, :m, :p, :pos, :t, :d, :o, :diff, :min, :c, :opt, :gen)
                """)
            .param("id", topicId)
            .param("m", moduleId)
            .param("p", pathId)
            .param("pos", tpos++)
            .param("t", t.title())
            .param("d", t.description())
            .param("o", t.objectives().toArray(String[]::new))
            .param("diff", t.difficulty())
            .param("min", (short) t.estMinutes())
            .param("c", t.concept())
            .param("opt", t.optional())
            .param("gen", t.generalConcept())
            .update();
        jdbc.sql("INSERT INTO topic_concept (topic_id, concept_key) VALUES (:t, :c)")
            .param("t", topicId)
            .param("c", t.concept())
            .update();
        short apos = 0;
        for (Anchor a : t.anchors()) {
          jdbc.sql(
                  """
                  INSERT INTO topic_anchor (id, topic_id, position, file_id, symbol_id, symbol_qualified_name, start_line, end_line)
                  VALUES (:id, :t, :pos, :f, :s, :q, :sl, :el)
                  """)
              .param("id", Ids.newId())
              .param("t", topicId)
              .param("pos", apos++)
              .param("f", a.fileId())
              .param("s", a.symbolId())
              .param("q", a.symbol())
              .param("sl", a.startLine())
              .param("el", a.endLine())
              .update();
        }
        for (String pre : t.prerequisiteConcepts()) prereqs.add(new Object[] {topicId, pre});
      }
    }
    for (Object[] p : prereqs) {
      UUID pre = topicByConcept.get((String) p[1]);
      if (pre == null || pre.equals(p[0])) continue;
      jdbc.sql(
              "INSERT INTO topic_prerequisite (topic_id, prerequisite_topic_id) VALUES (:t, :pre) ON CONFLICT DO NOTHING")
          .param("t", p[0])
          .param("pre", pre)
          .update();
    }
    jdbc.sql(
            """
            UPDATE learning_path SET status = 'ARCHIVED', archived_at = now()
            WHERE project_id = :p AND user_id = :u AND status = 'ACTIVE' AND id <> :id
            """)
        .param("p", path.projectId())
        .param("u", path.userId())
        .param("id", pathId)
        .update();
    jdbc.sql(
            "UPDATE learning_path SET status = 'ACTIVE', activated_at = now(), model = :m, prompt_version = :v WHERE id = :id")
        .param("m", model)
        .param("v", promptVersion)
        .param("id", pathId)
        .update();
    return true;
  }

  /** A topic found by the code/concept lookup (P6-16). */
  record TopicMatch(
      UUID topicId, String title, String moduleTitle, String status, String matchedBy) {}

  /**
   * Topics of a path anchored to a file (by path) or a symbol, or teaching one of the concept keys,
   * or whose title contains one of the terms; at most 5, anchored matches first.
   */
  List<TopicMatch> lookupTopics(
      UUID pathId,
      UUID userId,
      @Nullable String path,
      @Nullable UUID symbolId,
      List<String> conceptKeys,
      List<String> terms) {
    return jdbc.sql(
            """
            SELECT t.id, t.title, m.title AS module_title, coalesce(tp.status, 'NOT_STARTED') AS status,
                   CASE WHEN EXISTS (SELECT 1 FROM topic_anchor a WHERE a.topic_id = t.id AND a.symbol_id = :s) THEN 'SYMBOL'
                        WHEN EXISTS (SELECT 1 FROM topic_anchor a JOIN project_file f ON f.id = a.file_id
                                     WHERE a.topic_id = t.id AND f.path = :path) THEN 'FILE'
                        WHEN t.primary_concept_key = ANY(:keys)
                          OR EXISTS (SELECT 1 FROM topic_concept c WHERE c.topic_id = t.id AND c.concept_key = ANY(:keys)) THEN 'CONCEPT'
                        ELSE 'TITLE' END AS matched_by
            FROM topic t JOIN learning_module m ON m.id = t.module_id
            LEFT JOIN topic_progress tp ON tp.topic_id = t.id AND tp.user_id = :u
            WHERE t.path_id = :pid AND (
                  EXISTS (SELECT 1 FROM topic_anchor a WHERE a.topic_id = t.id AND a.symbol_id = :s)
               OR EXISTS (SELECT 1 FROM topic_anchor a JOIN project_file f ON f.id = a.file_id WHERE a.topic_id = t.id AND f.path = :path)
               OR t.primary_concept_key = ANY(:keys)
               OR EXISTS (SELECT 1 FROM topic_concept c WHERE c.topic_id = t.id AND c.concept_key = ANY(:keys))
               OR EXISTS (SELECT 1 FROM unnest(CAST(:terms AS text[])) term WHERE t.title ILIKE '%' || term || '%'))
            ORDER BY CASE WHEN EXISTS (SELECT 1 FROM topic_anchor a WHERE a.topic_id = t.id AND a.symbol_id = :s) THEN 0
                          WHEN EXISTS (SELECT 1 FROM topic_anchor a JOIN project_file f ON f.id = a.file_id
                                       WHERE a.topic_id = t.id AND f.path = :path) THEN 1 ELSE 2 END,
                     m.position, t.position
            LIMIT 5
            """)
        .param("pid", pathId)
        .param("u", userId)
        .param("s", symbolId)
        .param("path", path)
        .param("keys", conceptKeys.toArray(String[]::new))
        .param("terms", terms.toArray(String[]::new))
        .query((rs, n) ->
            new TopicMatch(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getString("module_title"),
                rs.getString("status"),
                rs.getString("matched_by")))
        .list();
  }

  Map<UUID, String> topicTitles(java.util.Collection<UUID> ids) {
    Map<UUID, String> out = new HashMap<>();
    if (ids.isEmpty()) return out;
    jdbc.sql("SELECT id, title FROM topic WHERE id = ANY(:ids)")
        .param("ids", ids.toArray(new UUID[0]))
        .query((rs, n) -> out.put(rs.getObject("id", UUID.class), rs.getString("title")))
        .list();
    return out;
  }

  int deleteProgress(UUID projectId, UUID userId) {
    return jdbc.sql(
            """
            DELETE FROM topic_progress tp USING topic t, learning_path lp
            WHERE tp.topic_id = t.id AND t.path_id = lp.id AND lp.project_id = :p AND tp.user_id = :u
            """)
        .param("p", projectId)
        .param("u", userId)
        .update();
  }

  Optional<UUID> activePathId(UUID projectId, UUID userId) {
    return jdbc.sql(
            "SELECT id FROM learning_path WHERE project_id = :p AND user_id = :u AND status = 'ACTIVE'")
        .param("p", projectId)
        .param("u", userId)
        .query(UUID.class)
        .optional();
  }

  List<PathSummary> paths(UUID projectId, UUID userId, @Nullable String status) {
    return jdbc.sql(
            SUMMARY_SQL
                + " WHERE lp.project_id = :p AND lp.user_id = :u"
                + (status == null ? "" : " AND lp.status = :s")
                + " ORDER BY lp.created_at DESC")
        .param("p", projectId)
        .param("u", userId)
        .param("s", status)
        .query(LearningRepository::summary)
        .list();
  }

  Optional<PathSummary> summary(UUID pathId) {
    return jdbc.sql(SUMMARY_SQL + " WHERE lp.id = :id")
        .param("id", pathId)
        .query(LearningRepository::summary)
        .optional();
  }

  private static final String SUMMARY_SQL =
      """
      SELECT lp.id, lp.status, lp.goal, lp.created_at, lp.activated_at, lp.archived_at, lp.model, lp.generation_job_id,
             (SELECT count(*) FROM learning_module m WHERE m.path_id = lp.id) AS modules,
             (SELECT count(*) FROM topic t WHERE t.path_id = lp.id) AS topics,
             (SELECT count(*) FROM topic t JOIN topic_progress tp ON tp.topic_id = t.id AND tp.user_id = lp.user_id
               WHERE t.path_id = lp.id AND tp.status = 'COMPLETED') AS completed
      FROM learning_path lp\
      """;

  private static PathSummary summary(ResultSet rs, int n) throws SQLException {
    return new PathSummary(
        rs.getObject("id", UUID.class),
        rs.getString("status"),
        rs.getString("goal"),
        instant(rs, "created_at"),
        instant(rs, "activated_at"),
        instant(rs, "archived_at"),
        rs.getInt("modules"),
        rs.getInt("topics"),
        rs.getInt("completed"),
        rs.getString("model"),
        rs.getObject("generation_job_id", UUID.class));
  }

  // ------------------------------------------------------------------ topics + modules

  /**
   * A topic row with what the views need; status comes from topic_progress (no row = NOT_STARTED).
   */
  record TopicRow(
      UUID id,
      UUID moduleId,
      UUID pathId,
      int modulePosition,
      int position,
      String title,
      @Nullable String description,
      List<String> objectives,
      String difficulty,
      int estMinutes,
      String concept,
      boolean optional,
      boolean generalConcept,
      String status,
      List<UUID> prerequisites) {}

  List<TopicRow> topics(UUID pathId, UUID userId) {
    return jdbc.sql(
            """
            SELECT t.id, t.module_id, t.path_id, m.position AS mpos, t.position, t.title, t.description, t.objectives, t.difficulty,
                   t.est_minutes, t.primary_concept_key, t.optional, t.general_concept, coalesce(tp.status, 'NOT_STARTED') AS status,
                   ARRAY(SELECT pr.prerequisite_topic_id FROM topic_prerequisite pr WHERE pr.topic_id = t.id
                         ORDER BY pr.prerequisite_topic_id) AS prereqs
            FROM topic t JOIN learning_module m ON m.id = t.module_id
            LEFT JOIN topic_progress tp ON tp.topic_id = t.id AND tp.user_id = :u
            WHERE t.path_id = :p ORDER BY m.position, t.position
            """)
        .param("p", pathId)
        .param("u", userId)
        .query((rs, n) ->
            new TopicRow(
                rs.getObject("id", UUID.class),
                rs.getObject("module_id", UUID.class),
                rs.getObject("path_id", UUID.class),
                rs.getInt("mpos"),
                rs.getInt("position"),
                rs.getString("title"),
                rs.getString("description"),
                strings(rs.getArray("objectives")),
                rs.getString("difficulty"),
                rs.getInt("est_minutes"),
                rs.getString("primary_concept_key"),
                rs.getBoolean("optional"),
                rs.getBoolean("general_concept"),
                rs.getString("status"),
                uuids(rs.getArray("prereqs"))))
        .list();
  }

  /** Per-topic facts for recommendations: concepts, completion time and anchor fan-in. */
  record TopicFacts(List<String> concepts, @Nullable Instant completedAt, int anchorFanIn) {}

  Map<UUID, TopicFacts> topicFacts(UUID pathId, UUID userId) {
    Map<UUID, TopicFacts> out = new HashMap<>();
    jdbc.sql(
            """
            SELECT t.id,
                   ARRAY(SELECT c.concept_key FROM topic_concept c WHERE c.topic_id = t.id ORDER BY c.concept_key) AS concepts,
                   tp.completed_at,
                   (SELECT count(*) FROM topic_anchor a JOIN symbol_relation r ON r.to_symbol_id = a.symbol_id
                     WHERE a.topic_id = t.id AND r.confidence IN ('EXACT', 'NAME_MATCH') AND r.kind <> 'ANNOTATED_WITH') AS fan_in
            FROM topic t LEFT JOIN topic_progress tp ON tp.topic_id = t.id AND tp.user_id = :u
            WHERE t.path_id = :p
            """)
        .param("p", pathId)
        .param("u", userId)
        .query((rs, n) ->
            out.put(
                rs.getObject("id", UUID.class),
                new TopicFacts(
                    strings(rs.getArray("concepts")),
                    instant(rs, "completed_at"),
                    rs.getInt("fan_in"))))
        .list();
    return out;
  }

  record ModuleRow(UUID id, UUID pathId, int position, String title, @Nullable String summary) {}

  List<ModuleRow> modules(UUID pathId) {
    return jdbc.sql(
            "SELECT id, path_id, position, title, summary FROM learning_module WHERE path_id = :p ORDER BY position")
        .param("p", pathId)
        .query((rs, n) ->
            new ModuleRow(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getInt(3),
                rs.getString(4),
                rs.getString(5)))
        .list();
  }

  Optional<UUID> pathOfModule(UUID moduleId) {
    return jdbc.sql("SELECT path_id FROM learning_module WHERE id = :id")
        .param("id", moduleId)
        .query(UUID.class)
        .optional();
  }

  Optional<UUID> pathOfTopic(UUID topicId) {
    return jdbc.sql("SELECT path_id FROM topic WHERE id = :id")
        .param("id", topicId)
        .query(UUID.class)
        .optional();
  }

  /**
   * The path with modules and topic summaries: status, prerequisitesMet (all prerequisites
   * completed or skipped) and the recommended next topic (first open, required topic in path order
   * whose prerequisites are met; else the first open optional one).
   */
  PathDetail detail(PathSummary s, UUID userId) {
    List<TopicRow> topics = topics(s.id(), userId);
    Map<UUID, TopicRow> byId = new LinkedHashMap<>();
    topics.forEach(t -> byId.put(t.id(), t));
    UUID recommended = recommended(topics, byId);
    Map<UUID, List<TopicSummary>> byModule = new LinkedHashMap<>();
    int remaining = 0;
    for (TopicRow t : topics) {
      byModule
          .computeIfAbsent(t.moduleId(), k -> new ArrayList<>())
          .add(topicSummary(t, byId, recommended));
      if (!DONE.contains(t.status()) && !t.optional()) remaining += t.estMinutes();
    }
    List<ModuleView> modules = new ArrayList<>();
    for (ModuleRow m : modules(s.id())) {
      List<TopicSummary> ts = byModule.getOrDefault(m.id(), List.of());
      int done = (int) ts.stream().filter(t -> t.status().equals("COMPLETED")).count();
      modules.add(
          new ModuleView(
              m.id(),
              m.pathId(),
              m.position(),
              m.title(),
              m.summary(),
              new Progress(done, ts.size()),
              ts));
    }
    return new PathDetail(
        s.id(),
        s.status(),
        s.goal(),
        s.createdAt(),
        s.activatedAt(),
        s.archivedAt(),
        s.moduleCount(),
        s.topicCount(),
        s.completedTopics(),
        s.model(),
        remaining,
        recommended,
        modules);
  }

  static @Nullable UUID recommended(List<TopicRow> topics, Map<UUID, TopicRow> byId) {
    for (boolean optionalPass : new boolean[] {false, true}) {
      for (TopicRow t : topics) {
        if (DONE.contains(t.status()) || t.optional() != optionalPass) continue;
        if (prerequisitesMet(t, byId)) return t.id();
      }
    }
    return null;
  }

  static boolean prerequisitesMet(TopicRow t, Map<UUID, TopicRow> byId) {
    for (UUID p : t.prerequisites()) {
      TopicRow pre = byId.get(p);
      if (pre != null && !DONE.contains(pre.status())) return false;
    }
    return true;
  }

  static TopicSummary topicSummary(
      TopicRow t, Map<UUID, TopicRow> byId, @Nullable UUID recommended) {
    return new TopicSummary(
        t.id(),
        t.moduleId(),
        t.position(),
        t.title(),
        t.difficulty(),
        t.estMinutes(),
        t.optional(),
        t.generalConcept(),
        t.status(),
        prerequisitesMet(t, byId),
        t.id().equals(recommended),
        t.prerequisites());
  }

  TopicView topicView(UUID topicId, UUID userId, String pathStatus) {
    UUID pathId = pathOfTopic(topicId).orElseThrow();
    List<TopicRow> topics = topics(pathId, userId);
    Map<UUID, TopicRow> byId = new LinkedHashMap<>();
    topics.forEach(t -> byId.put(t.id(), t));
    UUID recommended = recommended(topics, byId);
    TopicRow t = byId.get(topicId);
    List<TopicSummary> prerequisites =
        t.prerequisites().stream()
            .map(byId::get)
            .filter(java.util.Objects::nonNull)
            .map(p -> topicSummary(p, byId, recommended))
            .toList();
    List<TopicSummary> requiredBy =
        topics.stream()
            .filter(o -> o.prerequisites().contains(topicId))
            .map(o -> topicSummary(o, byId, recommended))
            .toList();
    List<String> concepts =
        jdbc.sql("SELECT concept_key FROM topic_concept WHERE topic_id = :t ORDER BY concept_key")
            .param("t", topicId)
            .query(String.class)
            .list();
    return new TopicView(
        t.id(),
        t.moduleId(),
        t.pathId(),
        t.position(),
        t.title(),
        t.difficulty(),
        t.estMinutes(),
        t.optional(),
        t.generalConcept(),
        t.status(),
        prerequisitesMet(t, byId),
        t.id().equals(recommended),
        t.description(),
        t.objectives(),
        concepts,
        prerequisites,
        requiredBy,
        anchors(topicId),
        lessonState(topicId),
        practiceState(topicId),
        !pathStatus.equals("ACTIVE"));
  }

  List<String> topicConcepts(UUID topicId) {
    return jdbc.sql(
            "SELECT concept_key FROM topic_concept WHERE topic_id = :t ORDER BY concept_key")
        .param("t", topicId)
        .query(String.class)
        .list();
  }

  /**
   * Anchors with validity: after re-analysis symbol ids change, so an anchor whose symbol id was
   * cleared is re-linked by qualified name in the same file; it stays valid only if found.
   */
  List<AnchorView> anchors(UUID topicId) {
    return jdbc.sql(
            """
            SELECT a.file_id, f.path, a.start_line, a.end_line, coalesce(s.qualified_name, a.symbol_qualified_name) AS symbol, a.note,
                   (f.sensitive_reason IS NULL AND (a.symbol_qualified_name IS NULL OR s.id IS NOT NULL OR EXISTS (
                      SELECT 1 FROM symbol s2 WHERE s2.file_id = a.file_id AND s2.qualified_name = a.symbol_qualified_name))) AS valid
            FROM topic_anchor a JOIN project_file f ON f.id = a.file_id LEFT JOIN symbol s ON s.id = a.symbol_id
            WHERE a.topic_id = :t ORDER BY a.position
            """)
        .param("t", topicId)
        .query((rs, n) ->
            new AnchorView(
                rs.getObject(1, UUID.class),
                rs.getString(2),
                rs.getInt(3),
                rs.getInt(4),
                rs.getString(5),
                rs.getString(6),
                rs.getBoolean(7)))
        .list();
  }

  // ------------------------------------------------------------------ progress (FR-058)

  /** The learner's current status of a topic (no row = NOT_STARTED). */
  String currentStatus(UUID topicId, UUID userId) {
    return jdbc.sql("SELECT status FROM topic_progress WHERE topic_id = :t AND user_id = :u")
        .param("t", topicId)
        .param("u", userId)
        .query(String.class)
        .optional()
        .orElse("NOT_STARTED");
  }

  ProgressView upsertProgress(UUID topicId, UUID userId, String status, String source) {
    return jdbc.sql(
            """
            INSERT INTO topic_progress (topic_id, user_id, status, source, first_opened_at, completed_at, last_activity_at, updated_at)
            VALUES (:t, :u, :s, :src, CASE WHEN :s <> 'NOT_STARTED' THEN now() END, CASE WHEN :s = 'COMPLETED' THEN now() END, now(), now())
            ON CONFLICT (topic_id, user_id) DO UPDATE SET
              status = EXCLUDED.status, source = EXCLUDED.source,
              first_opened_at = coalesce(topic_progress.first_opened_at, EXCLUDED.first_opened_at),
              completed_at = CASE WHEN EXCLUDED.status = 'COMPLETED' THEN coalesce(topic_progress.completed_at, now()) END,
              last_activity_at = now(), updated_at = now()
            RETURNING topic_id, status, source, first_opened_at, completed_at, updated_at
            """)
        .param("t", topicId)
        .param("u", userId)
        .param("s", status)
        .param("src", source)
        .query((rs, n) ->
            new ProgressView(
                rs.getObject(1, UUID.class),
                rs.getString(2),
                rs.getString(3),
                instant(rs, "first_opened_at"),
                instant(rs, "completed_at"),
                instant(rs, "updated_at")))
        .single();
  }

  // ------------------------------------------------------------------ helpers

  private static @Nullable Instant instant(ResultSet rs, String column) throws SQLException {
    Timestamp t = rs.getTimestamp(column);
    return t == null ? null : t.toInstant();
  }

  private static List<String> strings(@Nullable Array a) throws SQLException {
    return a == null ? List.of() : List.of((String[]) a.getArray());
  }

  private static List<UUID> uuids(@Nullable Array a) throws SQLException {
    return a == null ? List.of() : List.of((UUID[]) a.getArray());
  }
}
