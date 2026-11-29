# Tree-sitter spike (P4-28)

A standalone harness for the G4a decision; it is not part of the product build. The report is in `docs/spikes/TREE_SITTER_SPIKE.md`.

```bash
../../backend/mvnw -q -f pom.xml package
java -cp "target/tree-sitter-spike-1.jar:target/lib/*" spike.Spike all queries    # verify, throughput, soak, cancel
```

It parses only the hand-written samples in `Samples.java` and generated files. It never reads an imported repository.
