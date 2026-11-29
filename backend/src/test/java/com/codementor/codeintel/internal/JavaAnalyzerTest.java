package com.codementor.codeintel.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.codeintel.Analyzers;
import com.codementor.codeintel.CodeModel.FileAnalysis;
import com.codementor.codeintel.CodeModel.ReferenceDecl;
import com.codementor.codeintel.CodeModel.RouteDecl;
import com.codementor.codeintel.CodeModel.SourceFile;
import com.codementor.codeintel.CodeModel.SymbolDecl;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Construct-level tests of the Java analyzer (REPOSITORY_PROCESSING.md §4.2; P4-03, P4-04, P4-05).
 */
class JavaAnalyzerTest {

  final JavaAnalyzer analyzer = new JavaAnalyzer();

  FileAnalysis analyze(String code) {
    return analyzer.analyze(new SourceFile("src/main/java/com/acme/X.java", "java", code));
  }

  static SymbolDecl symbol(FileAnalysis a, String qn) {
    return a.symbols().stream()
        .filter(s -> s.qualifiedName().equals(qn))
        .findFirst()
        .orElseThrow(() ->
            new AssertionError(
                "no "
                    + qn
                    + " in "
                    + a.symbols().stream().map(SymbolDecl::qualifiedName).toList()));
  }

  static List<ReferenceDecl> refs(FileAnalysis a, String kind) {
    return a.references().stream().filter(r -> r.kind().equals(kind)).toList();
  }

  @Test
  void typesMembersAndLineRanges() {
    FileAnalysis a =
        analyze(
            """
            package com.acme.pet;

            import java.util.List;
            import com.acme.owner.*;
            import static java.util.Objects.requireNonNull;

            /** Pets in the shop. Second sentence. */
            public class Pet<T extends Comparable<T>> extends BaseEntity implements Named, Comparable<Pet<T>> {
              private String name;
              private final List<Visit> visits = new ArrayList<>();

              public Pet(String name) { this.name = name; }

              public String getName() { return name; }

              static class Tag { int weight; }

              enum Kind { DOG, CAT }

              record Weight(double kg, String unit) {}
            }
            """);
    assertThat(a.parseStatus()).isEqualTo("PARSED");
    assertThat(a.fileFacts()).containsEntry("package", "com.acme.pet");
    assertThat(a.imports())
        .extracting(i -> i.specifier() + ":" + i.kind())
        .containsExactly(
            "java.util.List:SINGLE",
            "com.acme.owner:ON_DEMAND",
            "java.util.Objects.requireNonNull:STATIC");
    SymbolDecl pet = symbol(a, "com.acme.pet.Pet");
    assertThat(pet.kind()).isEqualTo("CLASS");
    assertThat(pet.startLine()).isEqualTo(8);
    assertThat(pet.endLine()).isEqualTo(21);
    assertThat(pet.doc()).startsWith("Pets in the shop.");
    assertThat(pet.signature()).contains("extends BaseEntity").contains("implements Named");
    assertThat(symbol(a, "com.acme.pet.Pet#name").declaredType()).isEqualTo("String");
    assertThat(symbol(a, "com.acme.pet.Pet#Pet(String)").kind()).isEqualTo("CONSTRUCTOR");
    assertThat(symbol(a, "com.acme.pet.Pet#getName()").declaredType()).isEqualTo("String");
    assertThat(symbol(a, "com.acme.pet.Pet.Tag").kind()).isEqualTo("CLASS");
    assertThat(symbol(a, "com.acme.pet.Pet.Kind").kind()).isEqualTo("ENUM");
    assertThat(symbol(a, "com.acme.pet.Pet.Kind#DOG").kind()).isEqualTo("ENUM_CONSTANT");
    assertThat(symbol(a, "com.acme.pet.Pet.Weight").kind()).isEqualTo("RECORD");
    assertThat(symbol(a, "com.acme.pet.Pet.Weight#kg").kind()).isEqualTo("FIELD");
    assertThat(symbol(a, "com.acme.pet.Pet.Tag").parentLocalId()).isEqualTo(pet.localId());
    assertThat(refs(a, "EXTENDS")).extracting(ReferenceDecl::target).containsExactly("BaseEntity");
    assertThat(refs(a, "IMPLEMENTS"))
        .extracting(ReferenceDecl::target)
        .containsExactly("Named", "Comparable");
    assertThat(refs(a, "HAS_FIELD_OF_TYPE"))
        .extracting(ReferenceDecl::target)
        .contains("List", "Visit", "String");
    assertThat(refs(a, "INSTANTIATES")).extracting(ReferenceDecl::target).contains("ArrayList");
  }

  @Test
  void springStereotypesRoutesAndInjection() {
    FileAnalysis a =
        analyze(
            """
            package com.acme.web;

            @RestController
            @RequestMapping("/api/owners")
            public class OwnerController {
              private final OwnerService owners;
              @Autowired private Clock clock;

              public OwnerController(OwnerService owners) { this.owners = owners; }

              @GetMapping("/{id}")
              public OwnerDto get(@PathVariable Long id) { return owners.find(id); }

              @PostMapping
              @Transactional
              public OwnerDto create(@Valid @RequestBody OwnerDto dto) { return owners.save(dto); }

              @RequestMapping(value = {"/a", "/b"}, method = RequestMethod.PUT)
              public void both() {}

              @DeleteMapping(PATH)
              public void constant() {}

              @PatchMapping(Paths.OTHER)
              public void dynamic() {}

              static final String PATH = "/by-constant";
            }
            """);
    assertThat(symbol(a, "com.acme.web.OwnerController").roles())
        .containsExactly("REST_CONTROLLER");
    assertThat(a.routes())
        .extracting(r -> r.httpMethod() + " " + r.path())
        .containsExactly(
            "GET /api/owners/{id}",
            "POST /api/owners",
            "PUT /api/owners/a",
            "PUT /api/owners/b",
            "DELETE /api/owners/by-constant",
            "PATCH <dynamic>");
    assertThat(refs(a, "INJECTS"))
        .extracting(ReferenceDecl::target)
        .containsExactlyInAnyOrder("OwnerService", "Clock");
    SymbolDecl create = symbol(a, "com.acme.web.OwnerController#create(OwnerDto)");
    assertThat(create.roles()).contains("TRANSACTIONAL", "REQUEST_HANDLER");
    assertThat(create.annotations())
        .extracting(x -> x.name())
        .containsExactly("PostMapping", "Transactional");
    ReferenceDecl call =
        refs(a, "CALLS").stream().filter(r -> r.target().equals("find")).findFirst().orElseThrow();
    assertThat(call.hints())
        .containsEntry("receiver", "variable")
        .containsEntry("receiverType", "OwnerService");
    assertThat(call.arity()).isEqualTo(1);
  }

  @Test
  void jpaSpringDataBeansAndLombok() {
    FileAnalysis entity =
        analyze(
            """
            package com.acme.model;
            @Entity @Data
            public class Owner {
              @Id private Long id;
              private String lastName;
              @OneToMany(mappedBy = "owner") private List<Pet> pets;
            }
            """);
    assertThat(symbol(entity, "com.acme.model.Owner").roles()).contains("ENTITY");
    assertThat(refs(entity, "MAPS_ENTITY"))
        .singleElement()
        .satisfies(r -> {
          assertThat(r.target()).isEqualTo("Pet");
          assertThat(r.hints()).containsEntry("relation", "OneToMany");
        });
    SymbolDecl getter = symbol(entity, "com.acme.model.Owner#getLastName()");
    assertThat(getter.synthetic()).isTrue();
    assertThat(getter.startLine()).isEqualTo(2); // the @Data line is the evidence
    assertThat(symbol(entity, "com.acme.model.Owner#setPets(List<Pet>)").synthetic()).isTrue();

    FileAnalysis repo =
        analyze(
            """
            package com.acme.repo;
            public interface OwnerRepository extends JpaRepository<Owner, Long> {
              List<Owner> findByLastName(String lastName);
            }
            """);
    assertThat(symbol(repo, "com.acme.repo.OwnerRepository").roles())
        .containsExactly("SPRING_DATA_REPOSITORY");
    assertThat(refs(repo, "REPOSITORY_FOR"))
        .extracting(ReferenceDecl::target)
        .containsExactly("Owner");

    FileAnalysis config =
        analyze(
            """
            package com.acme.config;
            @Configuration
            class AppConfig {
              @Bean Clock clock() { return Clock.systemUTC(); }
            }
            """);
    assertThat(refs(config, "PROVIDES_BEAN"))
        .extracting(ReferenceDecl::target)
        .containsExactly("Clock");

    FileAnalysis service =
        analyze(
            """
            package com.acme.svc;
            @Service @RequiredArgsConstructor
            public class PetService {
              private final PetRepository pets;
              private final Clock clock;
              private int counter;
            }
            """);
    assertThat(refs(service, "INJECTS"))
        .extracting(ReferenceDecl::target)
        .containsExactly("PetRepository", "Clock");
    assertThat(
            symbol(service, "com.acme.svc.PetService#PetService(PetRepository,Clock)").synthetic())
        .isTrue();
  }

  @Test
  void callReceiversFollowDeclaredTypesOnly() {
    FileAnalysis a =
        analyze(
            """
            package com.acme;
            class Calls {
              private Repo repo;
              void run(Helper helper) {
                var inferred = new Thing();
                Local local = new Local();
                helper.help(1, 2);
                repo.save(x);
                this.run(null);
                run(null);
                local.go();
                inferred.go();
                Util.format("x");
                repo.find().stream().count();
              }
            }
            """);
    List<ReferenceDecl> calls = refs(a, "CALLS");
    assertThat(calls)
        .filteredOn(r -> r.target().equals("help"))
        .singleElement()
        .satisfies(r -> assertThat(r.hints()).containsEntry("receiverType", "Helper"));
    assertThat(calls)
        .filteredOn(r -> r.target().equals("save"))
        .singleElement()
        .satisfies(r -> assertThat(r.hints()).containsEntry("receiverType", "Repo"));
    assertThat(calls)
        .filteredOn(r -> r.target().equals("run"))
        .extracting(r -> r.hints().get("receiver"))
        .containsExactlyInAnyOrder("this", "none");
    assertThat(calls)
        .filteredOn(r -> r.target().equals("go"))
        .extracting(r -> r.hints().get("receiverType"))
        .containsExactlyInAnyOrder("Local", null); // `var` stays unresolved
    assertThat(calls)
        .filteredOn(r -> r.target().equals("format"))
        .singleElement()
        .satisfies(r ->
            assertThat(r.hints())
                .containsEntry("receiver", "type")
                .containsEntry("receiverType", "Util"));
    assertThat(calls)
        .filteredOn(r -> r.target().equals("count"))
        .singleElement()
        .satisfies(r -> assertThat(r.hints()).containsEntry("receiver", "expression"));
  }

  @Test
  void mainMethodsAndComplexity() {
    FileAnalysis a =
        analyze(
            """
            package com.acme;
            @SpringBootApplication
            public class App {
              public static void main(String[] args) { SpringApplication.run(App.class, args); }
              int branchy(int x) {
                if (x > 0 && x < 10) { return 1; }
                for (int i = 0; i < x; i++) { if (i == 3) break; }
                return x > 5 ? 2 : 3;
              }
            }
            """);
    assertThat(symbol(a, "com.acme.App").roles()).containsExactly("SPRING_BOOT_APP");
    assertThat(symbol(a, "com.acme.App#main(String[])").roles()).contains("MAIN_METHOD");
    assertThat(symbol(a, "com.acme.App#branchy(int)").complexity())
        .isEqualTo(6); // 1 + if + && + for + if + ?:
  }

  @Test
  void brokenSyntaxYieldsDiagnosticsNotExceptions() {
    FileAnalysis a = analyze("package com.acme;\nclass Broken {\n  void x( {\n}\n");
    assertThat(a.diagnostics()).isNotEmpty();
    assertThat(a.diagnostics().getFirst().code()).isEqualTo("PARSE_ERROR");
    assertThat(a.parseStatus()).isIn("PARTIAL", "FAILED");
  }

  @Test
  void outputIsDeterministic() {
    String code =
        "package a; @Service class S { private final R r; S(R r){this.r=r;} void m(){ r.x(); new T(); } }";
    assertThat(analyze(code)).isEqualTo(analyze(code)); // AC-INT-08 at the analyzer level
  }

  @Test
  void registryGuardsTimeoutsAndUnknownLanguages() {
    Analyzers analyzers = new Analyzers(List.of(analyzer));
    try {
      assertThat(analyzers.analyze(new SourceFile("a.rb", "ruby", "puts 1")).parseStatus())
          .isEqualTo("NOT_APPLICABLE");
      assertThat(
              analyzers
                  .analyze(
                      new SourceFile("big.java", "java", "x".repeat(Analyzers.MAX_FILE_CHARS + 1)))
                  .parseStatus())
          .isEqualTo("SKIPPED");
      Analyzers slow =
          new Analyzers(
              List.of(
                  new com.codementor.codeintel.LanguageAnalyzer() {
                    public java.util.Set<String> languages() {
                      return java.util.Set.of("slow");
                    }

                    public String version() {
                      return "1";
                    }

                    public FileAnalysis analyze(SourceFile f) {
                      try {
                        Thread.sleep(20_000);
                      } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                      }
                      return null;
                    }
                  }));
      FileAnalysis timedOut = slow.analyze(new SourceFile("s", "slow", ""));
      assertThat(timedOut.parseStatus()).isEqualTo("TIMEOUT");
      assertThat(timedOut.diagnostics().getFirst().code()).isEqualTo("PARSE_TIMEOUT");
      slow.destroy();
    } finally {
      analyzers.destroy();
    }
    assertThat(Optional.of(analyzer.version())).contains(JavaAnalyzer.VERSION);
  }

  @Test
  void routeDeclsCarryTheHandler() {
    FileAnalysis a =
        analyze(
            "package a; @RestController class C { @GetMapping(\"/x\") String x() { return \"\"; } }");
    RouteDecl r = a.routes().getFirst();
    assertThat(symbol(a, "a.C#x()").localId()).isEqualTo(r.handlerLocalId());
    assertThat(r.framework()).isEqualTo("SPRING_MVC");
  }
}
