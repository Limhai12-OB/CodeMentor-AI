package com.codementor.codeintel.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.codeintel.Mutations.Mutation;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ASSESSMENT_ENGINE §4.4 (P8-02): each operator produces exactly the expected single-line change.
 */
class MutationsTest {

  final DefaultMutations mutations = new DefaultMutations();

  static final String JAVA =
      """
      package a;

      @Service
      class PetService {
        @Transactional
        public Pet addPet(Long ownerId, Pet pet) {
          if (pet == null) throw new IllegalArgumentException("pet");
          for (int i = 0; i < pets.size(); i++) {
            if (pets.get(i).name().equals(pet.name())) return pets.get(i);
          }
          @Column(nullable = false) String tag = "x";
          return repo.save(pet);
        }
      }
      """;

  List<Mutation> of(String operator, String path, String source) {
    return mutations.candidates(path, source, 1, 999).stream()
        .filter(m -> m.operator().equals(operator))
        .toList();
  }

  @Test
  void javaOperators() {
    Mutation annotation = of("REMOVE_ANNOTATION", "A.java", JAVA).getFirst();
    assertThat(annotation.line()).isEqualTo(5);
    assertThat(annotation.after()).isEmpty();
    assertThat(of("REMOVE_ANNOTATION", "A.java", JAVA))
        .extracting(Mutation::description)
        .containsExactly("Removes the @Transactional annotation", "Removes the @Column annotation");
    assertThat(of("REMOVE_ANNOTATION", "A.java", JAVA).get(1).after())
        .isEqualTo("    String tag = \"x\";");

    Mutation guard = of("REMOVE_NULL_CHECK", "A.java", JAVA).getFirst();
    assertThat(guard.line()).isEqualTo(7);
    assertThat(guard.after()).isEmpty();

    assertThat(of("NEGATE_CONDITION", "A.java", JAVA))
        .singleElement()
        .satisfies(m -> {
          assertThat(m.line()).isEqualTo(7);
          assertThat(m.after())
              .isEqualTo("    if (pet != null) throw new IllegalArgumentException(\"pet\");");
        });
    assertThat(of("BOUNDARY_SHIFT", "A.java", JAVA))
        .singleElement()
        .satisfies(
            m -> assertThat(m.after()).isEqualTo("    for (int i = 0; i <= pets.size(); i++) {"));
    assertThat(of("EQUALS_TO_IDENTITY", "A.java", JAVA))
        .singleElement()
        .satisfies(m ->
            assertThat(m.after())
                .isEqualTo("      if (pets.get(i).name() == pet.name()) return pets.get(i);"));
    // Only lines inside the requested range.
    assertThat(mutations.candidates("A.java", JAVA, 8, 9))
        .extracting(Mutation::line)
        .allMatch(l -> l >= 8 && l <= 9);
  }

  @Test
  void javaScriptAndReactOperators() {
    String js =
        """
        async function create(req, res, next) {
          const todo = await store.add(req.body);
          if (todo.done === true) next();
          next();
        }
        function useItems(items, setItems, x) {
          useEffect(() => load(id, page), [id, page]);
          setItems([...items, x]);
        }
        """;
    assertThat(of("REMOVE_AWAIT", "a.js", js))
        .singleElement()
        .satisfies(m -> assertThat(m.after()).isEqualTo("  const todo = store.add(req.body);"));
    assertThat(of("STRICT_TO_LOOSE_EQUALITY", "a.js", js))
        .singleElement()
        .satisfies(m -> assertThat(m.after()).isEqualTo("  if (todo.done == true) next();"));
    // Only a standalone next(); statement is removed (not the one inside the if).
    assertThat(of("REMOVE_NEXT_CALL", "a.js", js))
        .singleElement()
        .satisfies(m -> {
          assertThat(m.line()).isEqualTo(4);
          assertThat(m.after()).isEmpty();
        });
    assertThat(of("REMOVE_EFFECT_DEPENDENCY", "a.js", js))
        .singleElement()
        .satisfies(
            m -> assertThat(m.after()).isEqualTo("  useEffect(() => load(id, page), [id]);"));
    assertThat(of("MUTATE_STATE_DIRECTLY", "a.js", js))
        .singleElement()
        .satisfies(m -> assertThat(m.after()).isEqualTo("  items.push(x);"));
  }

  @Test
  void typeScriptAndUnknownLanguages() {
    String ts =
        "export async function load(id: string): Promise<void> {\n  await fetchPost(id);\n}\n";
    assertThat(of("REMOVE_AWAIT", "a.ts", ts))
        .singleElement()
        .satisfies(m -> assertThat(m.after()).isEqualTo("  fetchPost(id);"));
    assertThat(mutations.candidates("a.py", "x = 1", 1, 9)).isEmpty();
    assertThat(mutations.candidates("A.java", "class {{{", 1, 9)).isEmpty();
  }
}
