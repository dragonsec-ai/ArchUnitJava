# Changelog

All notable changes will be documented here. The project follows Keep a Changelog structure and
uses semantic versioning for public releases.

## [Unreleased]

### Added

- one failure text for `ConsoleResultRenderer.render`/`renderPretty`, `ArchitectureAssertions`
  messages, and the JUnit XML failure body: `Rule:` with patterns as written, `Because:`,
  `Compiled:` (a readable regular expression per wildcard glob), numbered violations with one
  `source path:line → target   reference` line per reference, a four-line empty-test explanation,
  and one closing note on how to treat a failing rule;
- graph edges with lines for class literals, `instanceof`, casts, array creation, caught exceptions,
  method and constructor references, lambda functional interfaces, and type-pattern `switch`
  labels; `throws` clauses and classes whose compile-time constants were inlined (also constants of
  nested classes) add edges without a line. A method reference depends on the type named at the
  call site, as a call does. Bytecode records a static method reference only by the declaring
  class, so one to a static method of a class that an imported class extends adds no edge. A
  constant used only in a `case` label or an annotation value leaves no trace in bytecode and adds
  no edge;
- `INSTANCEOF`, `CHECKCAST`, `ARRAY_CREATION`, and `CLASS_REFERENCE` constants in
  `ParsedConstantEvidence.Kind` and `JavaConstantEvidenceKind`;
- an `evidenceTargets` attribute on layer, slice, PlantUML, and package dependency violations that
  names the target type of each reference line; baseline fingerprints leave it out;
- the CLI and `CliAnalyzer` warning `cli.evidence.REFERENCE_LINES_OMITTED` for a class whose
  constant-pool evidence reached its limit; it does not change exit codes; and
- `FORCE_COLOR` support in `ConsoleColor`.

### Changed

- `because(...)` trims the reason and still rejects blank text;
- every generated rule description reads as a sentence: `<subject> should / should not / should
  only ...`, for example `types where binary name matches <pattern> should not depend on ...`,
  `packages should not have a name matching ...`, `layer 'ui' should only access layer 'service'`,
  `an empty set of types should be free of dependency cycles` (for `TypeSelector.none()`), and
  `types should have at most 4 members`. Default options no longer appear; non-default ones
  appear as words (`, including generated members`). Descriptions keep pattern records, which the
  failure text, status line, JUnit XML test case names, and SARIF rule names and short
  descriptions show as written (`'app.ui.**'`, `/regex/`); these also show selector internals in
  words (`records`, `public types`, `fields of type java.lang.String`) without changing the
  selector text, and show generated text they cannot read for certain unchanged. Display names
  given with `as(...)` or the CLI `displayName` key are shown exactly as written.
  Rules without an explicit display name use the description as their name, so their display
  names, JUnit test case names, and JSON and SARIF descriptions change. Semantic identities, rule
  and violation IDs, diagnostic data, and baseline fingerprints are unchanged;
  `presentationIdentity` changes;
- `ResultRenderLimits.defaults()` lists every violation and reference; diagnostics stay capped at
  100 per rule;
- when a class has more than `MAXIMUM_CONSTANTS` (4,096) constant-pool evidence entries,
  `ParsedConstantPoolEvidence` and `JavaConstantPoolEvidence` keep at least one entry per
  referenced type and kind instead of the entries with the lowest constant-pool indexes, and
  identical class literal, `instanceof`, cast, and array creation entries (same constant and line
  within one member) are recorded once;
- console text no longer prints violation IDs and codes (JSON, SARIF, and baselines keep them),
  omits the rule name from the status line when the `Rule:` line repeats it, and marks non-default
  severities there;
- SARIF result messages carry the violation text instead of `code: id`;
- colour: an empty `NO_COLOR` no longer disables colour, `FORCE_COLOR` enables it unless it is `0`
  or `false`, and `AUTO` requires an interactive terminal; and
- an assertion that fails only because of empty selections starts with
  `Architecture rule selected nothing to check`.

### Fixed

- dependency, cycle, layer, slice, and PlantUML rules and the dependency metrics (coupling,
  instability, distance from the main sequence, and component dependency) now see the references
  listed above, so checks may report violations or cycles that earlier versions missed, and types
  referenced only that way are resolved from the class path like other referenced types. Against
  a reviewed baseline, a newly visible kind of reference between two types is a `NEW` finding and
  extra evidence for a known one is `MOVED`; cycle, layer, slice, PlantUML, and metric threshold
  findings whose cycle path, underlying edges, or measured value change are `RESOLVED` plus `NEW`.

### Documentation

- add "Architecture tests and coding agents" to the README with an `AGENTS.md` snippet, list the
  references the graph sees and the ones it cannot see, and record the failure-output decisions in
  ADR 0003.

## [1.0.0] - 2026-11-10

### Added

- protected inspection/publication of reviewed Maven Central deployments with exact-coordinate
  checks and environment-backed credentials;
- declarative type/package cycle rules with `kind=cycles` in the properties/JUnit integration;
- an explicit v1 compatibility scope and public/protected API signature regression gate.

### Fixed

- preserve ordinary member-owned dependencies in type and package cycle checks when synthetic
  edges are ignored (the default), and exclude synthetic member evidence correctly; checks may
  now report real cycles that `0.1.0` silently missed;
- avoid call-stack overflow in SCC detection and bounded cycle enumeration on deep graphs;
- accept documented dotted CLI rule IDs while still rejecting unknown rule fields;
- retain input and parser failures in CLI/direct `CliAnalyzer` results so corrupt archives or
  malformed classes cannot silently produce passing partial checks; and
- reject incomplete graph imports by default before writing graph output.

### Changed

- align the project license with the ArchUnitEverything family by adopting the MIT License.
- update repository ownership, maintainer metadata, and documentation links after the GitHub
  transfer to Lukas Niessen while retaining the published Maven Central coordinates.

### Documentation

- identify the published line consistently as a public beta;
- add a feature-oriented user guide, complete CLI configuration reference, support policy, issue
  forms, pull-request checklist, and code of conduct; and
- introduce the Java orange-and-blue AU family logo plus a dedicated GitHub social preview.

## [0.1.0] - 2026-09-01

### Added

- deterministic class-file import and immutable Java architecture models;
- selectors, graph projections, architecture rules, presets, metrics, and reviewed baseline values;
- CLI, JUnit Platform, Maven/Gradle bridge, and multi-format reporting integrations;
- bounded importer/cache/rendering security controls and an adversarial corpus;
- pinned open-source performance baselines and semantic regression snapshots;
- reproducible release-candidate packaging, source/Javadoc artifacts, and a Maven consumer example;
- strict bounded baseline JSON ingestion, spreadsheet-safe CSV, safe/trusted regex separation, and
  complete `package-info.class` graph identities;
- Maven Central-ready coordinates, metadata, signing policy, bundle generation, and tag-gated
  user-managed staging workflow.

### Fixed

- defensive handling for file-system roots whose `Path.getFileName()` is absent;
- explicit cache-output stream ownership and pre-construction validation for execution errors; and
- defensive copies at the class-file parser backend seam.

### Known limitations

- JDK 25 is required to run the library.
- The public API is provisional before 1.0 and is not ArchUnit-compatible.
- The performance corpus is regression evidence, not an absolute scalability claim.
- Unrestricted regex and lossless non-neutralized CSV require explicitly named trusted APIs.

[Unreleased]: https://github.com/dragonsec-ai/ArchUnitJava/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/dragonsec-ai/ArchUnitJava/compare/v0.1.0...v1.0.0
[0.1.0]: https://github.com/dragonsec-ai/ArchUnitJava/releases/tag/v0.1.0
