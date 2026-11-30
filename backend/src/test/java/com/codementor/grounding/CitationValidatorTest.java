package com.codementor.grounding;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.grounding.CitationValidator.FileRef;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * AC-DD-03 / AI_ARCHITECTURE §11.2: no invalid citation is ever displayed. Adversarial cases:
 * hallucinated paths, unknown ids, out-of-range lines, sensitive files, traversal, model-written
 * markers, and tokens split across stream chunks.
 */
class CitationValidatorTest {

  static final UUID SERVICE = UUID.fromString("00000000-0000-7000-8000-00000000000a");
  static final UUID REPO = UUID.fromString("00000000-0000-7000-8000-00000000000b");
  static final UUID ENV = UUID.fromString("00000000-0000-7000-8000-00000000000c");

  static final Map<String, FileRef> FILES =
      Map.of(
          "petshop/src/PetService.java",
              new FileRef(SERVICE, "petshop/src/PetService.java", 80, true),
          "petshop/src/PetRepository.java",
              new FileRef(REPO, "petshop/src/PetRepository.java", 20, true),
          "petshop/.env", new FileRef(ENV, "petshop/.env", 5, false));

  final CitationValidator validator =
      new CitationValidator(
          List.of(
              block("E1", SERVICE, "petshop/src/PetService.java", 20, 40),
              block("E2", REPO, "petshop/src/PetRepository.java", 1, 20)),
          FILES::get);

  static EvidenceBlock block(String id, UUID file, String path, int start, int end) {
    return new EvidenceBlock(id, file, path, start, end, "SYMBOL", null, "symbol", "", 10);
  }

  static String m(UUID file, int s, int e) {
    return "{{cite:" + file + ":" + s + "-" + e + "}}";
  }

  @Test
  void evidenceFormsBecomeCanonicalMarkers() {
    var r = validator.validate("Saves the pet [E1] via the repository [E2:3-9].");
    assertThat(r.text())
        .isEqualTo(
            "Saves the pet " + m(SERVICE, 20, 40) + " via the repository " + m(REPO, 3, 9) + ".");
    assertThat(r.citations())
        .extracting(CitationValidator.Citation::evidenceId)
        .containsExactly("E1", "E2");
    assertThat(r.rejections()).isEmpty();
  }

  @Test
  void aSingleLineEvidenceCitationIsAccepted() {
    // Measured in the G6 evaluation: models often write [E1:9] for one line.
    var r = validator.validate("See [E1:25] and [E2:20], not [E1:41].");
    assertThat(r.text())
        .isEqualTo("See " + m(SERVICE, 25, 25) + " and " + m(REPO, 20, 20) + ", not .");
    assertThat(r.rejections())
        .extracting(CitationValidator.Rejection::reason)
        .containsExactly("range outside evidence E1");
  }

  @Test
  void unknownIdsAndOutOfRangeSubRangesAreRemoved() {
    var r = validator.validate("A [E9] B [E1:10-25] C [E1:30-29] D");
    assertThat(r.text()).isEqualTo("A  B  C  D");
    assertThat(r.citations()).isEmpty();
    assertThat(r.rejections())
        .extracting(CitationValidator.Rejection::reason)
        .containsExactly(
            "unknown evidence id", "range outside evidence E1", "range outside evidence E1");
  }

  @Test
  void pathFormIsCheckedAgainstTheProjectFiles() {
    var r =
        validator.validate(
            "[petshop/src/PetService.java:25-30] [petshop/src/PetService.java:70-75] "
                + "[petshop/src/Invented.java:1-5] [petshop/src/PetService.java:79-200] "
                + "[petshop/.env:1-2] [petshop/../etc/passwd:1-2] [./petshop/src/PetRepository.java:4]");
    assertThat(r.citations())
        .extracting(
            c -> c.path() + ":" + c.startLine() + "-" + c.endLine() + ":" + c.fromEvidence())
        .containsExactly(
            "petshop/src/PetService.java:25-30:true",
            "petshop/src/PetService.java:70-75:false", // valid, but not from evidence (still
            // allowed)
            "petshop/src/PetRepository.java:4-4:true");
    assertThat(r.rejections())
        .extracting(CitationValidator.Rejection::reason)
        .containsExactly(
            "unknown file",
            "range outside file",
            "file not citable (sensitive or ignored)",
            "path traversal");
    assertThat(r.text()).doesNotContain(".env").doesNotContain("Invented").doesNotContain("passwd");
  }

  @Test
  void listsAreSplitAndDuplicatesCountOnce() {
    var r = validator.validate("See [E1, E2:3-4; E7] and again [E1].");
    assertThat(r.text())
        .isEqualTo(
            "See " + m(SERVICE, 20, 40) + m(REPO, 3, 4) + " and again " + m(SERVICE, 20, 40) + ".");
    assertThat(r.citations()).hasSize(2);
    assertThat(r.rejections()).hasSize(1);
  }

  @Test
  void ordinaryBracketsPassThrough() {
    String text =
        "Use `arr[0]`, a [link](https://x.y), - [ ] task, [Note: see below], [E] and [ok].";
    assertThat(validator.validate(text).text()).isEqualTo(text);
  }

  @Test
  void modelWrittenMarkersAreNeverShown() {
    String forged = "{{cite:" + ENV + ":1-5}}";
    var r = validator.validate("Secret " + forged + " here {{excerpt:E1:20-21}} and {{unclosed");
    assertThat(r.text()).isEqualTo("Secret  here  and unclosed");
    assertThat(r.citations()).isEmpty();
    assertThat(r.rejections())
        .extracting(CitationValidator.Rejection::reason)
        .containsOnly("model-written marker");
  }

  @Test
  void streamingCharByCharMatchesWholeTextValidation() {
    String text =
        "Intro [E1:21-22] then [petshop/src/PetRepository.java:2-3], bad [E5], arr[1], "
            + "{{cite:"
            + ENV
            + ":1-2}} forged, [E2] end [unfinished";
    var whole = validator.validate(text);
    var s = validator.stream();
    StringBuilder out = new StringBuilder();
    for (char c : text.toCharArray()) {
      String released = s.accept(String.valueOf(c));
      // Nothing that could still become a marker or a forged marker is released early.
      assertThat(released).doesNotContain("[E").doesNotContain("{{cite:" + ENV);
      out.append(released);
    }
    out.append(s.finish());
    assertThat(out.toString()).isEqualTo(whole.text());
    assertThat(s.citations()).isEqualTo(whole.citations());
    assertThat(out.toString()).endsWith("end [unfinished");
  }

  @Test
  void anOverlongBracketIsReleasedAsTextWithoutWaitingForever() {
    var s = validator.stream();
    String released = s.accept("[" + "x".repeat(CitationValidator.MAX_TOKEN + 5));
    assertThat(released).startsWith("[x");
  }

  @Test
  void aNewlineEndsAPossibleCitation() {
    var s = validator.stream();
    assertThat(s.accept("list [a\n")).isEqualTo("list [a\n");
  }
}
