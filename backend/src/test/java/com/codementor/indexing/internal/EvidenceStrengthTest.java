package com.codementor.indexing.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.indexing.internal.SearchWeb.SearchResult;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** RAG §5.5 evidence strength (initial rule; FR-081 limited evidence = WEAK or NONE). */
class EvidenceStrengthTest {

  static SearchResult hit(String matchType) {
    return new SearchResult(
        UUID.randomUUID(),
        UUID.randomUUID(),
        "a/B.java",
        1,
        2,
        null,
        "java",
        "",
        List.of(),
        0.5,
        matchType);
  }

  @Test
  void strengthFollowsMatchTypesOfTheTopThree() {
    assertThat(DefaultRetrieval.strength(List.of(), "HYBRID")).isEqualTo("NONE");
    assertThat(DefaultRetrieval.strength(List.of(hit("SEMANTIC"), hit("BOTH")), "HYBRID"))
        .isEqualTo("STRONG");
    assertThat(DefaultRetrieval.strength(List.of(hit("SYMBOL")), "HYBRID")).isEqualTo("STRONG");
    assertThat(DefaultRetrieval.strength(List.of(hit("KEYWORD"), hit("SEMANTIC")), "HYBRID"))
        .isEqualTo("MODERATE");
    assertThat(DefaultRetrieval.strength(List.of(hit("SEMANTIC"), hit("SEMANTIC")), "HYBRID"))
        .isEqualTo("WEAK");
    assertThat(DefaultRetrieval.strength(List.of(hit("KEYWORD")), "HYBRID")).isEqualTo("WEAK");
    assertThat(DefaultRetrieval.strength(List.of(hit("KEYWORD")), "KEYWORD_ONLY"))
        .isEqualTo("MODERATE");
    // Only the top three count: a both-ways hit in 4th place doesn't make it strong.
    assertThat(
            DefaultRetrieval.strength(
                List.of(hit("SEMANTIC"), hit("SEMANTIC"), hit("SEMANTIC"), hit("BOTH")), "HYBRID"))
        .isEqualTo("WEAK");
  }
}
