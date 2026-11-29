package com.codementor.analysis.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.analysis.internal.Facts.AnalyzedFile;
import com.codementor.analysis.internal.Facts.RelationRow;
import com.codementor.analysis.internal.Facts.Resolved;
import com.codementor.analysis.internal.Facts.SymbolRow;
import com.codementor.codeintel.CodeModel.SourceFile;
import com.codementor.codeintel.internal.JavaAnalyzer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Resolution rules with confidence (REPOSITORY_PROCESSING.md §5; P4-07, P4-08), technologies,
 * module graph.
 */
class ResolverAndFactsTest {

  final JavaAnalyzer analyzer = new JavaAnalyzer();

  Resolved resolve(String... pathAndCode) {
    List<AnalyzedFile> files = new ArrayList<>();
    for (int i = 0; i < pathAndCode.length; i += 2) {
      files.add(
          new AnalyzedFile(
              UUID.randomUUID(),
              pathAndCode[i],
              "java",
              "SOURCE",
              analyzer.analyze(new SourceFile(pathAndCode[i], "java", pathAndCode[i + 1]))));
    }
    return new JavaResolver(files).resolve();
  }

  static String describe(Resolved r, RelationRow rel) {
    Map<UUID, String> names = new java.util.HashMap<>();
    for (SymbolRow s : r.symbols()) names.put(s.id(), s.decl().qualifiedName());
    String target =
        rel.toSymbolId() != null
            ? names.get(rel.toSymbolId())
            : !rel.candidates().isEmpty()
                ? "one of " + rel.candidates().stream().map(names::get).sorted().toList()
                : "external " + rel.toExternal();
    return names.get(rel.fromSymbolId())
        + " "
        + rel.kind()
        + " "
        + rel.confidence()
        + " -> "
        + target;
  }

  static List<String> calls(Resolved r) {
    return r.relations().stream()
        .filter(x -> x.kind().equals("CALLS"))
        .map(x -> describe(r, x))
        .toList();
  }

  @Test
  void overloadsWithTheSameArityAreAmbiguousNotGuessed() {
    Resolved r =
        resolve(
            "a/Svc.java",
            "package a; class Svc { void log(String s){} void log(int i){} void log(){} void run(){ log(\"x\"); log(); } }");
    assertThat(calls(r))
        .containsExactlyInAnyOrder(
            "a.Svc#run() CALLS AMBIGUOUS -> one of [a.Svc#log(String), a.Svc#log(int)]",
            "a.Svc#run() CALLS EXACT -> a.Svc#log()");
  }

  @Test
  void interfaceReceiversTargetTheInterfaceMethodAndInheritedMethodsResolve() {
    Resolved r =
        resolve(
            "a/Repo.java", "package a; public interface Repo { void store(Object o); }",
            "a/Base.java", "package a; public abstract class Base { protected void audit() {} }",
            "a/Svc.java",
                "package a; class Svc extends Base { private final Repo repo; Svc(Repo repo){this.repo=repo;} void go(){ repo.store(1); audit(); this.audit(); } }");
    assertThat(calls(r))
        .contains(
            "a.Svc#go() CALLS NAME_MATCH -> a.Repo#store(Object)",
            "a.Svc#go() CALLS EXACT -> a.Base#audit()");
    assertThat(r.relations())
        .filteredOn(x -> x.kind().equals("EXTENDS"))
        .singleElement()
        .satisfies(x -> assertThat(describe(r, x)).isEqualTo("a.Svc EXTENDS EXACT -> a.Base"));
  }

  @Test
  void varReceiversAndChainsStayUnresolved() {
    Resolved r =
        resolve(
            "a/T.java",
                "package a; public class T { public void x(){} public T self(){ return this; } }",
            "a/U.java",
                "package a; class U { void m(){ var t = new T(); t.x(); new T().self().x(); T typed = new T(); typed.x(); } }");
    List<String> c = calls(r);
    assertThat(c).contains("a.U#m() CALLS NAME_MATCH -> a.T#x()"); // typed
    assertThat(c)
        .filteredOn(s -> s.contains("UNRESOLVED"))
        .hasSize(3); // var t.x(), chain .self(), chain .x()
  }

  @Test
  void importsResolveSingleOnDemandSamePackageAndExternal() {
    Resolved r =
        resolve(
            "p/model/Pet.java", "package p.model; public class Pet {}",
            "p/model/Tag.java", "package p.model; public class Tag {}",
            "p/svc/A.java",
                "package p.svc; import p.model.Pet; import java.util.List; class A { Pet pet; List<Pet> pets; B b; }",
            "p/svc/B.java", "package p.svc; import p.model.*; class B { Tag tag; }");
    List<String> fields =
        r.relations().stream()
            .filter(x -> x.kind().equals("HAS_FIELD_OF_TYPE"))
            .map(x -> describe(r, x))
            .toList();
    assertThat(fields)
        .contains(
            "p.svc.A#pet HAS_FIELD_OF_TYPE EXACT -> p.model.Pet",
            "p.svc.A#pets HAS_FIELD_OF_TYPE UNRESOLVED -> external java.util.List",
            "p.svc.A#b HAS_FIELD_OF_TYPE EXACT -> p.svc.B",
            "p.svc.B#tag HAS_FIELD_OF_TYPE EXACT -> p.model.Tag");
    assertThat(r.dependencies())
        .extracting(d -> d.specifier() + " " + d.resolution())
        .contains("p.model.Pet RESOLVED", "java.util.List EXTERNAL", "p.model.* RESOLVED");
  }

  @Test
  void manifestsAreParsedSafely() {
    UUID pom = UUID.randomUUID();
    String xxe =
        """
        <?xml version="1.0"?>
        <!DOCTYPE project [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
        <project><artifactId>&xxe;</artifactId></project>
        """;
    var result =
        new TechnologyDetector(JsonMapper.builder().build())
            .detect(List.of(new TechnologyDetector.ManifestFile(pom, "pom.xml", xxe)), Map.of());
    assertThat(result.technologies()).isEmpty(); // DOCTYPE refused: nothing read, nothing resolved
    var gradle =
        new TechnologyDetector(JsonMapper.builder().build())
            .detect(
                List.of(
                    new TechnologyDetector.ManifestFile(
                        UUID.randomUUID(),
                        "build.gradle",
                        "plugins { id 'org.springframework.boot' version '3.3.0' }\ndependencies {\n  implementation 'org.springframework.boot:spring-boot-starter-data-jpa'\n  testImplementation 'org.junit.jupiter:junit-jupiter:5.10.0'\n}\n")),
                Map.of("java", 3));
    assertThat(gradle.technologies())
        .extracting(t -> t.name() + ":" + t.version())
        .contains(
            "Spring Boot:3.3.0",
            "Spring Data JPA:null",
            "JUnit:5.10.0",
            "Gradle:null",
            "Java:null");
    var npm =
        new TechnologyDetector(JsonMapper.builder().build())
            .detect(
                List.of(
                    new TechnologyDetector.ManifestFile(
                        UUID.randomUUID(),
                        "package.json",
                        "{\"dependencies\":{\"next\":\"^15.1.0\",\"react\":\"19.0.0\"},\"devDependencies\":{\"typescript\":\"~5.6.2\"}}")),
                Map.of());
    assertThat(npm.technologies())
        .extracting(t -> t.name() + ":" + t.version())
        .contains("Next.js:15.1.0", "React:19.0.0", "TypeScript:5.6.2");
  }

  @Test
  void moduleGraphCollapsesPackagesAndRanksCentralModules() {
    UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), t = UUID.randomUUID();
    var graph =
        ModuleGraph.build(
            List.of(
                new ModuleGraph.FileInfo(
                    a, "com.x.app.web.api", 10, List.of("REST_CONTROLLER"), false),
                new ModuleGraph.FileInfo(
                    b, "com.x.app.service", 20, List.of("SPRING_SERVICE"), false),
                new ModuleGraph.FileInfo(c, "com.x.app.repo", 5, List.of(), false),
                new ModuleGraph.FileInfo(t, "com.x.app.service", 5, List.of(), true)),
            List.of(new UUID[] {a, b}, new UUID[] {a, b}, new UUID[] {b, c}, new UUID[] {t, b}),
            1);
    assertThat(graph.nodes())
        .extracting(n -> n.key() + " " + n.layer())
        .containsExactly(
            "com.x.app.repo REPOSITORY", "com.x.app.service SERVICE", "com.x.app.web CONTROLLER");
    assertThat(graph.edges())
        .extracting(e -> e.from() + ">" + e.to() + " x" + e.weight())
        .containsExactly(
            "com.x.app.service>com.x.app.repo x1", "com.x.app.web>com.x.app.service x2");
    var repo = graph.nodes().getFirst();
    assertThat(repo.centrality())
        .isGreaterThan(graph.nodes().get(2).centrality()); // sink ranks above the source
    assertThat(graph.moduleOfFile())
        .doesNotContainKey(t); // tests stay out of the architecture graph
  }
}
