package com.codementor.ingestion.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** URL validator SSRF corpus (SECURITY_ARCHITECTURE.md §5.1; AC-IMP-07; P3-06). */
class GithubUrlValidatorTest {

  @Test
  void acceptsRepositoryUrlsWithOptionalRef() {
    var r = GithubUrlValidator.validate("https://github.com/spring-projects/spring-petclinic");
    assertThat(r.owner()).isEqualTo("spring-projects");
    assertThat(r.repo()).isEqualTo("spring-petclinic");
    assertThat(r.ref()).isNull();
    assertThat(GithubUrlValidator.validate("https://github.com/vercel/next.js.git").repo())
        .isEqualTo("next.js");
    assertThat(GithubUrlValidator.validate("https://github.com/a/b/tree/feature/x-1").ref())
        .isEqualTo("feature/x-1");
    assertThat(GithubUrlValidator.validate("  https://github.com/a/b/  ").canonicalUrl())
        .isEqualTo("https://github.com/a/b");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://github.com/a/b",
        "https://github.com.evil.com/a/b",
        "https://evil.com/github.com/a/b",
        "https://gist.github.com/x",
        "https://api.github.com/repos/a/b",
        "https://raw.githubusercontent.com/a/b/main/x",
        "file:///etc/passwd",
        "https://169.254.169.254/",
        "https://127.0.0.1/a/b",
        "https://[::1]/a/b",
        "https://user:pass@github.com/a/b",
        "https://github.com@evil.com/a/b",
        "https://github.com:8443/a/b",
        "https://github.com/a/b?x=1",
        "https://github.com/a/b#readme",
        "https://github.com/a",
        "https://github.com/a/b/c",
        "https://github.com/a/b/blob/main/README.md",
        "https://github.com/a/..",
        "https://github.com/../b",
        "https://github.com/a/b/tree/../../x",
        "https://github.com/-bad/b",
        "https://gіthub.com/a/b",
        "https://github.com/a/b%2F..%2F..",
        "javascript:alert(1)",
        "github.com/a/b",
        "",
        "https://github.com/a\n/b"
      })
  void rejectsEverythingElseBeforeAnyNetworkCall(String url) {
    assertThatThrownBy(() -> GithubUrlValidator.validate(url))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.GITHUB_URL_INVALID));
  }
}
