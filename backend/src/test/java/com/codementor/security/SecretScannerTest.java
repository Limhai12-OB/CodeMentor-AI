package com.codementor.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.security.internal.logging.LogMaskingPatterns;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Secret corpus (SECURITY_ARCHITECTURE.md §6.1; FR-013, FR-014; P3-03). Fake values only. */
class SecretScannerTest {

  final SecretScanner scanner = new SecretScanner();

  @ParameterizedTest
  @CsvSource({
    ".env, FILENAME:.env",
    "config/.env.production, FILENAME:.env.production",
    "certs/server.pem, FILENAME:*.pem",
    "keys/app.key, FILENAME:*.key",
    "store.p12, FILENAME:*.p12",
    "release.jks, FILENAME:*.jks",
    ".ssh/id_rsa, FILENAME:id_rsa*",
    "id_ed25519.pub, FILENAME:id_ed25519*",
    "credentials.json, FILENAME:credentials*.json",
    "gcp/service-account-prod.json, FILENAME:service-account*.json",
    "infra/terraform.tfstate, FILENAME:*.tfstate",
    ".npmrc, FILENAME:.npmrc",
    ".pypirc, FILENAME:.pypirc",
    ".git-credentials, FILENAME:.git-credentials"
  })
  void sensitiveFileNames(String path, String reason) {
    assertThat(scanner.sensitiveByName(path)).contains(reason);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        ".env.example",
        ".env.sample",
        ".env.template",
        "src/Env.java",
        "keyboard.ts",
        "README.md",
        "monkey.json"
      })
  void ordinaryFilesAndEnvTemplatesAreNotSensitiveByName(String path) {
    assertThat(scanner.sensitiveByName(path)).isEmpty();
  }

  @Test
  void privateKeyBlockMakesTheWholeFileSensitive() {
    ContentScan scan =
        scanner.scan(
            "config:\n-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXk\n-----END OPENSSH PRIVATE KEY-----\n");
    assertThat(scan.sensitiveReason()).isEqualTo("CONTENT:PRIVATE_KEY");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "String key = \"AKIAIOSFODNN7EXAMPLE\";|AWS_ACCESS_KEY|AKIAIOSFODNN7EXAMPLE",
        "token: ghp_0123456789abcdefghijklmnopqrstuvwxyzAB|GITHUB_TOKEN|ghp_0123456789abcdefghijklmnopqrstuvwxyzAB",
        "SLACK=xoxb-123456789012-abcdefghijkl|SLACK_TOKEN|xoxb-123456789012-abcdefghijkl",
        "maps = 'AIzaSyA1234567890abcdefghijklmnopqrstuv'|GOOGLE_API_KEY|AIzaSyA1234567890abcdefghijklmnopqrstuv",
        "STRIPE=sk_live_51HxYzAbCdEfGhIjKlMnOp|STRIPE_KEY|sk_live_51HxYzAbCdEfGhIjKlMnOp",
        "jwt: eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U|JWT|eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U",
        "url: postgres://admin:S3cr3tPassw0rd@db:5432/app|URL_PASSWORD|S3cr3tPassw0rd",
        "spring.datasource.password=Xk9#mQ2$vL8@pR4!wZ|HIGH_ENTROPY_ASSIGNMENT|Xk9#mQ2$vL8@pR4!wZ"
      })
  void tokenValuesAreMaskedNotTheWholeLine(String line, String rule, String secret) {
    String text = "first line\n" + line + "\nlast";
    ContentScan scan = scanner.scan(text);
    assertThat(scan.sensitive()).isFalse();
    assertThat(scan.maskedRanges()).extracting(MaskedRange::rule).contains(rule);
    String masked = SecretScanner.applyMasks(text, scan.maskedRanges());
    assertThat(masked)
        .doesNotContain(secret)
        .contains("«masked:")
        .startsWith("first line\n")
        .endsWith("\nlast");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "password=changeme123456",
        "api_key: ${API_KEY_FROM_ENVIRONMENT}",
        "secret = \"your-secret-goes-here\"",
        "token: <paste-your-token-here>",
        "password=xxxxxxxxxxxxxxxx",
        "private String passwordEncoder;",
        "const tokenizer = new Tokenizer();",
        "AUTH_TIMEOUT=300000000000"
      })
  void placeholdersAndOrdinaryCodeAreNotFlagged(String line) {
    assertThat(scanner.scan(line).maskedRanges()).isEmpty();
  }

  @Test
  void masksWorkWithWindowsLineEndings() {
    String text = "a\r\nkey=\"AKIAIOSFODNN7EXAMPLE\"\r\nb";
    ContentScan scan = scanner.scan(text);
    assertThat(SecretScanner.applyMasks(text, scan.maskedRanges()))
        .isEqualTo("a\r\nkey=\"«masked:AWS_ACCESS_KEY»\"\r\nb");
  }

  @Test
  void theSameTokenFormatsAreMaskedInLogs() {
    new SecretScanner(); // registers extra patterns
    assertThat(
            LogMaskingPatterns.mask(
                "calling with AIzaSyA1234567890abcdefghijklmnopqrstuv and sk_live_51HxYzAbCdEfGhIjKlMnOp"))
        .doesNotContain("AIzaSy")
        .doesNotContain("sk_live_");
    assertThat(LogMaskingPatterns.mask("key AKIAIOSFODNN7EXAMPLE"))
        .doesNotContain("AKIAIOSFODNN7EXAMPLE");
  }

  @Test
  void overlappingRulesProduceOneRange() {
    ContentScan scan =
        scanner.scan("aws_secret_access_key = \"wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY\"");
    assertThat(scan.maskedRanges()).hasSize(1);
    assertThat(List.of("AWS_SECRET_KEY", "HIGH_ENTROPY_ASSIGNMENT"))
        .contains(scan.maskedRanges().getFirst().rule());
  }
}
