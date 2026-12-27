# ADR 0003: One failure text for people and coding agents

Status: accepted for the next release

## Context

Architecture rules run as ordinary tests, and the reader of a failing rule is often a coding agent
that ran the suite in the middle of a task. The previous console text printed violation IDs, codes,
and `.class` resource paths; it printed the rule reason only in `renderPretty` and after the
violations; generated rule text exposed `PatternDescription[...]` records; several kinds of `javac`
references (class literals, `instanceof`, casts, array creation, caught exceptions, method
references, lambda types, pattern labels, inlined constants) never became graph edges; and an empty
selection was reported as incomplete analysis. The ArchUnitEverything ports agreed on one
cross-language failure contract.

## Decision

- One failure text, owned by the report layer, is used by `ConsoleResultRenderer.render` and
  `renderPretty`, the `ArchitectureAssertions` message, and the JUnit XML failure body. Violations
  stay structured data; SARIF properties, baselines, and identities are unchanged. A violation
  that groups several target types (layer, slice, PlantUML, and package dependencies) gains one
  attribute, `evidenceTargets`, naming the target of each reference line; baseline fingerprints
  leave it out.
- Every generated rule description is a sentence, `<subject> should / should not / should only
  ...`, built by each rule family from its options; default options are left out and non-default
  ones appear as words. Selector text is part of rule and violation identities, so it is not
  changed: the report layer shows its internal forms (enum constants, JVM descriptors, name lists,
  option dumps) in words, as it shows pattern records as written. It rewrites only generated text
  it can delimit for certain and otherwise shows the text unchanged; pattern content never decides
  a noun or role. Names the user gives (display names, layer and slice names) are shown exactly as
  written.
- Each failing rule prints `Rule:` (the generated sentence with patterns shown as written),
  `Because:` (the trimmed reason), and `Compiled:` (a readable regular expression per wildcard
  glob that is semantically equal to the matcher's `\Q..\E` form and used only for display), then
  numbered violations with one `source path:line → target   reference` line per offending
  reference. There is no column (bytecode has none). Layer, slice, PlantUML, and package
  violations name the target of each line from the edge it came from; a line shows no target only
  when the data cannot say.
- The default `ResultRenderLimits` stay at 100 violations per rule and 20 references per violation,
  and a shortened list ends with a line that says how many entries were left out, so a large
  legacy codebase still gets a report that fits in a terminal, a CI log, or an agent's context.
- An empty selection prints a fixed four-line explanation naming the pattern and the switch
  `CheckOptions.builder().allowEmptySelection(true)` (CLI: `emptySelection=allow`); the status,
  exit code, and exception type are unchanged.
- Output with at least one rule violation ends with one fixed note that the usual fix is to change
  the code and that rules are edited, skipped, or loosened only when the task includes that. The
  note is not part of JSON, SARIF, or baselines.
- Colour stays opt-in through `renderPretty`: `NEVER`, then a non-empty `NO_COLOR` (off), then
  `FORCE_COLOR` (on unless `0` or `false`), then the existing `CI` and `TERM=dumb` switches (off),
  then `ALWAYS` or an interactive terminal (`Console.isTerminal()`). Assertion messages stay plain.
- The shared graph builder (`CliGraphBuilder`, also used by the dogfood test) emits the missing
  `javac` references with their lines. A constant-pool class entry that nothing else uses (kept by
  `javac` for inlined constants, including those of nested classes) adds a line-less edge only when
  no other edge links the two types; a class listed only in metadata such as `InnerClasses` counts
  as unused. A method reference depends on the type named at the call site, as a call does; where
  bytecode does not record that type (a static method reference names only the declaring class, so
  `Sub::make` and `Base::make` look the same), it adds no edge when an imported class extends the
  declaring class, rather than risk one to a supertype. Evidence the importer cannot decode is
  skipped for that instruction and the class is imported as before. Each class keeps at most 4,096
  constant-pool references, chosen so that every referenced type and kind keeps at least one line;
  when lines are left out, the CLI says so in the warning `cli.evidence.REFERENCE_LINES_OMITTED`.
  Reflection strings and service files stay out of scope. Where bytecode is ambiguous, precision
  wins over recall: a false edge fails a correct project.

## Consequences

- Rule results can contain violations, cycles, or missing-type diagnostics that earlier versions
  missed, and dependency metrics (coupling, instability, distance, component dependency) can
  measure different values. Under the compatibility contract this corrects incorrect results.
- Against a reviewed baseline, a newly visible kind of reference between two types is a `NEW`
  finding and extra evidence for a known one is `MOVED`; cycle, layer, slice, PlantUML, and metric
  threshold findings whose cycle path, underlying edges, or measured value change are `RESOLVED`
  plus `NEW`.
- `RuleMetadata.presentationIdentity`, the description, and the default display name (and with
  them the JUnit test case names and the JSON and SARIF description fields) change for every rule
  family because the descriptions now read as sentences; semantic identities, rule IDs, violation
  IDs, diagnostic data, and baseline fingerprints do not. A table test pins one sentence per rule
  terminal together with a digest of the rule IDs.
- Human-readable text is not a byte-for-byte contract; tests pin it with plain-text goldens per
  rule family instead.
