package com.codementor.assessment.internal;

import com.codementor.assessment.WeakConcepts;
import com.codementor.assessment.internal.QuizRepository.QuestionRow;
import com.codementor.assessment.internal.QuizRepository.QuizRow;
import com.codementor.grounding.ContextAssembler;
import com.codementor.grounding.ContextAssembler.SensitiveContentException;
import com.codementor.jobs.JobRef;
import com.codementor.jobs.JobType;
import com.codementor.jobs.JobView;
import com.codementor.jobs.Jobs;
import com.codementor.learning.Topics;
import com.codementor.learning.Topics.TopicContext;
import com.codementor.project.ProjectStatus;
import com.codementor.project.ProjectSummary;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LocalUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Creating and showing quizzes (API_CONTRACTS.md §8; FR-091). Views never carry answer keys. */
@Service
class QuizService {

  static final Set<String> TYPES =
      Set.of("MCQ", "TRUE_FALSE", "CODE_READING", "EXPLANATION", "SHORT_ANSWER", "DEBUGGING");

  @io.swagger.v3.oas.annotations.media.Schema(name = "QuizSummary")
  record QuizSummary(
      UUID id,
      @Nullable UUID topicId,
      String kind,
      String status,
      int questionCount,
      List<String> types,
      Instant createdAt,
      int attempts,
      @Nullable BigDecimal bestScore,
      @Nullable JobView job) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "QuizModification")
  record Modified(int line, String before, String after, String operator) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "QuizExcerpt")
  record Excerpt(
      String path,
      int startLine,
      int endLine,
      String language,
      String code,
      @Nullable Modified modified) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "QuestionView")
  record QuestionView(
      UUID id,
      int position,
      String type,
      String difficulty,
      String prompt,
      @Nullable Excerpt excerpt,
      @Nullable List<String> options,
      boolean hasHint,
      String answerFormat) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "QuizView")
  record QuizView(
      UUID id,
      @Nullable UUID topicId,
      String kind,
      String status,
      int questionCount,
      List<String> types,
      Instant createdAt,
      int attempts,
      @Nullable BigDecimal bestScore,
      List<QuestionView> questions,
      @Nullable String generatorModel,
      @Nullable String verifierModel) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "QuizStarted")
  record QuizStarted(JobRef job, UUID quizId) {}

  private final QuizRepository repository;
  private final WeakConcepts weakConcepts;
  private final Topics topics;
  private final Projects projects;
  private final Jobs jobs;
  private final ContextAssembler assembler;
  private final JsonMapper json;

  QuizService(
      QuizRepository repository,
      Topics topics,
      Projects projects,
      Jobs jobs,
      ContextAssembler assembler,
      JsonMapper json,
      WeakConcepts weakConcepts) {
    this.weakConcepts = weakConcepts;
    this.repository = repository;
    this.topics = topics;
    this.projects = projects;
    this.jobs = jobs;
    this.assembler = assembler;
    this.json = json;
  }

  /** At most this many topics feed a weak-areas quiz (bounded context, AE §4.1 budget). */
  static final int WEAK_AREA_TOPICS = 3;

  /**
   * FR-099: a quiz across topics on the concepts the learner is weak in. The topics are the active
   * path's topics covering those concepts, weakest concept first.
   */
  QuizStarted createWeakAreas(UUID projectId, @Nullable Integer questionCount) {
    requireReady(projectId);
    int count = count(questionCount);
    List<String> weak = weakConcepts.weakConcepts(projectId, LocalUser.ID);
    List<UUID> covering = new ArrayList<>();
    List<String> covered = new ArrayList<>();
    var path = topics.activePath(projectId, LocalUser.ID);
    if (path.isPresent())
      for (String concept : weak)
        for (Topics.PathTopic t : path.get().topics())
          if (t.conceptKeys().contains(concept) && covering.size() < WEAK_AREA_TOPICS) {
            if (!covering.contains(t.topicId())) covering.add(t.topicId());
            if (!covered.contains(concept)) covered.add(concept);
          }
    if (covering.isEmpty()) {
      throw new ApiException(
          ErrorCode.NOT_ENOUGH_MASTERY_DATA,
          weak.isEmpty()
              ? "There are no weak areas to practise yet."
              : "None of your weak concepts is covered by a topic of the active learning path.",
          "Answer a few more quiz questions; concepts you get wrong appear here.");
    }
    UUID quizId = repository.createWeakAreas(projectId, count);
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("quizId", quizId.toString());
    params.put("topicIds", String.join(",", covering.stream().map(UUID::toString).toList()));
    params.put("concepts", String.join(",", covered));
    params.put("count", String.valueOf(count));
    JobRef job = jobs.submit(JobType.GENERATE_QUIZ, projectId, params);
    repository.setJob(quizId, job.id());
    return new QuizStarted(job, quizId);
  }

  private void requireReady(UUID projectId) {
    ProjectSummary p =
        projects
            .summary(projectId)
            .orElseThrow(() -> new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found."));
    if (p.status() != ProjectStatus.READY && p.status() != ProjectStatus.PARTIAL) {
      throw new ApiException(
          ErrorCode.PROJECT_NOT_READY,
          "The project is " + p.status() + ".",
          "Wait until analysis has finished.");
    }
  }

  private static int count(@Nullable Integer questionCount) {
    int count = questionCount == null ? 5 : questionCount;
    if (count < 3 || count > 10) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "A quiz has 3 to 10 questions.", "Choose 3 to 10.");
    }
    return count;
  }

  QuizStarted create(UUID topicId, @Nullable Integer questionCount, @Nullable List<String> types) {
    TopicContext topic = topic(topicId);
    requireReady(topic.projectId());
    int count = count(questionCount);
    List<String> requested = new ArrayList<>();
    if (types != null) {
      for (String t : new LinkedHashSet<>(types)) {
        String u = t.toUpperCase(Locale.ROOT);
        if (!TYPES.contains(u)) {
          throw new ApiException(
              ErrorCode.VALIDATION_FAILED,
              "Unknown question type " + t + ".",
              "Use one of " + String.join(", ", TYPES) + ".");
        }
        requested.add(u);
      }
    }
    // A requested mix is repeated in order until it covers the question count.
    List<String> planned = new ArrayList<>();
    for (int i = 0; !requested.isEmpty() && i < count; i++)
      planned.add(requested.get(i % requested.size()));
    UUID quizId = repository.create(topic.projectId(), topicId, count);
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("quizId", quizId.toString());
    params.put("topicId", topicId.toString());
    params.put("count", String.valueOf(count));
    params.put("types", String.join(",", planned));
    JobRef job = jobs.submit(JobType.GENERATE_QUIZ, topic.projectId(), params);
    repository.setJob(quizId, job.id());
    return new QuizStarted(job, quizId);
  }

  List<QuizSummary> list(UUID topicId) {
    topic(topicId);
    List<QuizSummary> out = new ArrayList<>();
    for (QuizRow q : repository.topicQuizzes(topicId)) out.add(summary(q));
    return out;
  }

  QuizSummary summary(QuizRow q) {
    Map<String, Object> stats = repository.attemptStats(q.id());
    List<String> types =
        repository.questions(q.id()).stream().map(QuestionRow::type).distinct().toList();
    JobView job =
        q.status().equals("READY") || q.jobId() == null ? null : jobs.find(q.jobId()).orElse(null);
    return new QuizSummary(
        q.id(),
        q.topicId(),
        q.kind(),
        q.status(),
        q.questionCount(),
        types,
        q.createdAt(),
        (Integer) stats.get("attempts"),
        (BigDecimal) stats.get("best"),
        job);
  }

  QuizView view(UUID quizId) {
    QuizRow q = quiz(quizId);
    if (!q.status().equals("READY")) {
      throw new ApiException(
          ErrorCode.QUIZ_NOT_READY,
          q.status().equals("FAILED")
              ? "This quiz couldn't be generated."
              : "This quiz is still being generated.",
          q.status().equals("FAILED") ? "Generate a new quiz." : "Wait for the job to finish.");
    }
    QuizSummary s = summary(q);
    List<QuestionView> questions = new ArrayList<>();
    for (QuestionRow row : repository.questions(quizId)) questions.add(question(q, row));
    return new QuizView(
        s.id(),
        s.topicId(),
        s.kind(),
        s.status(),
        s.questionCount(),
        s.types(),
        s.createdAt(),
        s.attempts(),
        s.bestScore(),
        questions,
        q.generatorModel(),
        q.verifierModel());
  }

  QuestionView question(QuizRow quiz, QuestionRow row) {
    return new QuestionView(
        row.id(),
        row.position(),
        row.type(),
        row.difficulty(),
        row.prompt(),
        excerpt(quiz.projectId(), row),
        row.options(),
        row.hint() != null,
        answerFormat(row));
  }

  static String answerFormat(QuestionRow row) {
    if (row.type().equals("TRUE_FALSE")) return "BOOLEAN";
    return row.options() != null ? "CHOICE" : "TEXT";
  }

  /** The excerpt's masked lines, with a debugging question's modification shown on its line. */
  @Nullable Excerpt excerpt(UUID projectId, QuestionRow row) {
    if (row.excerptFileId() == null || row.excerptStart() == null || row.excerptEnd() == null)
      return null;
    String text;
    try {
      text = assembler.maskedText(projectId, row.excerptFileId());
    } catch (SensitiveContentException e) {
      return null;
    }
    String path = repository.filePath(row.excerptFileId());
    if (text == null || path == null) return null;
    String[] lines = text.split("\\R", -1);
    int from = Math.max(1, row.excerptStart());
    int to = Math.min(lines.length, row.excerptEnd());
    if (from > to) return null;
    Modified modified = null;
    if (row.mutationJson() != null) {
      JsonNode m = json.readTree(row.mutationJson());
      modified =
          new Modified(
              m.get("line").asInt(),
              m.get("before").asString(),
              m.get("after").asString(),
              m.get("operator").asString());
    }
    StringBuilder code = new StringBuilder();
    for (int l = from; l <= to; l++) {
      if (l > from) code.append('\n');
      String line = lines[l - 1];
      // The learner reads the modified version; the original is revealed with the result.
      if (modified != null && l == modified.line()) line = modifiedLine(line, modified);
      code.append(line);
    }
    return new Excerpt(path, from, to, language(path), code.toString(), modified);
  }

  /** Applies the stored change, keeping the line's indentation; "" (a removed line) stays empty. */
  static String modifiedLine(String line, Modified m) {
    if (m.after().isEmpty()) return "";
    String indent = line.substring(0, line.length() - line.stripLeading().length());
    return indent + m.after();
  }

  static String language(String path) {
    String ext = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    return switch (ext) {
      case "java", "kt", "js", "jsx", "ts", "tsx", "py", "go", "sql", "xml", "json" -> ext;
      case "mjs", "cjs" -> "js";
      case "yml", "yaml" -> "yaml";
      default -> "";
    };
  }

  QuizRow quiz(UUID quizId) {
    return repository
        .quiz(quizId)
        .orElseThrow(() -> new ApiException(ErrorCode.QUIZ_NOT_FOUND, "Quiz not found."));
  }

  TopicContext topic(UUID topicId) {
    return topics
        .context(topicId, LocalUser.ID)
        .orElseThrow(() -> new ApiException(ErrorCode.TOPIC_NOT_FOUND, "Topic not found."));
  }
}
