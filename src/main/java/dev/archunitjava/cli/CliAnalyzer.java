package dev.archunitjava.cli;

import dev.archunitjava.importer.ClassFileInput;
import dev.archunitjava.diagnostics.AnalysisInspection;
import dev.archunitjava.diagnostics.AnalysisLogging;
import dev.archunitjava.diagnostics.LogLevel;
import dev.archunitjava.graph.LocationId;
import dev.archunitjava.importer.ClassPathImportResolver;
import dev.archunitjava.importer.ImportResolutionResult;
import dev.archunitjava.importer.InputDiagnosticCode;
import dev.archunitjava.model.JavaConstantEvidenceKind;
import dev.archunitjava.model.JavaType;
import dev.archunitjava.model.TypeModelResult;
import dev.archunitjava.report.ResultReport;
import dev.archunitjava.result.Diagnostic;
import dev.archunitjava.result.RuleResult;
import dev.archunitjava.result.Severity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/** Direct Java API for the same bounded import and rule evaluation performed by the CLI. */
public final class CliAnalyzer {
    /** Warning code for a class whose reference lines were cut at the evidence limit. */
    private static final String OMITTED_REFERENCE_LINES = "cli.evidence.REFERENCE_LINES_OMITTED";

    public CliAnalysisResult analyze(CliConfiguration configuration) {
        CliConfiguration config = Objects.requireNonNull(configuration, "configuration");
        return analyze(config, config.checkOptions().logging());
    }

    /** Analyze with an explicit observer without changing the configuration or result schema. */
    public CliAnalysisResult analyze(CliConfiguration configuration, AnalysisLogging logging) {
        CliConfiguration config = Objects.requireNonNull(configuration, "configuration");
        AnalysisLogging log = Objects.requireNonNull(logging, "logging");
        var options = log == config.checkOptions().logging() ? config.checkOptions()
                : config.checkOptions().toBuilder().logging(log).build();
        log.emit(LogLevel.INFO, "EXTRACT", "Import started", () -> Map.of("inputs", "" + config.inputs().size()));
        var imports = new ClassPathImportResolver().resolve(config.inputs().stream()
                .map(ClassFileInput::path).toList());
        AnalysisInspection.imports(imports, log);
        var graph = CliGraphBuilder.build(imports.model());
        AnalysisInspection.graph(graph, log);
        var failures = importFailures(imports);
        var omitted = omittedReferenceLines(imports.model());
        omitted.values().forEach(note -> log.emit(LogLevel.WARN, "EXTRACT", "Reference lines omitted",
                note.diagnostic()::context));
        var results = CliRuleFactory.createRules(config, imports.model(), graph).stream()
                .map(rule -> rule.check(options))
                .map(result -> withOmittedReferenceLines(result, omitted))
                .map(result -> withImportDiagnostics(result, failures,
                        config.checkOptions().allowIncompleteAnalysis()))
                .toList();
        if (!failures.isEmpty()) results.forEach(result -> AnalysisInspection.result(result, log));
        log.emit(failures.isEmpty() ? LogLevel.INFO : LogLevel.WARN, "REPORT", "Analysis complete", () -> Map.of("rules", "" + results.size(),
                "passed", "" + results.stream().filter(RuleResult::passed).count(),
                "importFailures", "" + failures.size()));
        return new CliAnalysisResult(imports, graph, ResultReport.of(results));
    }

    static List<Diagnostic> importFailures(ImportResolutionResult imports) {
        List<Diagnostic> failures = new ArrayList<>();
        imports.assembly().diagnostics().stream()
                .filter(value -> incompleteInput(value.code()))
                .forEach(value -> failures.add(importDiagnostic(
                        "cli.input." + value.code().name(), value.input(), value.context())));
        imports.model().classFileDiagnostics().forEach(value -> failures.add(importDiagnostic(
                "cli.classfile." + value.code().name(), value.resourceName(), value.context())));
        imports.model().diagnostics().forEach(value -> failures.add(importDiagnostic(
                "cli.model." + value.code().name(), value.resourceName(), value.context())));
        return failures.stream().distinct().sorted().toList();
    }

    private static boolean incompleteInput(InputDiagnosticCode code) {
        return switch (code) {
            case ARCHIVE_RESOURCE_REJECTED, DIAGNOSTIC_LIMIT_REACHED, INVALID_IGNORE_RULE,
                    INVALID_RESOURCE_NAME, IO_FAILURE, MISSING_INPUT, RESOURCE_LIMIT_EXCEEDED,
                    UNREADABLE_INPUT, UNSUPPORTED_INPUT -> true;
            // These record the documented classpath selection and exclusion policy.
            case DUPLICATE_INPUT, DUPLICATE_RESOURCE, MANIFEST_CLASS_PATH_REJECTED,
                    MULTI_RELEASE_ENTRY_IGNORED, NESTED_ARCHIVE_REJECTED, RESOURCE_EXCLUDED,
                    SYMLINK_SKIPPED -> false;
        };
    }

    /**
     * A warning per class whose constant-pool evidence reached its limit, keyed by the class's
     * location. The limit keeps the first line of every type a class names (per kind of
     * reference) before anything else, so usually only further lines of the same reference are
     * left out, and every dependency and rule outcome is complete. Only a class that names more
     * types than the limit can lose dependencies, and its warning says so.
     */
    static Map<LocationId, OmittedLines> omittedReferenceLines(TypeModelResult model) {
        Map<LocationId, OmittedLines> notes = new TreeMap<>(Comparator.comparing(LocationId::resourcePath));
        for (JavaType type : model.types()) {
            var evidence = type.constantPoolEvidence();
            if (!evidence.truncated()) continue;
            // the limit fills in tiers, so anything kept beyond the first site of each type means
            // that every type kept its first site
            Set<String> named = new HashSet<>();
            boolean everyTypeKept = evidence.constants().stream().anyMatch(value ->
                    !namesType(value.kind()) || !named.add(value.kind() + "\0" + value.descriptor()));
            Map<String, String> context = new TreeMap<>();
            context.put("found", Integer.toString(evidence.originalEvidenceCount()));
            context.put("kept", Integer.toString(evidence.constants().size()));
            context.put("note", everyTypeKept
                    ? "Every type this class references keeps at least one line, but further lines of"
                            + " the same reference are left out. Fix the listed lines and run again to see the rest."
                    : "This class references more types than the limit, so some of its dependencies may be"
                            + " missing and a passing rule may be wrong.");
            context.put("resource", type.location().resource().entry());
            context.put("type", type.binaryName());
            notes.put(type.location().resource().locationId(), new OmittedLines(
                    new Diagnostic(OMITTED_REFERENCE_LINES, Severity.WARNING, context), everyTypeKept));
        }
        return notes;
    }

    private static boolean namesType(JavaConstantEvidenceKind kind) {
        return switch (kind) {
            case CLASS_LITERAL, INSTANCEOF, CHECKCAST, ARRAY_CREATION, CLASS_REFERENCE -> true;
            case METHOD_TYPE, METHOD_HANDLE, DYNAMIC_CONSTANT -> false;
        };
    }

    /** The warning for one class, and whether every type it names kept at least one line. */
    record OmittedLines(Diagnostic diagnostic, boolean everyTypeKept) {}

    /**
     * Adds a class's warning where it matters: to each result whose violations list lines of that
     * class, or to every result when the class may have lost dependencies.
     */
    private static RuleResult withOmittedReferenceLines(
            RuleResult result, Map<LocationId, OmittedLines> omitted) {
        if (omitted.isEmpty()) return result;
        List<Diagnostic> diagnostics = new ArrayList<>(result.diagnostics());
        omitted.forEach((location, note) -> {
            boolean listed = result.violations().stream()
                    .flatMap(violation -> violation.evidence().stream())
                    .anyMatch(evidence -> evidence.location().equals(location));
            if (listed || !note.everyTypeKept()) diagnostics.add(note.diagnostic());
        });
        if (diagnostics.size() == result.diagnostics().size()) return result;
        return switch (result.status()) {
            case PASSED -> RuleResult.passed(result.metadata(), diagnostics);
            case FAILED -> RuleResult.failed(result.metadata(), result.violations(), diagnostics);
            case SKIPPED -> RuleResult.skipped(result.metadata(), diagnostics);
            case INCOMPLETE -> RuleResult.incomplete(result.metadata(), result.violations(), diagnostics);
        };
    }

    private static Diagnostic importDiagnostic(
            String code, String resource, Map<String, String> context) {
        Map<String, String> details = new TreeMap<>(context);
        details.put("resource", resource);
        return new Diagnostic(code, Severity.ERROR, details);
    }

    private static RuleResult withImportDiagnostics(
            RuleResult result, List<Diagnostic> failures, boolean allowIncomplete) {
        if (failures.isEmpty()) return result;
        List<Diagnostic> diagnostics = new ArrayList<>(result.diagnostics());
        for (Diagnostic failure : failures) {
            diagnostics.add(allowIncomplete
                    ? new Diagnostic(failure.code(), Severity.WARNING, failure.context()) : failure);
        }
        if (!allowIncomplete) {
            return RuleResult.incomplete(result.metadata(), result.violations(), diagnostics);
        }
        return switch (result.status()) {
            case PASSED -> RuleResult.passed(result.metadata(), diagnostics);
            case FAILED -> RuleResult.failed(result.metadata(), result.violations(), diagnostics);
            case SKIPPED -> RuleResult.skipped(result.metadata(), diagnostics);
            case INCOMPLETE -> RuleResult.incomplete(result.metadata(), result.violations(), diagnostics);
        };
    }
}
