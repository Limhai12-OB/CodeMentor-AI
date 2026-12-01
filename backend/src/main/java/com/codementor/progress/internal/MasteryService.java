package com.codementor.progress.internal;

import com.codementor.assessment.GradedAnswers;
import com.codementor.progress.internal.MasteryCalculator.Mastery;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recomputes and stores a learner's mastery estimates for a project (DATABASE_DESIGN.md §8.10).
 * Recomputed from all graded answers each time, so it is idempotent and needs no incremental state.
 */
@Service
class MasteryService {

  private final GradedAnswers answers;
  private final JdbcClient jdbc;
  private final Clock clock;

  MasteryService(GradedAnswers answers, JdbcClient jdbc, Clock clock) {
    this.answers = answers;
    this.jdbc = jdbc;
    this.clock = clock;
  }

  @Transactional
  List<Mastery> recompute(UUID projectId, UUID userId) {
    List<Mastery> all =
        MasteryCalculator.compute(answers.evidence(projectId, userId), clock.instant());
    jdbc.sql("DELETE FROM concept_mastery WHERE project_id = :p AND user_id = :u")
        .param("p", projectId)
        .param("u", userId)
        .update();
    for (Mastery m : all) {
      jdbc.sql(
              """
              INSERT INTO concept_mastery (project_id, user_id, concept_key, score, weight_sum, evidence_count,
                                           ai_evaluated_count, band, last_evidence_at, updated_at)
              VALUES (:p, :u, :c, :score, :w, :n, :ai, :band, :last, now())
              """)
          .param("p", projectId)
          .param("u", userId)
          .param("c", m.conceptKey())
          .param("score", m.score())
          .param("w", m.weightSum())
          .param("n", m.evidenceCount())
          .param("ai", m.aiEvaluatedCount())
          .param("band", m.band())
          .param(
              "last",
              m.lastEvidenceAt() == null ? null : java.sql.Timestamp.from(m.lastEvidenceAt()))
          .update();
    }
    return all;
  }
}
