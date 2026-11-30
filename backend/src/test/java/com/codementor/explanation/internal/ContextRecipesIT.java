package com.codementor.explanation.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.ai.TaskType;
import com.codementor.analysis.CodeFacts;
import com.codementor.explanation.internal.ContextRecipes.Context;
import com.codementor.explanation.internal.ContextRecipes.Target;
import com.codementor.grounding.EvidenceBlock;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.support.AbstractFixtureIT;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * P6-03: context recipes for SYMBOL/RANGE/FILE/CONCEPT targets (RAG §8.2) on the petshop fixture.
 */
class ContextRecipesIT extends AbstractFixtureIT {

  static final String SERVICE =
      "spring-petshop/src/main/java/com/acme/petshop/service/PetService.java";

  @Autowired ContextRecipes recipes;
  @Autowired CodeFacts code;

  UUID project;

  @BeforeEach
  void importOnce() throws Exception {
    if (project == null) {
      project =
          importAndAwait(
              zipFixture("spring-petshop", Map.of(".env", "DB_PASSWORD=not-a-real-secret-0042\n")));
    }
  }

  UUID symbol(String qualifiedSuffix) {
    return code.symbols(project).stream()
        .filter(s -> s.qualifiedName().contains(qualifiedSuffix))
        .findFirst()
        .orElseThrow()
        .id();
  }

  @Test
  void methodTargetComesFirstWithFactsNeighboursAndRelatedCode() {
    Context c =
        recipes.build(
            project,
            new Target("SYMBOL", null, symbol("PetService#addPet("), null, null, null),
            "BEGINNER",
            3000);
    assertThat(c.template()).isEqualTo("explanation.symbol");
    assertThat(c.task()).isEqualTo(TaskType.EXPLANATION);
    assertThat(c.targetLabel()).isEqualTo("PetService.addPet(Long ownerId, Pet pet)");
    // P0 target is E1 and covers the method (lines 22–28, javadoc and annotation included or not).
    EvidenceBlock e1 = c.evidence().getFirst();
    assertThat(e1.id()).isEqualTo("E1");
    assertThat(e1.path()).isEqualTo(SERVICE);
    assertThat(e1.retrievedVia()).isEqualTo("target");
    assertThat(e1.text()).contains("public Pet addPet(Long ownerId, Pet pet)");
    // Enclosing class header (P1) and structural neighbours (P2) with provenance.
    assertThat(c.evidence())
        .extracting(EvidenceBlock::retrievedVia)
        .contains("enclosing type header");
    assertThat(c.evidence())
        .extracting(EvidenceBlock::retrievedVia)
        .anyMatch(v -> v.startsWith("CALLS → "));
    // Ids are renumbered without gaps.
    for (int i = 0; i < c.evidence().size(); i++)
      assertThat(c.evidence().get(i).id()).isEqualTo("E" + (i + 1));
    assertThat(c.factsJson())
        .contains("\"relations\"")
        .contains("CALLS")
        .contains("\"confidence\"");
    assertThat(c.related()).extracting(ContextRecipes.Related::name).contains("find");
    assertThat(c.limited()).isFalse();
    assertThat(c.templateVars())
        .containsKeys(
            "target_label", "depth_instruction", "length_target", "facts_json", "evidence_blocks");
    assertThat((String) c.templateVars().get("length_target")).isEqualTo("250–500 words");
  }

  @Test
  void theCacheKeyIsStableAndChangesWithTheTarget() {
    UUID id = symbol("PetService#addPet(");
    Context a =
        recipes.build(project, new Target("SYMBOL", null, id, null, null, null), "BEGINNER", 3000);
    Context b =
        recipes.build(project, new Target("SYMBOL", null, id, null, null, null), "BEGINNER", 3000);
    Context other =
        recipes.build(
            project,
            new Target("SYMBOL", null, symbol("PetService#petsOf("), null, null, null),
            "BEGINNER",
            3000);
    assertThat(a.contentSha256()).isEqualTo(b.contentSha256()).hasSize(64);
    assertThat(a.targetKey()).startsWith("symbol:com.acme.petshop.service.PetService#addPet(");
    assertThat(other.contentSha256()).isNotEqualTo(a.contentSha256());
  }

  @Test
  void aTinyBudgetTruncatesTheTargetAtALineAndKeepsItFirst() {
    Context c =
        recipes.build(
            project, new Target("FILE", SERVICE, null, null, null, null), "ADVANCED", 260);
    assertThat(c.task()).isEqualTo(TaskType.EXPLANATION_DEEP);
    EvidenceBlock e1 = c.evidence().getFirst();
    assertThat(e1.retrievedVia()).isEqualTo("target");
    assertThat(e1.text()).contains("omitted to fit the context");
    assertThat(e1.endLine()).isLessThan(34);
  }

  @Test
  void rangeTargetsNameTheSelectionAndTheEnclosingSymbol() {
    Context c =
        recipes.build(
            project, new Target("RANGE", SERVICE, null, 25, 27, null), "INTERMEDIATE", 3000);
    assertThat(c.template()).isEqualTo("explanation.range");
    assertThat(c.templateVars()).containsEntry("start", 25).containsEntry("end", 27);
    assertThat(c.evidence().getFirst().startLine()).isEqualTo(25);
    assertThat(c.evidence().getFirst().endLine()).isEqualTo(27);
    assertThat(c.factsJson()).contains("enclosingSymbol").contains("addPet");
    assertThat(c.evidence()).extracting(EvidenceBlock::retrievedVia).contains("enclosing method");
  }

  @Test
  void conceptTargetsUseProjectFactsAndRetrieval() {
    Context c =
        recipes.build(
            project,
            new Target("CONCEPT", null, null, null, null, "service layer"),
            "INTERMEDIATE",
            3000);
    assertThat(c.template()).isEqualTo("explanation.concept");
    assertThat(c.factsJson()).contains("\"modules\"").contains("\"routes\"");
    assertThat(c.evidence()).isNotEmpty();
    assertThat(c.evidence()).allMatch(b -> !b.path().endsWith(".env"));
  }

  @Test
  void sensitiveFilesAndOversizedRangesAreRefused() {
    assertThatThrownBy(() ->
            recipes.build(
                project,
                new Target("FILE", "spring-petshop/.env", null, null, null, null),
                "BEGINNER",
                3000))
        .isInstanceOf(ApiException.class)
        .extracting(e -> ((ApiException) e).code())
        .isEqualTo(ErrorCode.FILE_SENSITIVE);
    assertThatThrownBy(() ->
            recipes.build(
                project, new Target("RANGE", SERVICE, null, 1, 401, null), "BEGINNER", 3000))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("at most 400 lines");
    assertThatThrownBy(() ->
            recipes.build(
                project,
                new Target("SYMBOL", null, UUID.randomUUID(), null, null, null),
                "BEGINNER",
                3000))
        .extracting(e -> ((ApiException) e).code())
        .isEqualTo(ErrorCode.SYMBOL_NOT_FOUND);
  }
}
