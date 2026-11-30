package com.codementor.learning.internal;

import com.codementor.learning.internal.CandidateBuilder.Anchor;
import com.codementor.learning.internal.CandidateBuilder.Candidate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Deterministic validation and repair of model output for learning paths (LESSON_GENERATION.md
 * §3.1–3.2; FR-053–FR-057). Pure: no I/O, so every rule is unit-tested. The model proposes
 * structure and wording; this class guarantees the invariants (known concepts only, each once,
 * valid anchors or a "General concept" label, clamped difficulty and time, an acyclic prerequisite
 * graph that the order respects, personalisation).
 */
final class PathPlanner {

  static final List<String> LEVELS = List.of("BEGINNER", "INTERMEDIATE", "ADVANCED");
  static final Set<String> VERBS =
      Set.of(
          "explain",
          "identify",
          "trace",
          "describe",
          "compare",
          "predict",
          "distinguish",
          "modify-in-thought");
  static final String ADDITIONAL = "Additional topics";

  /** Model output: outline. */
  record OutlineModule(String title, @Nullable String summary, List<String> concepts) {}

  record Outline(List<OutlineModule> modules) {}

  /** Model output: topics of one module. */
  record TopicDraft(
      String concept,
      String title,
      @Nullable String description,
      List<String> objectives,
      String difficulty,
      int estMinutes,
      List<String> prerequisites,
      List<String> anchors) {}

  record ModuleTopics(List<TopicDraft> topics) {}

  /** The learner inputs that personalise the path (FR-057). */
  record Profile(String level, Map<String, String> familiarity, List<String> focusPaths) {}

  record PlannedTopic(
      String concept,
      String title,
      @Nullable String description,
      List<String> objectives,
      String difficulty,
      int estMinutes,
      boolean optional,
      boolean generalConcept,
      List<Anchor> anchors,
      List<String> prerequisiteConcepts) {}

  record PlannedModule(String title, @Nullable String summary, List<PlannedTopic> topics) {}

  /**
   * Result of checking one module's topics; {@code retry} when objectives were too weak to keep.
   */
  record ModuleCheck(List<PlannedTopic> topics, boolean retry) {}

  private PathPlanner() {}

  // ------------------------------------------------------------------ outline (§3.1)

  /**
   * Known concepts only, each once; unassigned anchored candidates go to "Additional topics";
   * anchorless (foundational) candidates go first; modules ordered so prerequisites come earlier.
   */
  static List<OutlineModule> validateOutline(
      Outline outline, List<Candidate> candidates, List<String> repairs) {
    Map<String, Candidate> byKey = byKey(candidates);
    Set<String> used = new HashSet<>();
    List<OutlineModule> modules = new ArrayList<>();
    for (OutlineModule m : outline.modules()) {
      List<String> keep = new ArrayList<>();
      for (String key : m.concepts()) {
        String k = key.strip();
        if (!byKey.containsKey(k)) {
          repairs.add("outline: unknown concept '" + clip(k, 60) + "' dropped");
        } else if (!used.add(k)) {
          repairs.add("outline: concept '" + k + "' used twice; kept the first");
        } else {
          keep.add(k);
        }
      }
      if (!keep.isEmpty())
        modules.add(
            new OutlineModule(
                clip(m.title().strip(), 80),
                m.summary() == null ? null : clip(m.summary().strip(), 300),
                keep));
    }
    List<String> foundations = new ArrayList<>();
    List<String> leftovers = new ArrayList<>();
    for (Candidate c : candidates) {
      if (used.contains(c.key())) continue;
      if (c.anchors().isEmpty()) foundations.add(c.key());
      else leftovers.add(c.key());
    }
    if (!foundations.isEmpty()) {
      // Their own leading module: merging them into a model module could create false module
      // dependencies (and cycles) that block prerequisite ordering.
      modules.addFirst(
          new OutlineModule("Foundations", "Basics this project builds on.", foundations));
      repairs.add(
          "outline: foundational concepts "
              + foundations
              + " placed in a leading 'Foundations' module");
    }
    if (!leftovers.isEmpty()) {
      modules.add(new OutlineModule(ADDITIONAL, "Other concepts this project uses.", leftovers));
      repairs.add("outline: unassigned concepts " + leftovers + " added to '" + ADDITIONAL + "'");
    }
    return orderModules(modules, byKey, repairs);
  }

  /** Stable topological order of modules by concept prerequisites (cycles keep the given order). */
  private static List<OutlineModule> orderModules(
      List<OutlineModule> modules, Map<String, Candidate> byKey, List<String> repairs) {
    Map<String, Integer> moduleOf = new HashMap<>();
    for (int i = 0; i < modules.size(); i++)
      for (String k : modules.get(i).concepts()) moduleOf.put(k, i);
    List<Set<Integer>> deps = new ArrayList<>();
    for (int i = 0; i < modules.size(); i++) {
      Set<Integer> d = new LinkedHashSet<>();
      for (String k : modules.get(i).concepts()) {
        for (String pre : byKey.get(k).prerequisites()) {
          Integer m = moduleOf.get(pre);
          if (m != null && m != i) d.add(m);
        }
      }
      deps.add(d);
    }
    List<Integer> order = new ArrayList<>();
    Set<Integer> placed = new HashSet<>();
    while (order.size() < modules.size()) {
      Integer next = null;
      for (int i = 0; i < modules.size(); i++) {
        if (!placed.contains(i) && placed.containsAll(deps.get(i))) {
          next = i;
          break;
        }
      }
      if (next == null) { // cycle between modules: take the first remaining one
        for (int i = 0; i < modules.size(); i++)
          if (!placed.contains(i)) {
            next = i;
            break;
          }
      }
      order.add(next);
      placed.add(next);
    }
    List<OutlineModule> out = new ArrayList<>();
    for (int i : order) out.add(modules.get(i));
    boolean reordered = false;
    for (int i = 0; i < order.size(); i++) if (order.get(i) != i) reordered = true;
    if (reordered) repairs.add("outline: modules reordered so prerequisites come first");
    return out;
  }

  // ------------------------------------------------------------------ module topics (§3.2)

  /**
   * Validates one module's topics. {@code allowRetry}: when objectives are too weak, ask for one
   * regeneration; on the second attempt, missing objectives are completed deterministically.
   */
  static ModuleCheck validateTopics(
      ModuleTopics drafts,
      List<String> moduleConcepts,
      Map<String, Candidate> byKey,
      Profile profile,
      boolean allowRetry,
      List<String> repairs) {
    Map<String, TopicDraft> byConcept = new LinkedHashMap<>();
    for (TopicDraft t : drafts.topics()) {
      String k = t.concept().strip();
      if (!moduleConcepts.contains(k)) {
        repairs.add(
            "topics: topic for concept '" + clip(k, 60) + "' not assigned to this module dropped");
      } else if (byConcept.putIfAbsent(k, t) != null) {
        repairs.add("topics: second topic for '" + k + "' dropped");
      }
    }
    boolean weak = false;
    List<PlannedTopic> out = new ArrayList<>();
    for (String concept : moduleConcepts) {
      Candidate c = byKey.get(concept);
      TopicDraft t = byConcept.get(concept);
      if (t == null) {
        repairs.add("topics: no topic for '" + concept + "'; deterministic topic added");
        out.add(fallbackTopic(c, profile));
        continue;
      }
      List<String> objectives = new ArrayList<>();
      for (String o : t.objectives()) {
        String s = o.strip();
        String first =
            s.isEmpty()
                ? ""
                : s.split("\\s+")[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z-]", "");
        if (VERBS.contains(first) && objectives.size() < 4)
          objectives.add(clip(Character.toUpperCase(s.charAt(0)) + s.substring(1), 200));
      }
      if (objectives.size() < t.objectives().size())
        repairs.add("topics: invalid objectives removed for '" + concept + "'");
      if (objectives.size() < 2) {
        if (allowRetry) {
          weak = true;
        } else {
          repairs.add("topics: objectives completed deterministically for '" + concept + "'");
          for (String o : defaultObjectives(c))
            if (objectives.size() < 2 && !objectives.contains(o)) objectives.add(o);
        }
      }
      String difficulty = clampDifficulty(t.difficulty(), c.difficulty());
      if (!difficulty.equalsIgnoreCase(t.difficulty()))
        repairs.add("topics: difficulty of '" + concept + "' clamped to " + difficulty);
      int minutes = Math.max(5, Math.min(40, t.estMinutes()));
      if (minutes != t.estMinutes())
        repairs.add("topics: minutes of '" + concept + "' clamped to " + minutes);
      List<Anchor> anchors = chooseAnchors(t.anchors(), c, repairs);
      out.add(
          new PlannedTopic(
              concept,
              groundedTitle(clip(t.title().strip(), 120), c, byKey, repairs),
              t.description() == null ? null : clip(t.description().strip(), 300),
              objectives,
              difficulty,
              minutes,
              optional(c, profile),
              c.anchors().isEmpty(),
              anchors,
              t.prerequisites().stream().map(String::strip).toList()));
    }
    return new ModuleCheck(out, weak);
  }

  /**
   * Model-chosen anchors restricted to the concept's own (FR-055); else the top deterministic one.
   */
  static List<Anchor> chooseAnchors(List<String> refs, Candidate c, List<String> repairs) {
    Map<String, Anchor> own = new LinkedHashMap<>();
    c.anchors().forEach(a -> own.put(a.ref(), a));
    List<Anchor> chosen = new ArrayList<>();
    for (String r : refs) {
      Anchor a = own.get(r.strip());
      if (a == null)
        repairs.add("topics: unknown anchor '" + clip(r, 40) + "' removed from '" + c.key() + "'");
      else if (!chosen.contains(a)) chosen.add(a);
    }
    if (chosen.isEmpty() && !c.anchors().isEmpty()) {
      chosen.add(c.anchors().getFirst());
      repairs.add("topics: '" + c.key() + "' anchored to its top deterministic anchor");
    }
    return chosen.size() > 3 ? chosen.subList(0, 3) : chosen;
  }

  static PlannedTopic fallbackTopic(Candidate c, Profile profile) {
    return new PlannedTopic(
        c.key(),
        c.label(),
        null,
        defaultObjectives(c),
        c.difficulty(),
        15,
        optional(c, profile),
        c.anchors().isEmpty(),
        c.anchors().isEmpty() ? List.of() : List.of(c.anchors().getFirst()),
        c.prerequisites());
  }

  static List<String> defaultObjectives(Candidate c) {
    String label = c.label().substring(0, 1).toLowerCase(Locale.ROOT) + c.label().substring(1);
    return c.anchors().isEmpty()
        ? List.of(
            "Explain the basics of " + label,
            "Describe where " + label + " matters in a project like this one")
        : List.of(
            "Explain what " + label + " means", "Identify " + label + " in this project's code");
  }

  private static final java.util.regex.Pattern CODE_NAME =
      java.util.regex.Pattern.compile("\\b[A-Z][a-z0-9]+(?:[A-Z][a-z0-9]+)+\\b");
  private static final Set<String> GENERIC_NAMES =
      Set.of("JavaScript", "TypeScript", "GraphQl", "WebSocket", "WebSockets");

  /**
   * Measured in P7-11: titles copied the prompt's example class ("… in PetService") into other
   * projects. A title naming a class-like identifier that appears in none of this project's anchors
   * falls back to the catalogue label.
   */
  static String groundedTitle(
      String title, Candidate c, Map<String, Candidate> byKey, List<String> repairs) {
    Set<String> known = new java.util.HashSet<>(GENERIC_NAMES);
    for (Candidate k : byKey.values()) {
      for (Anchor a : k.anchors()) {
        String file = a.path().substring(a.path().lastIndexOf('/') + 1);
        known.add(file.contains(".") ? file.substring(0, file.indexOf('.')) : file);
        if (a.symbol() != null) {
          for (String part : a.symbol().split("[.#(),\\s]+")) if (!part.isEmpty()) known.add(part);
        }
      }
    }
    java.util.regex.Matcher m = CODE_NAME.matcher(title);
    while (m.find()) {
      if (!known.contains(m.group())) {
        repairs.add(
            "topics: title of '"
                + c.key()
                + "' names '"
                + m.group()
                + "', which isn't in this project; catalogue label used");
        return c.label();
      }
    }
    // Measured in the P7-11 re-run: example words were copied into unrelated titles ("Transactions
    // in useLikes" for a hooks topic). A title must share a word with its concept's label or key.
    Set<String> said = words(title);
    said.retainAll(words(c.label() + " " + c.key().replace('.', ' ')));
    if (said.isEmpty()) {
      repairs.add(
          "topics: title '"
              + clip(title, 60)
              + "' isn't about '"
              + c.key()
              + "'; catalogue label used");
      return c.label();
    }
    return title;
  }

  private static final Set<String> STOP =
      Set.of(
          "the", "and", "for", "with", "how", "this", "that", "your", "into", "from", "using",
          "use", "its", "our", "app", "project");

  /**
   * Lower-case words of 3+ letters, singular (trailing "s" dropped), without stop words; camelCase
   * split.
   */
  static Set<String> words(String text) {
    Set<String> out = new java.util.HashSet<>();
    for (String w :
        text.replaceAll("([a-z])([A-Z])", "$1 $2")
            .toLowerCase(java.util.Locale.ROOT)
            .split("[^a-z0-9]+")) {
      if (w.length() < 3 || STOP.contains(w)) continue;
      out.add(w.endsWith("s") && w.length() > 3 ? w.substring(0, w.length() - 1) : w);
    }
    return out;
  }

  static String clampDifficulty(String proposed, String prior) {
    int p = LEVELS.indexOf(prior.toUpperCase(Locale.ROOT));
    int d = LEVELS.indexOf(proposed.toUpperCase(Locale.ROOT));
    if (p < 0) p = 0;
    if (d < 0) return LEVELS.get(p);
    return LEVELS.get(Math.max(p - 1, Math.min(p + 1, d)));
  }

  static boolean optional(Candidate c, Profile profile) {
    return "COMFORTABLE".equals(profile.familiarity().get(c.technology()));
  }

  // ------------------------------------------------------------------ prerequisites (FR-056)

  /**
   * Maps prerequisite concepts to topics, removes unknown, self, forward (later module) and cycle
   * edges, and sorts each module's topics topologically (focus-path topics first among equals).
   */
  static List<PlannedModule> repairPrerequisites(
      List<PlannedModule> modules, Profile profile, List<String> repairs) {
    Map<String, Integer> moduleOf = new HashMap<>();
    for (int i = 0; i < modules.size(); i++)
      for (PlannedTopic t : modules.get(i).topics()) moduleOf.put(t.concept(), i);
    List<PlannedModule> out = new ArrayList<>();
    for (int mi = 0; mi < modules.size(); mi++) {
      PlannedModule m = modules.get(mi);
      List<PlannedTopic> topics = new ArrayList<>();
      for (PlannedTopic t : m.topics()) {
        List<String> keep = new ArrayList<>();
        for (String pre : t.prerequisiteConcepts()) {
          Integer pm = moduleOf.get(pre);
          if (pre.equals(t.concept()) || keep.contains(pre)) continue;
          if (pm == null) {
            if (!pre.isBlank())
              repairs.add(
                  "prerequisites: '"
                      + clip(pre, 60)
                      + "' of '"
                      + t.concept()
                      + "' isn't a topic; dropped");
          } else if (pm > mi) {
            repairs.add(
                "prerequisites: forward reference " + t.concept() + " → " + pre + " removed");
          } else {
            keep.add(pre);
          }
        }
        topics.add(withPrerequisites(t, keep));
      }
      out.add(new PlannedModule(m.title(), m.summary(), sortModule(topics, profile, repairs)));
    }
    return out;
  }

  /** Topological sort within a module; edges closing a cycle are removed (in the given order). */
  private static List<PlannedTopic> sortModule(
      List<PlannedTopic> topics, Profile profile, List<String> repairs) {
    Map<String, PlannedTopic> byConcept = new LinkedHashMap<>();
    topics.forEach(t -> byConcept.put(t.concept(), t));
    // Remove cycle edges: DFS in the given order, dropping edges to nodes on the current stack.
    Map<String, List<String>> edges = new LinkedHashMap<>();
    for (PlannedTopic t : topics) {
      edges.put(
          t.concept(),
          t.prerequisiteConcepts().stream()
              .filter(byConcept::containsKey)
              .collect(java.util.stream.Collectors.toCollection(ArrayList::new)));
    }
    Set<String> done = new HashSet<>();
    for (String start : edges.keySet())
      removeCycles(start, edges, new LinkedHashSet<>(), done, repairs);
    // Kahn's algorithm, choosing among ready topics: focus-path topics first, then original
    // position.
    List<String> order = new ArrayList<>();
    Set<String> placed = new HashSet<>();
    List<String> original = new ArrayList<>(byConcept.keySet());
    while (order.size() < original.size()) {
      String next = null;
      for (boolean focusPass : new boolean[] {true, false}) {
        for (String k : original) {
          if (placed.contains(k) || !placed.containsAll(edges.get(k))) continue;
          if (focusPass && !inFocus(byConcept.get(k), profile)) continue;
          next = k;
          break;
        }
        if (next != null) break;
      }
      order.add(next);
      placed.add(next);
    }
    List<PlannedTopic> sorted = new ArrayList<>();
    for (String k : order) {
      PlannedTopic t = byConcept.get(k);
      List<String> crossModule =
          t.prerequisiteConcepts().stream().filter(p -> !byConcept.containsKey(p)).toList();
      List<String> all = new ArrayList<>(crossModule);
      all.addAll(edges.get(k));
      sorted.add(withPrerequisites(t, all));
    }
    if (!order.equals(original)) repairs.add("prerequisites: topics reordered within a module");
    return sorted;
  }

  private static void removeCycles(
      String node,
      Map<String, List<String>> edges,
      Set<String> stack,
      Set<String> done,
      List<String> repairs) {
    if (done.contains(node)) return;
    stack.add(node);
    for (java.util.Iterator<String> it = edges.get(node).iterator(); it.hasNext(); ) {
      String pre = it.next();
      if (stack.contains(pre)) {
        it.remove();
        repairs.add("prerequisites: cycle edge " + node + " → " + pre + " removed");
      } else {
        removeCycles(pre, edges, stack, done, repairs);
      }
    }
    stack.remove(node);
    done.add(node);
  }

  private static boolean inFocus(PlannedTopic t, Profile profile) {
    if (profile.focusPaths().isEmpty()) return false;
    for (Anchor a : t.anchors())
      for (String f : profile.focusPaths()) if (!f.isBlank() && a.path().startsWith(f)) return true;
    return false;
  }

  private static PlannedTopic withPrerequisites(PlannedTopic t, List<String> prerequisites) {
    return new PlannedTopic(
        t.concept(),
        t.title(),
        t.description(),
        t.objectives(),
        t.difficulty(),
        t.estMinutes(),
        t.optional(),
        t.generalConcept(),
        t.anchors(),
        List.copyOf(prerequisites));
  }

  // ------------------------------------------------------------------ helpers

  static Map<String, Candidate> byKey(List<Candidate> candidates) {
    Map<String, Candidate> m = new LinkedHashMap<>();
    candidates.forEach(c -> m.put(c.key(), c));
    return m;
  }

  static String clip(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max - 1) + "…";
  }
}
