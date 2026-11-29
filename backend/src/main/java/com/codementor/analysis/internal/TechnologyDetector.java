package com.codementor.analysis.internal;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Technologies and external dependencies from manifests, read as data only
 * (REPOSITORY_PROCESSING.md §5.4, FR-023): {@code pom.xml} (XML with DTDs and external entities
 * disabled), {@code build.gradle(.kts)} (regex, never executed), {@code package.json} (JSON), and
 * marker files. Every technology carries evidence (file + line).
 */
final class TechnologyDetector {

  record ManifestFile(UUID fileId, String path, String text) {}

  record Evidence(UUID fileId, @Nullable Integer line, String detail) {}

  record Technology(
      String name,
      String category,
      @Nullable String version,
      String confidence,
      List<Evidence> evidence) {}

  record Dependency(
      String ecosystem,
      String name,
      @Nullable String version,
      @Nullable String scope,
      UUID manifestFileId,
      @Nullable Integer line) {}

  record Result(List<Technology> technologies, List<Dependency> dependencies) {}

  /** artifact/package → (technology, category). First match wins; order matters. */
  private record Rule(String match, String technology, String category) {}

  private static final List<Rule> MAVEN_RULES =
      List.of(
          new Rule(
              "org.springframework.boot:spring-boot-starter-web", "Spring Web MVC", "FRAMEWORK"),
          new Rule(
              "org.springframework.boot:spring-boot-starter-webflux",
              "Spring WebFlux",
              "FRAMEWORK"),
          new Rule(
              "org.springframework.boot:spring-boot-starter-data-jpa", "Spring Data JPA", "DATA"),
          new Rule(
              "org.springframework.boot:spring-boot-starter-data-mongodb",
              "Spring Data MongoDB",
              "DATA"),
          new Rule(
              "org.springframework.boot:spring-boot-starter-security",
              "Spring Security",
              "FRAMEWORK"),
          new Rule(
              "org.springframework.boot:spring-boot-starter-thymeleaf", "Thymeleaf", "FRAMEWORK"),
          new Rule(
              "org.springframework.boot:spring-boot-starter-validation",
              "Bean Validation",
              "FRAMEWORK"),
          new Rule("org.springframework.boot:spring-boot-starter-test", "JUnit", "TESTING"),
          new Rule("org.junit.jupiter:junit-jupiter", "JUnit", "TESTING"),
          new Rule("junit:junit", "JUnit", "TESTING"),
          new Rule("org.mockito:mockito-core", "Mockito", "TESTING"),
          new Rule("org.testcontainers:", "Testcontainers", "TESTING"),
          new Rule("org.projectlombok:lombok", "Lombok", "TOOLING"),
          new Rule("com.h2database:h2", "H2 Database", "DATA"),
          new Rule("org.postgresql:postgresql", "PostgreSQL", "DATA"),
          new Rule("com.mysql:mysql-connector-j", "MySQL", "DATA"),
          new Rule("mysql:mysql-connector-java", "MySQL", "DATA"),
          new Rule("org.flywaydb:flyway-core", "Flyway", "DATA"),
          new Rule("org.liquibase:liquibase-core", "Liquibase", "DATA"),
          new Rule("org.hibernate", "Hibernate", "DATA"));

  private static final List<Rule> NPM_RULES =
      List.of(
          new Rule("next", "Next.js", "FRAMEWORK"),
          new Rule("react", "React", "FRAMEWORK"),
          new Rule("express", "Express", "FRAMEWORK"),
          new Rule("@nestjs/core", "NestJS", "FRAMEWORK"),
          new Rule("vue", "Vue", "FRAMEWORK"),
          new Rule("typescript", "TypeScript", "LANGUAGE"),
          new Rule("jest", "Jest", "TESTING"),
          new Rule("vitest", "Vitest", "TESTING"),
          new Rule("@playwright/test", "Playwright", "TESTING"),
          new Rule("prisma", "Prisma", "DATA"),
          new Rule("mongoose", "Mongoose", "DATA"),
          new Rule("tailwindcss", "Tailwind CSS", "FRAMEWORK"));

  private static final Pattern GRADLE_DEP =
      Pattern.compile(
          "(?m)^\\s*(implementation|api|compileOnly|runtimeOnly|testImplementation|testRuntimeOnly|annotationProcessor)\\s*\\(?\\s*['\"]([^:'\"]+):([^:'\"]+)(?::([^'\"]+))?['\"]");
  private static final Pattern GRADLE_BOOT_PLUGIN =
      Pattern.compile(
          "(?m)id\\s*\\(?\\s*['\"]org\\.springframework\\.boot['\"]\\s*\\)?\\s*version\\s*['\"]([^'\"]+)['\"]");

  private final JsonMapper json;
  private final Map<String, Technology> technologies = new LinkedHashMap<>();
  private final List<Dependency> dependencies = new ArrayList<>();

  TechnologyDetector(JsonMapper json) {
    this.json = json;
  }

  Result detect(List<ManifestFile> manifests, Map<String, Integer> sourceFilesByLanguage) {
    for (ManifestFile m : manifests) {
      String name = m.path().substring(m.path().lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
      try {
        switch (name) {
          case "pom.xml" -> pom(m);
          case "build.gradle", "build.gradle.kts" -> gradle(m);
          case "package.json" -> packageJson(m);
          case "dockerfile" ->
              add("Docker", "TOOLING", null, "HIGH", new Evidence(m.fileId(), 1, "Dockerfile"));
          case "docker-compose.yml", "docker-compose.yaml", "compose.yml", "compose.yaml" ->
              add("Docker Compose", "TOOLING", null, "HIGH", new Evidence(m.fileId(), 1, name));
          case "tsconfig.json" ->
              add(
                  "TypeScript",
                  "LANGUAGE",
                  null,
                  "MEDIUM",
                  new Evidence(m.fileId(), 1, "tsconfig.json"));
          default -> {}
        }
      } catch (RuntimeException e) {
        // a malformed manifest is data we can't read; it never fails analysis
      }
    }
    if (sourceFilesByLanguage.getOrDefault("java", 0) > 0 && !technologies.containsKey("Java")) {
      add("Java", "LANGUAGE", null, "HIGH", null);
    }
    if (sourceFilesByLanguage.getOrDefault("typescript", 0) > 0
        && !technologies.containsKey("TypeScript")) {
      add("TypeScript", "LANGUAGE", null, "HIGH", null);
    }
    if (sourceFilesByLanguage.getOrDefault("javascript", 0) > 0
        && !technologies.containsKey("JavaScript")) {
      add("JavaScript", "LANGUAGE", null, "HIGH", null);
    }
    return new Result(List.copyOf(technologies.values()), List.copyOf(dependencies));
  }

  // ------------------------------------------------------------------ Maven

  private void pom(ManifestFile m) throws RuntimeException {
    Document doc = parseXml(m.text());
    Element project = doc.getDocumentElement();
    add("Maven", "BUILD", null, "HIGH", new Evidence(m.fileId(), 1, "pom.xml"));
    Element parent = child(project, "parent");
    Map<String, String> props = properties(project);
    if (parent != null) {
      String g = text(parent, "groupId"),
          a = text(parent, "artifactId"),
          v = text(parent, "version");
      if ("org.springframework.boot".equals(g) && "spring-boot-starter-parent".equals(a)) {
        add(
            "Spring Boot",
            "FRAMEWORK",
            v,
            "HIGH",
            new Evidence(
                m.fileId(),
                lineOf(m.text(), "<artifactId>spring-boot-starter-parent</artifactId>"),
                "parent spring-boot-starter-parent " + v));
      }
    }
    String javaVersion =
        props.getOrDefault(
            "java.version",
            props.getOrDefault("maven.compiler.release", props.get("maven.compiler.source")));
    if (javaVersion != null) {
      String key =
          props.containsKey("java.version")
              ? "<java.version>"
              : props.containsKey("maven.compiler.release")
                  ? "<maven.compiler.release>"
                  : "<maven.compiler.source>";
      add(
          "Java",
          "LANGUAGE",
          javaVersion,
          "HIGH",
          new Evidence(m.fileId(), lineOf(m.text(), key), "Java " + javaVersion));
    }
    Element deps = child(project, "dependencies");
    if (deps == null) return;
    NodeList list = deps.getElementsByTagName("dependency");
    for (int i = 0; i < list.getLength(); i++) {
      Element d = (Element) list.item(i);
      if (d.getParentNode() != deps) continue;
      String g = text(d, "groupId"), a = text(d, "artifactId");
      if (g == null || a == null) continue;
      String version = resolveProperty(text(d, "version"), props);
      String scope = text(d, "scope");
      Integer line = lineOf(m.text(), "<artifactId>" + a + "</artifactId>");
      dependencies.add(new Dependency("MAVEN", g + ":" + a, version, scope, m.fileId(), line));
      String coordinate = g + ":" + a;
      if (coordinate.startsWith("org.springframework.boot:spring-boot-starter")
          && !technologies.containsKey("Spring Boot")) {
        add(
            "Spring Boot",
            "FRAMEWORK",
            null,
            "MEDIUM",
            new Evidence(m.fileId(), line, "dependency " + a));
      }
      for (Rule r : MAVEN_RULES) {
        if (coordinate.equals(r.match())
            || (r.match().endsWith(":") && coordinate.startsWith(r.match()))
            || (!r.match().contains(":") && g.startsWith(r.match()))) {
          add(
              r.technology(),
              r.category(),
              version,
              "HIGH",
              new Evidence(m.fileId(), line, "dependency " + a));
          break;
        }
      }
    }
  }

  private static Document parseXml(String text) {
    try {
      DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
      // Untrusted XML: no DTDs, no external entities (XXE).
      f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      f.setFeature("http://xml.org/sax/features/external-general-entities", false);
      f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      f.setXIncludeAware(false);
      f.setExpandEntityReferences(false);
      f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      DocumentBuilder b = f.newDocumentBuilder();
      b.setErrorHandler(null);
      return b.parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalArgumentException("unreadable pom.xml", e);
    }
  }

  private static Map<String, String> properties(Element project) {
    Map<String, String> props = new LinkedHashMap<>();
    Element p = child(project, "properties");
    if (p != null) {
      NodeList children = p.getChildNodes();
      for (int i = 0; i < children.getLength(); i++) {
        if (children.item(i) instanceof Element e)
          props.put(e.getTagName(), e.getTextContent().strip());
      }
    }
    return props;
  }

  private static @Nullable String resolveProperty(
      @Nullable String value, Map<String, String> props) {
    if (value != null && value.startsWith("${") && value.endsWith("}")) {
      return props.get(value.substring(2, value.length() - 1));
    }
    return value;
  }

  private static @Nullable Element child(Element parent, String tag) {
    NodeList children = parent.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node n = children.item(i);
      if (n instanceof Element e && e.getTagName().equals(tag)) return e;
    }
    return null;
  }

  private static @Nullable String text(Element parent, String tag) {
    Element e = child(parent, tag);
    return e == null ? null : e.getTextContent().strip();
  }

  // ------------------------------------------------------------------ Gradle

  private void gradle(ManifestFile m) {
    add(
        "Gradle",
        "BUILD",
        null,
        "HIGH",
        new Evidence(m.fileId(), 1, m.path().substring(m.path().lastIndexOf('/') + 1)));
    Matcher boot = GRADLE_BOOT_PLUGIN.matcher(m.text());
    if (boot.find()) {
      add(
          "Spring Boot",
          "FRAMEWORK",
          boot.group(1),
          "HIGH",
          new Evidence(
              m.fileId(),
              lineAt(m.text(), boot.start()),
              "plugin org.springframework.boot " + boot.group(1)));
    }
    Matcher d = GRADLE_DEP.matcher(m.text());
    while (d.find()) {
      String g = d.group(2), a = d.group(3), v = d.group(4);
      int line = lineAt(m.text(), d.start(2));
      dependencies.add(new Dependency("GRADLE", g + ":" + a, v, d.group(1), m.fileId(), line));
      String coordinate = g + ":" + a;
      for (Rule r : MAVEN_RULES) {
        if (coordinate.equals(r.match())
            || (r.match().endsWith(":") && coordinate.startsWith(r.match()))
            || (!r.match().contains(":") && g.startsWith(r.match()))) {
          add(
              r.technology(),
              r.category(),
              v,
              "HIGH",
              new Evidence(m.fileId(), line, "dependency " + a));
          break;
        }
      }
    }
  }

  // ------------------------------------------------------------------ npm

  private void packageJson(ManifestFile m) {
    JsonNode root = json.readTree(m.text());
    add("npm", "BUILD", null, "MEDIUM", new Evidence(m.fileId(), 1, "package.json"));
    for (String section : List.of("dependencies", "devDependencies", "peerDependencies")) {
      JsonNode deps = root.path(section);
      for (Map.Entry<String, JsonNode> e : deps.properties()) {
        String name = e.getKey();
        String version = e.getValue().asString("");
        Integer line = lineOf(m.text(), "\"" + name + "\"");
        dependencies.add(new Dependency("NPM", name, version, section, m.fileId(), line));
        for (Rule r : NPM_RULES) {
          if (name.equals(r.match())) {
            add(
                r.technology(),
                r.category(),
                version.replaceAll("^[\\^~>=< ]+", ""),
                "HIGH",
                new Evidence(m.fileId(), line, section + " " + name));
            break;
          }
        }
      }
    }
  }

  // ------------------------------------------------------------------ helpers

  private void add(
      String name,
      String category,
      @Nullable String version,
      String confidence,
      @Nullable Evidence evidence) {
    Technology existing = technologies.get(name);
    List<Evidence> ev = new ArrayList<>(existing == null ? List.of() : existing.evidence());
    if (evidence != null && ev.size() < 5) ev.add(evidence);
    String v = existing != null && existing.version() != null ? existing.version() : version;
    String c = existing != null && existing.confidence().equals("HIGH") ? "HIGH" : confidence;
    technologies.put(name, new Technology(name, category, v, c, List.copyOf(ev)));
  }

  static @Nullable Integer lineOf(String text, String needle) {
    int i = text.indexOf(needle);
    return i < 0 ? null : lineAt(text, i);
  }

  static int lineAt(String text, int offset) {
    int line = 1;
    for (int i = 0; i < offset && i < text.length(); i++) {
      if (text.charAt(i) == '\n') line++;
    }
    return line;
  }
}
