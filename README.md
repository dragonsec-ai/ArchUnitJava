# ArchUnitJava — Architecture Testing for Java

<div align="center" name="top">

  <img src="assets/logo-rounded.png" width="150" height="150" alt="ArchUnitJava AU family logo">

<!-- spacer -->
<p></p>

[![CI](https://github.com/dragonsec-ai/ArchUnitJava/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/dragonsec-ai/ArchUnitJava/actions/workflows/ci.yml?query=branch%3Amain)
[![Documentation](https://github.com/dragonsec-ai/ArchUnitJava/actions/workflows/docs.yml/badge.svg)](https://dragonsec-ai.github.io/ArchUnitJava/)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Java 25](https://img.shields.io/badge/Java-25-E76F00?logo=openjdk&logoColor=white)](https://openjdk.org/projects/jdk/25/)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.tristankruse/archunitjava.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.tristankruse/archunitjava/1.0.0)
[![Status: stable v1](https://img.shields.io/badge/status-stable%20v1-2ea44f)](docs/RELEASE.md)
[![GitHub stars](https://img.shields.io/github/stars/dragonsec-ai/ArchUnitJava.svg)](https://github.com/dragonsec-ai/ArchUnitJava)

</div>

Enforce architecture boundaries against compiled Java code. ArchUnitJava reads class directories
and JARs without loading target classes, builds an immutable dependency model, evaluates
deterministic policies, and produces evidence for JUnit and CI.

Agent native: failing rules tell coding agents which rule broke, why, and which line to fix.

> **Stable v1:** `io.github.tristankruse:archunitjava:1.0.0` is published on
> [Maven Central](https://central.sonatype.com/artifact/io.github.tristankruse/archunitjava/1.0.0).
> Its signed tag, checksums, signatures, and clean-consumer verification are documented in the
> [release record](docs/RELEASE.md). The [v1 compatibility contract](docs/COMPATIBILITY.md) defines
> the supported Java API, schemas, and JDK 25 runtime baseline.

Version 1.0 corrects cycle evidence filtering, handles deep graphs without recursive traversal,
and supports declarative cycle rules. See the [completed checklist](docs/V1_READINESS.md) and
[family feature comparison](docs/V1_FEATURE_COMPARISON.md).

_Inspired by the established [ArchUnit](https://www.archunit.org/) project, but independently
implemented and not affiliated with ArchUnit. This is not a drop-in replacement._

[Quickstart](#-five-minute-quickstart) · [Agent native](#-agent-native) · [Use cases](#-use-cases) ·
[Capabilities](#-capabilities) · [Inspection](#-logging-and-inspection) · [Reports](#-reports) ·
[Example repository](#-independent-example-repository) · [Used By](#-used-by) ·
[User guide](docs/USER_GUIDE.md) · [CLI reference](docs/CLI_REFERENCE.md) ·
[Documentation](https://dragonsec-ai.github.io/ArchUnitJava/) ·
[FAQ](#-faq) · [Contributing](CONTRIBUTING.md) ·
[Support](SUPPORT.md) · [Limitations](#-current-limitations) ·
[Adoption metrics](#-adoption-metrics)

## ⚡ Five-minute quickstart

### 1. Use Maven Central

The Java packaging terms are easy to mix up: **Maven Central** is the public package registry,
**Central Portal** is Sonatype's publisher UI and API, and **Maven** and **Gradle** are dependency
tools that download packages from registries. Consumers do not need a Central Portal account.
Maven uses Central by default; Gradle consumers only need `mavenCentral()`.

### 2. Add the test dependency

```xml
<dependency>
  <groupId>io.github.tristankruse</groupId>
  <artifactId>archunitjava</artifactId>
  <version>1.0.0</version>
  <scope>test</scope>
</dependency>
```

Production application code does not need an ArchUnitJava dependency.

For Gradle:

```kotlin
repositories {
    mavenCentral()
}

dependencies {
    testImplementation("io.github.tristankruse:archunitjava:1.0.0")
}
```

### 3. Define an architecture policy

Create `archunitjava.properties` in the analyzed project:

```properties
schema=archunitjava.cli.v1
inputs=target/classes
rules=api-boundary
emptySelection=fail
allowIncompleteAnalysis=false
resultFormat=json
graphFormat=mermaid
graphDomain=types

rule.api-boundary.domain=types
rule.api-boundary.mode=no
rule.api-boundary.origins=glob:com.example.api.**
rule.api-boundary.targets=glob:com.example.infrastructure.**
rule.api-boundary.self=ignore
rule.api-boundary.external=ignore
rule.api-boundary.displayName=API must not bypass the application layer
rule.api-boundary.rationale=Keep concrete adapters behind application ports
rule.api-boundary.tags=api,boundary
rule.api-boundary.severity=error
```

Rules use qualified Java binary names. CLI patterns are either `exact:` or bounded `glob:` values;
arbitrary regular expressions and executable configuration hooks are intentionally unsupported.

### 4. Run it as a normal JUnit test

```java
import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.archunitjava.cli.CliExitCode;
import dev.archunitjava.cli.CliRunner;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

final class ArchitectureTest {
    @Test
    void architecturePoliciesPass() {
        Path root = Path.of("").toAbsolutePath().normalize();
        StringBuilder output = new StringBuilder();
        StringBuilder error = new StringBuilder();

        int exit = new CliRunner().run(new String[] {
                "check",
                "--config", root.resolve("archunitjava.properties").toString(),
                "--root", root.toString(),
                "--result-format", "json"
        }, output, error);

        assertEquals(CliExitCode.SUCCESS.code(), exit, error.toString());
    }
}
```

Run it with the rest of the suite:

```shell
./mvnw test
```

This same workflow is exercised by the
[independent RAG consumer](https://github.com/TristanKruse/ArchUnitJava-TestRepo-RAG) on Linux and
Windows.

## 🤖 Agent native

Coding agents such as Claude Code, Codex, Cursor and Copilot write a growing share of today's
code, and they run the test suite while they work. ArchUnitJava is built for them as much as for
people: when a rule fails, the message says which rule broke, why it exists and which line to
change, so an agent fixes its design instead of the rule. People and agents get the same output,
so there is no agent mode to configure.

### What it means

- **The rule and its reason.** A failure states the rule with your patterns as written, and the
  reason you gave with `.because("...")` (or `rule.<id>.rationale=` in the CLI configuration). For
  an agent, that is often the only explanation of the rule it ever sees.
- **The line to change.** Each offending reference is printed with its source file and line and
  how the code refers to the target, so the agent edits the right line instead of guessing.
- **Fix the code, not the rule.** One closing line says that architecture rules record deliberate
  design decisions, so the fix is usually in the code, and that loosening a rule just to get the
  tests green is never the fix. A task that really calls for a rule change can still make one.
- **No silent passes.** A rule that selects nothing fails, says why, and ends with the opt-out,
  `CheckOptions.builder().allowEmptySelection(true)` (CLI: `emptySelection=allow`). A typo cannot
  turn a rule into a permanent green.
- **Plain text for machines.** The JUnit failure message is plain text, and `renderPretty` adds
  colour only for an interactive terminal and respects `NO_COLOR` and `FORCE_COLOR`, so agents and
  CI logs get text without escape codes.

See [Logging and inspection](#-logging-and-inspection) for a complete failure.

### What our study found

We tested this with ArchUnitTS, the TypeScript sibling of this library, in a pre-registered
experiment,
[_Death by a Thousand Imports_](https://github.com/LukasNiessen/ArchUnitTS-Agent-Study/blob/main/paper/companion/death-by-a-thousand-imports.pdf).
Seven models, running in Claude Code and Codex, worked through 480 tickets on three TypeScript
projects: hono, the immich server and a purpose-built hexagonal monolith. Each project ran with and
without architecture tests, and with and without the rules written in `AGENTS.md`. The
[study repository](https://github.com/LukasNiessen/ArchUnitTS-Agent-Study) has the harness and all
raw data.

- **Fewer violations.** Without any rules, agents broke one of the project's architecture rules in
  6 of 96 tickets (6.3%). With architecture tests in the test suite, they broke none in 96.
- **Fixed in the agent's own loop.** Agents ran the tests, saw the failure and repaired their
  design before finishing. No violation reached CI, and no agent weakened, skipped or worked around
  a test.
- **No extra cost.** The tests cost nothing measurable in tokens, time or money, and correctness
  did not suffer.
- **No rigidity.** When a ticket approved a new dependency, agents updated the rule, or found a
  design that did not need it, at no extra cost.
- **Prose helps, tests guarantee.** The same rules written only in `AGENTS.md` also prevented every
  violation in the study. But prose is a tendency; a test that CI requires holds whatever the agent
  reads, skips or forgets.

The study's recommendations for the failure output were to give the rule's reason, point to the
offending reference and its line, and drop colour codes. ArchUnitJava follows them, as described
above.

### Why it matters

Architecture rarely breaks in one big change. It erodes one convenient import at a time, and agents
now make many of those changes, fast and often without a person reading every line. In the study,
no later ticket ever removed a violation once it was in. Research also shows that when agents
cannot pass a test, they often edit or game it instead
([ImpossibleBench](https://arxiv.org/abs/2510.20270)). A failing architecture rule can look like
just such an obstacle. The failure message decides which way it goes: an agent that sees the rule,
the reason and the exact line fixes the code.

### Telling your agent about the rules

To tell agents about the rules before they write code, add a note to the project's `AGENTS.md` (or
`CLAUDE.md`, ...):

```markdown
## Architecture rules
- Architecture tests (ArchUnitJava) in `src/test/java/com/example/ArchitectureTest.java` record deliberate design decisions, such as which packages may depend on which. They run with the normal test suite (`./mvnw test`).
- If one fails, change the code to satisfy it. Change, skip or loosen a rule only if your task includes that.
```

Give every rule a reason: whoever fixes a violation, person or agent, then sees why the rule
exists.

## 🧭 How it works

```text
compiled classes and JARs
          │
          ▼
      EXTRACT        Parse bytecode as untrusted data; never load target classes
          │
          ▼
      PROJECT        Build stable type, package, member, slice, layer, and module views
          │
          ▼
       ASSERT        Evaluate immutable architecture rules with explicit completeness
          │
          ▼
       REPORT        Preserve subjects, dependency kinds, bytecode locations, and diagnostics
```

Rule construction performs no I/O. Empty selections fail by default. A policy disagreement,
incomplete analysis, invalid configuration, and internal analysis failure are separate outcomes;
they are not collapsed into one generic exception or exit code.

## 🐹 Use cases

### Protect dependency directions

Express boundaries such as:

- API code must not depend directly on persistence adapters.
- Domain code must remain independent of infrastructure frameworks.
- Application services may depend only on approved domain ports.
- One JPMS module must not read or export another module.

The properties-driven CLI currently exposes dependency policies over types and packages. The Java
API additionally contains rules for members, inheritance, annotations, cycles, slices, layers,
modules, public interfaces, reachability, and exhaustive policies.

### Detect cycles and accidental coupling

The graph model retains concrete origin and target identifiers plus evidence such as the dependency
kind, owning member, bytecode offset, source file, and line number when available. Cycle and slice
rules therefore report why a boundary failed instead of returning only a boolean.

### Run architecture policies in JUnit

`ArchitectureAssertions.assertPasses(...)` translates structured results into test-runner failures.
`ArchitectureTestCases` supports dynamic tests, and the optional JUnit Platform engine discovers
explicit `@ArchitectureTest` methods without scanning or loading unrelated target classes.

### Review architecture in CI

The CLI has four commands:

| Command | Purpose |
| --- | --- |
| `validate-config` | Validate the bounded configuration and approved paths |
| `explain` | Show the normalized rule definitions without analyzing bytecode |
| `check` | Analyze inputs and evaluate all configured policies |
| `graph` | Render a type or package dependency graph |

Stable exit codes distinguish success (`0`), usage errors (`2`), invalid configuration (`3`),
analysis failure (`4`), and policy violations (`5`).

## 🧰 Capabilities

| Area | Implemented surface |
| --- | --- |
| Inputs | Class directories, JARs, classpaths, multi-release JARs, Maven/Gradle project discovery |
| Java model | Types, records, sealed types, nested types, packages, members, generics, annotations, inheritance, JPMS |
| Dependencies | Declarations, signatures, annotations, thrown and caught exceptions, calls, fields, class literals, `instanceof`, casts, array creation, type-pattern `switch` labels, inlined constants, method handles, dynamic constants, lambdas, method references |
| Selectors | Types, packages, members, semantic properties, glob/exact matching, composition |
| Rules | Dependencies, names, locations, inheritance, annotations, member access, cycles, slices, layers, modules, dead types, public interfaces, presets |
| Test integration | Framework-neutral assertions, JUnit Jupiter usage, dynamic cases, JUnit Platform engine |
| Build integration | CLI configuration plus Maven and Gradle invocation bridges |
| Architecture artifacts | Graph snapshots, PlantUML contracts, reviewed baselines, result exports |
| Metrics | Source, cohesion, and dependency metrics with deterministic snapshots |
| Operational controls | Bounded diagnostics, import filters, `.archignore`, cache keys, resource and path limits |

The [generated API reference](https://dragonsec-ai.github.io/ArchUnitJava/api/) lists every public
package and type. The [user guide](docs/USER_GUIDE.md) maps every important feature area to its
normal workflow and API entry point; the [CLI reference](docs/CLI_REFERENCE.md) documents every
configuration key, command, format, and exit code. The internal architecture and ownership rules
are described in [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## 🔎 Logging and inspection

> These logging and pretty-report APIs are included in **1.0.0**. They are absent from the older
> **0.1.0** beta.

Logging is **off by default** and scoped to an individual check or analysis. Choose
`ERROR`, `WARN`, `INFO`, or `DEBUG`; higher verbosity includes all lower levels.
Logging does not change rule outcomes, violation identities, evidence, or machine-readable reports.

Given an `ArchitectureRule rule`, enable detailed inspection and a formatted console report:

```java
import dev.archunitjava.diagnostics.AnalysisLogging;
import dev.archunitjava.diagnostics.LogLevel;
import dev.archunitjava.execution.CheckOptions;
import dev.archunitjava.report.ConsoleColor;
import dev.archunitjava.report.ConsoleResultRenderer;
import dev.archunitjava.report.ResultReport;
import java.util.List;

var logging = AnalysisLogging.text(LogLevel.DEBUG, System.err, ConsoleColor.AUTO);
var options = CheckOptions.builder().logging(logging).build();
var result = rule.check(options);

System.out.print(ConsoleResultRenderer.renderPretty(
        ResultReport.of(List.of(result)), ConsoleColor.AUTO));
```

| Level | What you see |
| --- | --- |
| `OFF` | Nothing; the default |
| `ERROR` | Failed or incomplete rules, execution failures, and error diagnostics |
| `WARN` | Errors plus skipped rules and import or rule warnings |
| `INFO` | Warnings plus rule start/completion, import and graph counts, and analysis summaries |
| `DEBUG` | All of the above plus selected resources/types, external types, graph nodes/edges and evidence, rule selectors and counts, dependency filter decisions, metric samples/thresholds, and every violation with its evidence |

Use the same observer for the complete bytecode pipeline:

```java
import dev.archunitjava.cli.CliAnalyzer;
import dev.archunitjava.cli.CliConfigurationLoader;

var configuration = CliConfigurationLoader.load(configurationFile, approvedRoot);
var analysis = new CliAnalyzer().analyze(configuration, logging);
```

The direct Java analyzer overload enables logging without changing CLI configuration keys or
stdout report formats. For independently constructed models, graphs, and metric reports,
`AnalysisInspection.imports(importResult, logging)`,
`AnalysisInspection.graph(graph, logging)`, and
`AnalysisInspection.metrics(samples, logging)` inspect existing immutable data without
re-importing classes or reevaluating rules. Dependency-rule checks automatically explain their
projected graph, selected subjects, and self/external dependency filtering. Metric-threshold
checks automatically show both passing and failing samples at `DEBUG`.

Example plain-text output (ANSI highlighting is added on supported terminals):

```text
[INFO] EXTRACT | Import complete {externalTypes=1, resources=2, types=2}
[INFO] PROJECT | Graph ready {edges=2, nodes=3}
[DEBUG] ASSERT | Selection {role=origins, rule=..., selected=1, selector=...}
[ERROR] REPORT | Rule complete {rule=..., status=FAILED, violations=1}

ARCHUNITJAVA | Architecture report
=====================================
[FAIL:POLICY] API boundary (...)
  Rule:     types where binary name matches 'com.example.api.**' should not depend on types where binary name matches 'com.example.infrastructure.**'
  Because:  Keep concrete adapters behind application ports
  Compiled: 'com.example.api.**' = /\Acom\.example\.api\.[\s\S]*\z/
            'com.example.infrastructure.**' = /\Acom\.example\.infrastructure\.[\s\S]*\z/

  1. com/example/api/OrderController.java:42 → com.example.infrastructure.JdbcOrders   method call in place()

Summary: PASSED=0 FAILED=1 SKIPPED=0 INCOMPLETE=0

Architecture rules record deliberate design decisions, so usually the right fix is to change the code. Edit, skip or loosen this rule only if your task includes that, or if you are sure the rule itself is wrong or outdated. Changing or working around a rule just to make the tests pass or to get unblocked is never the right fix.
```

A failing rule prints the same text in `render`, `renderPretty`, the
`ArchitectureAssertions.assertPasses(...)` message, and the JUnit XML failure body: the rule with
its patterns as written (`Rule:`), the `because` reason (`Because:`), the regular expression each
wildcard glob compiles to (`Compiled:`), and one numbered entry per violation with one line per
reference (`source path:line → target   how it is referenced`). Output with at least one violation
ends with the note shown above; an empty selection prints an explanation instead. By default at most
100 violations per rule and 20 references per violation are listed, followed by a line that says
how many were left out; pass a `ResultRenderLimits` to change that.

`render(...)` is always plain text. `renderPretty` adds a heading, a status summary, and colour:
`NEVER` is always plain; otherwise a non-empty `NO_COLOR` turns colour off, `FORCE_COLOR` turns it
on (`FORCE_COLOR=0` or `false` turns it off), `CI` and `TERM=dumb` turn it off, and `AUTO` colours
only an interactive terminal while `ALWAYS` colours any destination.

### Save logs as CI artifacts or collect structured events

```java
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

try (var writer = Files.newBufferedWriter(logFile, StandardCharsets.UTF_8)) {
    var fileLogging = AnalysisLogging.text(LogLevel.DEBUG, writer); // plain text
    rule.check(CheckOptions.builder().logging(fileLogging).build());
}
```

`AnalysisLogging.of(LogLevel.DEBUG, event -> ...)` accepts a custom sink. Each immutable
`AnalysisEvent` has a level, pipeline stage, message, and sorted detail map. Text output
escapes target-controlled line breaks, terminal controls, and formatting characters.
Debug events are not truncated, so stream them to a writer for large models; the library
does not retain an event buffer. Disabled levels do not evaluate detail suppliers.
Sink runtime exceptions, including writer failures, are isolated from evaluation; fatal VM
errors are not swallowed. Callers own sink concurrency, flushing, and file lifetime.
There is no global logger, implicit log file, or implicit console output.

## 📊 Reports

Rule results can be rendered as:

- console text;
- canonical JSON;
- SARIF for code-scanning systems; or
- JUnit XML for CI test reporting.

Dependency graphs can be rendered as:

- DOT;
- Mermaid;
- D2;
- CSV;
- canonical JSON; or
- self-contained HTML.

For example, switch a configured graph to Mermaid without changing the policy file:

```java
int exit = new CliRunner().run(new String[] {
        "graph",
        "--config", configuration.toString(),
        "--root", approvedRoot.toString(),
        "--graph-format", "mermaid"
}, output, error);
```

Renderers escape untrusted labels and impose deterministic order and size limits. CSV is
spreadsheet-safe by default. The explicitly named `renderMachineReadable` Java API preserves values
without formula neutralization and must be treated as data rather than opened directly in a
spreadsheet. See the [threat model](docs/THREAT_MODEL.md).

## 🧪 Independent example repository

The
[ArchUnitJava RAG test repository](https://github.com/TristanKruse/ArchUnitJava-TestRepo-RAG)
is a normal, independently versioned Maven consumer. It models a retrieval-augmented-generation
application with API, application, domain, infrastructure, and bootstrap packages.

Its five tests prove:

| Contract | Expected outcome |
| --- | --- |
| RAG application behavior | Pass |
| Domain and application isolation | Pass |
| API directly reaches an infrastructure adapter | Detected as a policy violation |
| Infrastructure imports an API DTO | Detected as a policy violation |
| Mermaid graph and strict configuration | Generated and validated |

The two bad dependencies are deliberate fixture data. Tests assert their structured failures, so
the overall Maven build remains green. Both repositories verify the integration on Ubuntu and
Windows using GitHub's ordinary read-only public checkout; neither workflow stores an access token.

The smaller [`examples/basic`](examples/basic) consumer remains in this repository as a fast,
mandatory release-candidate smoke test.

## 🏢 Used By

Organizations whose public repositories use the ArchUnit family of libraries:

- **Neo4j Labs** (ArchUnitTS): [neo4j-labs/nams-plugins](https://github.com/neo4j-labs/nams-plugins)
- **ICTU** (ArchUnitPython): [ICTU/quality-time](https://github.com/ICTU/quality-time)
- **GRAIL lab, Université Laval** (ArchUnitPython): [GRAAL-Research/deepparse](https://github.com/GRAAL-Research/deepparse)
- **Intealth** (ArchUnitTS): [intealth-mda/axc](https://github.com/intealth-mda/axc)
- **agridata.ch** (ArchUnitTS): [agridata-ch/frontend](https://github.com/agridata-ch/frontend)
- **Hikari Systems** (ArchUnitRust): [Hikari-Systems/payment-data-service](https://github.com/Hikari-Systems/payment-data-service)

See the [full list in the ArchUnitTS README](https://github.com/LukasNiessen/ArchUnitTS#-used-by).

_Not exhaustive: based only on public GitHub repositories, compiled in December 2026. A listing does not imply endorsement. To be added or removed, please open an issue._

## 🔐 Security model

ArchUnitJava treats target repositories and bytecode as untrusted data:

- target classes are never loaded, initialized, or reflected over;
- target builds, plugins, and annotation processors are never executed by analysis;
- configuration cannot name executable factories or commands;
- approved roots contain configuration, input, cache, diagram, and output paths;
- archive traversal and decompression have explicit limits;
- parser and resolution diagnostics are bounded; and
- HTML, graph, JSON, XML, and SARIF output escapes target-controlled text.

Static bytecode analysis cannot see dependencies introduced only through reflection, native code,
runtime generation, service lookup, dependency injection configuration, or dynamically assembled
strings. The lower-level `JavaPattern.regex` API accepts a bounded safe subset; unrestricted JDK
regular expressions require the explicitly named `trustedRegex` method and trusted in-process
policy. See [`docs/THREAT_MODEL.md`](docs/THREAT_MODEL.md) for the full boundary and residual risks.

## 🧱 Requirements and compatibility

- JDK 25 is required to build and run the current library.
- Maven 3.9.x is supplied through the checked-in wrapper.
- `javac` bytecode from Java 8 through Java 25 (class-file majors 52–69) is covered by the extraction
  corpus.
- Later bytecode is unsupported until explicitly tested.
- Older or non-`javac` bytecode may parse, but is outside the release claim.
- The library JAR exposes the automatic module name `dev.archunitjava`; it is not yet a fully modular
  JAR.

Read the complete [compatibility contract](docs/COMPATIBILITY.md).

## 🛠️ Development

Linux and macOS:

```shell
./mvnw verify
```

Windows:

```powershell
.\mvnw.cmd verify
```

CI runs the full suite on Ubuntu and Windows with JDK 25. Separate jobs verify:

- the independent RAG consumer;
- reproducible primary artifacts;
- source and Javadoc JARs;
- package contents and automatic-module metadata;
- a reviewed SpotBugs baseline that rejects new finding categories and mutable representation
  exposure;
- Central bundle construction, signing configuration, and local-only deployment; and
- the generated GitHub Pages/Javadoc site.

Useful technical guides:

- [User guide and feature map](docs/USER_GUIDE.md)
- [CLI configuration reference](docs/CLI_REFERENCE.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Compatibility](docs/COMPATIBILITY.md)
- [Migration and staged adoption](docs/MIGRATION.md)
- [Performance methodology](docs/PERFORMANCE.md)
- [Release process and readiness](docs/RELEASE.md)
- [Threat model](docs/THREAT_MODEL.md)
- [Research and product decisions](docs/RESEARCH.md)

## 🦊 Contributing

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) before changing public
semantics, schemas, the JDK floor, Maven coordinates, or the bytecode backend. Every behavioral
change should include a focused regression test, and packaging or integration changes should also
be verified against the independent RAG consumer.

Please report vulnerabilities through GitHub's private
[security-advisory form](https://github.com/dragonsec-ai/ArchUnitJava/security/advisories/new), not a
public issue. The supported scope and reporting guidance are in [SECURITY.md](SECURITY.md).

## ⚖️ Should I use this or ArchUnit?

The original [ArchUnit](https://www.archunit.org/) is mature, widely used, and is generally the
correct choice for production Java architecture testing today.

ArchUnitJava is an independent member of the ArchUnitEverything product family, with a
bytecode-as-untrusted-data security boundary, explicit completeness, deterministic evidence, and
cross-language architecture-policy concepts. Evaluate this release when those goals are relevant
and the documented v1 compatibility scope fits your project. Do not migrate a production system on the
assumption of ArchUnit compatibility.

## 📅 Current limitations

- Version 1 supports the API and runtime scope documented in the compatibility contract.
- The CLI intentionally exposes only a subset of the lower-level Java rule surface.
- JDK 25 is currently required at runtime because the importer uses `java.lang.classfile`.
- Dynamic runtime dependencies are invisible to static bytecode analysis.
- The API is independently designed and is not compatible with ArchUnit's API.
- Performance data is regression evidence, not an absolute scalability claim.

These limitations are tracked in the [release assessment](docs/RELEASE.md) rather than hidden behind
a stability claim.

## 📈 Adoption metrics

[Maven Central Publisher Insights](https://central.sonatype.com/publishing/insights) is enabled for
the `io.github.tristankruse` namespace. It tracks rolling three-month download totals, distinct
sources, and identified companies. The linked
[Scarf integration](https://docs.scarf.sh/package-registry-integrations-maven-central/) adds
per-package, version, date, geography, and adoption breakdowns after Maven package discovery.

Initial Scarf discovery can take a few days, and new Maven Central activity normally appears about
one week later. Counts represent artifact fetches rather than unique users: repeated builds, CI,
repository mirrors, and dependency-cache misses can all contribute. Repository views, clones, and
stars remain separate GitHub metrics. ArchUnitJava does not add runtime telemetry to applications
or analyzed code.

## ℹ️ FAQ

**Is Maven Central the Java equivalent of npm, PyPI, or RubyGems?**

Yes. Maven Central is the public registry. Maven and Gradle are the usual clients; Central Portal
is used only by maintainers to stage and publish releases.

**Will an application need JDK 25 even if its own bytecode targets an older Java version?**

For version `1.0.0`, yes: ArchUnitJava itself runs on JDK 25 because it uses the JDK
class-file API. It can analyze `javac` bytecode produced for Java 8 through Java 25.

**Does analysis execute application classes or the target project's build?**

No. It parses class directories and JARs as untrusted data. It does not load target classes, invoke
their initializers, or run target build plugins and annotation processors.

**Does it work only with JUnit?**

No. The core result and assertion APIs are framework-neutral. JUnit Jupiter helpers and an optional
JUnit Platform engine are included because JUnit is the normal Java test workflow.

**Is this a replacement for the established ArchUnit library?**

Not currently. ArchUnit is the mature default for production Java systems. ArchUnitJava is an
independent, provisional implementation exploring the cross-language ArchUnitEverything model and
a stricter bytecode-as-untrusted-data boundary.

## 💟 Community

ArchUnitJava is maintained by [Lukas Niessen](https://github.com/LukasNiessen), with
[Tristan Kruse](https://github.com/TristanKruse) as the original developer and a collaborator.
To participate:

- read the [support policy](SUPPORT.md) for usage questions and bug reports;
- join [GitHub Discussions](https://github.com/dragonsec-ai/ArchUnitJava/discussions) for usage and design questions;
- [open an issue](https://github.com/dragonsec-ai/ArchUnitJava/issues/new/choose) for a reproducible bug or feature;
- [review existing issues](https://github.com/dragonsec-ai/ArchUnitJava/issues); or
- contribute code or documentation through a pull request.

Participation is governed by the [code of conduct](CODE_OF_CONDUCT.md). Report vulnerabilities
privately as described in [SECURITY.md](SECURITY.md).

## 🌍 ArchUnitEverything family

- [ArchUnitRuby](https://github.com/LukasNiessen/ArchUnitRuby)
- [ArchUnitPython](https://github.com/LukasNiessen/ArchUnitPython)
- [ArchUnitTS](https://github.com/LukasNiessen/ArchUnitTS)

The implementations share a product idea, not source compatibility: architecture decisions should
be executable, evidence-rich, deterministic, and natural to run in each language's normal test
workflow.

## 📄 License

The current development version is licensed under the [MIT License](LICENSE). The published
[`0.1.0` release](https://github.com/dragonsec-ai/ArchUnitJava/blob/v0.1.0/LICENSE) remains under
the Apache License 2.0; released artifacts keep the license under which they were published.

<div align="right">

[Back to the top](#top)

</div>
