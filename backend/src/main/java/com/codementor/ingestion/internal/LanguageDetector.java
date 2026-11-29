package com.codementor.ingestion.internal;

import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Language and role by path conventions (REPOSITORY_PROCESSING.md §3). Content is never executed.
 */
final class LanguageDetector {

  private static final Map<String, String> EXTENSIONS =
      Map.ofEntries(
          Map.entry("java", "java"),
          Map.entry("js", "javascript"),
          Map.entry("mjs", "javascript"),
          Map.entry("cjs", "javascript"),
          Map.entry("jsx", "javascript"),
          Map.entry("ts", "typescript"),
          Map.entry("mts", "typescript"),
          Map.entry("cts", "typescript"),
          Map.entry("tsx", "typescript"),
          Map.entry("kt", "kotlin"),
          Map.entry("kts", "kotlin"),
          Map.entry("groovy", "groovy"),
          Map.entry("gradle", "groovy"),
          Map.entry("scala", "scala"),
          Map.entry("py", "python"),
          Map.entry("rb", "ruby"),
          Map.entry("go", "go"),
          Map.entry("rs", "rust"),
          Map.entry("php", "php"),
          Map.entry("cs", "csharp"),
          Map.entry("c", "c"),
          Map.entry("h", "c"),
          Map.entry("cpp", "cpp"),
          Map.entry("cc", "cpp"),
          Map.entry("hpp", "cpp"),
          Map.entry("swift", "swift"),
          Map.entry("vue", "vue"),
          Map.entry("svelte", "svelte"),
          Map.entry("json", "json"),
          Map.entry("jsonc", "json"),
          Map.entry("yml", "yaml"),
          Map.entry("yaml", "yaml"),
          Map.entry("xml", "xml"),
          Map.entry("toml", "toml"),
          Map.entry("properties", "properties"),
          Map.entry("ini", "ini"),
          Map.entry("md", "markdown"),
          Map.entry("mdx", "markdown"),
          Map.entry("markdown", "markdown"),
          Map.entry("html", "html"),
          Map.entry("htm", "html"),
          Map.entry("css", "css"),
          Map.entry("scss", "scss"),
          Map.entry("sass", "scss"),
          Map.entry("less", "less"),
          Map.entry("sql", "sql"),
          Map.entry("sh", "shell"),
          Map.entry("bash", "shell"),
          Map.entry("zsh", "shell"),
          Map.entry("graphql", "graphql"),
          Map.entry("gql", "graphql"),
          Map.entry("txt", "text"));

  /** Languages whose files count as code (role SOURCE/TEST). */
  static final java.util.Set<String> CODE =
      java.util.Set.of(
          "java",
          "javascript",
          "typescript",
          "kotlin",
          "groovy",
          "scala",
          "python",
          "ruby",
          "go",
          "rust",
          "php",
          "csharp",
          "c",
          "cpp",
          "swift",
          "vue",
          "svelte");

  private static final java.util.Set<String> ASSET_EXTENSIONS =
      java.util.Set.of(
          "png", "jpg", "jpeg", "gif", "svg", "ico", "webp", "bmp", "avif", "woff", "woff2", "ttf",
          "otf", "eot", "mp3", "mp4", "wav", "webm", "mov");

  private LanguageDetector() {}

  static @Nullable String extension(String name) {
    int dot = name.lastIndexOf('.');
    return dot <= 0 || dot == name.length() - 1
        ? null
        : name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  static @Nullable String language(String name, @Nullable String firstLine) {
    String lower = name.toLowerCase(Locale.ROOT);
    if (lower.equals("dockerfile") || lower.startsWith("dockerfile.")) {
      return "dockerfile";
    }
    if (lower.equals("makefile")) {
      return "makefile";
    }
    String ext = extension(name);
    if (ext != null) {
      return EXTENSIONS.get(ext);
    }
    if (firstLine != null && firstLine.startsWith("#!")) {
      if (firstLine.contains("node")) return "javascript";
      if (firstLine.contains("python")) return "python";
      if (firstLine.contains("sh")) return "shell";
    }
    return null;
  }

  static String role(String path, String name, @Nullable String language) {
    String lower = path.toLowerCase(Locale.ROOT);
    String lname = name.toLowerCase(Locale.ROOT);
    String ext = extension(name);
    if (ext != null && ASSET_EXTENSIONS.contains(ext)) {
      return "ASSET";
    }
    if (lname.equals("pom.xml")
        || lname.equals("package.json")
        || lname.startsWith("build.gradle")
        || lname.startsWith("settings.gradle")
        || lname.equals("dockerfile")
        || lname.equals("makefile")
        || lname.equals("tsconfig.json")
        || lname.startsWith("tsconfig.")
        || lname.equals("gradlew")
        || lname.equals("mvnw")
        || lname.endsWith(".lock")
        || lname.equals("package-lock.json")
        || lname.equals("pnpm-lock.yaml")) {
      return "BUILD";
    }
    if ("markdown".equals(language)
        || lower.startsWith("docs/")
        || lower.contains("/docs/")
        || lname.startsWith("readme")
        || lname.startsWith("license")
        || lname.startsWith("changelog")) {
      return "DOCS";
    }
    if (language != null && CODE.contains(language)) {
      boolean test =
          lower.startsWith("src/test/")
              || lower.contains("/src/test/")
              || lower.contains("__tests__/")
              || lower.startsWith("test/")
              || lower.startsWith("tests/")
              || lname.matches(".*\\.(test|spec)\\.[a-z]+$")
              || name.matches(".*(Test|Tests|IT)\\.(java|kt)$");
      return test ? "TEST" : "SOURCE";
    }
    if (language != null
        || lname.startsWith(".env")
        || lname.startsWith(".")
        || ext != null && java.util.Set.of("conf", "cfg", "env").contains(ext)) {
      return "CONFIG";
    }
    return "OTHER";
  }
}
