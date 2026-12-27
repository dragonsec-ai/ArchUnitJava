package dev.archunitjava.metrics;

import dev.archunitjava.result.Diagnostic;
import dev.archunitjava.diagnostics.AnalysisInspection;
import dev.archunitjava.diagnostics.LogLevel;
import dev.archunitjava.result.RuleMetadata;
import dev.archunitjava.result.RuleResult;
import dev.archunitjava.result.Violation;
import dev.archunitjava.result.ViolationId;
import dev.archunitjava.result.ViolationSubject;
import dev.archunitjava.rules.ArchitectureRule;
import dev.archunitjava.rules.ArchitectureRules;
import dev.archunitjava.rules.RuleTerminal;
import dev.archunitjava.selector.SelectorDescription;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Architecture rules that emit one structured violation for every subject outside a typed limit. */
public final class MetricThresholdRules {
    private MetricThresholdRules() {}

    public static ArchitectureRule enforce(
            Collection<MetricSample> samples, MetricThreshold threshold) {
        MetricThreshold limit = Objects.requireNonNull(threshold, "threshold");
        TreeMap<String, MetricSample> selected = new TreeMap<>();
        Objects.requireNonNull(samples, "samples").stream()
                .map(value -> Objects.requireNonNull(value, "sample"))
                .filter(value -> value.metric() == limit.metric())
                .forEach(value -> {
                    MetricSample previous = selected.putIfAbsent(
                            value.subject().stableKey(), value);
                    if (previous != null) {
                        throw new IllegalArgumentException(
                                "duplicate metric subject: " + value.subject().stableKey());
                    }
                });
        List<MetricSample> values = List.copyOf(selected.values());
        String identity = "metric-threshold:" + limit.metric() + ':' + limit.comparison()
                + ':' + limit.limit().stableValue() + ':' + limit.limit().unit();
        String description = sentence(limit);
        return ArchitectureRules.define(identity, description, (metadata, options) -> {
                AnalysisInspection.metrics(values, options.logging());
                options.logging().emit(LogLevel.DEBUG, "ASSERT", "Metric threshold", () -> Map.of(
                        "metric", limit.metric().name(), "comparison", limit.comparison().name(),
                        "limit", limit.limit().stableValue(), "unit", limit.limit().unit().name()));
                return RuleTerminal.evaluate(
                        metadata,
                        options,
                        new SelectorDescription("subjects measured for " + limit.metric()),
                        values.size(),
                        diagnostics -> evaluate(metadata, values, limit, diagnostics));
        });
    }

    /** For example {@code "types should have at most 4 members"}. */
    private static String sentence(MetricThreshold limit) {
        String value = limit.limit().stableValue();
        String bound = (limit.comparison() == MetricComparison.AT_MOST ? "at most " : "at least ") + value;
        String count = bound + " " + switch (limit.metric()) {
            case PACKAGE_TYPE_COUNT -> noun(value, "type", "types");
            case TYPE_MEMBER_COUNT -> noun(value, "member", "members");
            case TYPE_FIELD_COUNT -> noun(value, "field", "fields");
            case TYPE_METHOD_COUNT -> noun(value, "method", "methods");
            case TYPE_CONSTRUCTOR_COUNT -> noun(value, "constructor", "constructors");
            case TYPE_STATIC_INITIALIZER_COUNT -> noun(value, "static initializer", "static initializers");
            case TYPE_RECORD_COMPONENT_COUNT -> noun(value, "record component", "record components");
            case SOURCE_PHYSICAL_LINES -> noun(value, "line", "lines");
            case SOURCE_BLANK_LINES -> noun(value, "blank line", "blank lines");
            case SOURCE_COMMENT_LINES -> noun(value, "comment line", "comment lines");
            case SOURCE_CODE_LINES -> noun(value, "line of code", "lines of code");
            case CK_LCOM1 -> noun(value, "method pair", "method pairs");
            default -> "";
        };
        return switch (limit.metric()) {
            case PACKAGE_TYPE_COUNT -> "packages should contain " + count;
            case TYPE_MEMBER_COUNT, TYPE_FIELD_COUNT, TYPE_METHOD_COUNT, TYPE_CONSTRUCTOR_COUNT,
                    TYPE_STATIC_INITIALIZER_COUNT, TYPE_RECORD_COMPONENT_COUNT ->
                    "types should have " + count;
            case SOURCE_PHYSICAL_LINES, SOURCE_BLANK_LINES, SOURCE_COMMENT_LINES, SOURCE_CODE_LINES ->
                    "source files should have " + count;
            case CK_LCOM1 -> "types should have an LCOM1 of " + count;
            case LCOM4 -> "types should have an LCOM4 of " + bound;
            case HENDERSON_SELLERS_LCOM -> "types should have a Henderson-Sellers LCOM of " + bound;
            case AFFERENT_COUPLING -> "components should have an afferent coupling of " + bound;
            case EFFERENT_COUPLING -> "components should have an efferent coupling of " + bound;
            case INSTABILITY -> "components should have an instability of " + bound;
            case ABSTRACTNESS -> "components should have an abstractness of " + bound;
            case DISTANCE_FROM_MAIN_SEQUENCE ->
                    "components should have a distance from the main sequence of " + bound;
            case CUMULATIVE_COMPONENT_DEPENDENCY ->
                    "the component graph should have a cumulative component dependency of " + bound;
            case AVERAGE_COMPONENT_DEPENDENCY ->
                    "the component graph should have an average component dependency of " + bound;
            case RELATIVE_AVERAGE_COMPONENT_DEPENDENCY ->
                    "the component graph should have a relative average component dependency of " + bound;
            case NORMALIZED_CUMULATIVE_COMPONENT_DEPENDENCY ->
                    "the component graph should have a normalized cumulative component dependency of "
                            + bound;
        };
    }

    private static String noun(String value, String singular, String plural) {
        return value.equals("1") ? singular : plural;
    }

    private static RuleResult evaluate(
            RuleMetadata metadata,
            List<MetricSample> samples,
            MetricThreshold threshold,
            List<Diagnostic> diagnostics) {
        List<Violation> violations = new ArrayList<>();
        for (MetricSample sample : samples) {
            if (!threshold.violatedBy(sample)) continue;
            violations.add(new Violation(
                    new ViolationId(metadata.semanticIdentity() + ':' + sample.subject().stableKey()),
                    "metric.threshold",
                    metadata.severity(),
                    List.of(new ViolationSubject("subject", sample.subject())),
                    List.of(),
                    Map.of(
                            "actual", sample.amount().stableValue(),
                            "comparison", threshold.comparison().name(),
                            "limit", threshold.limit().stableValue(),
                            "metric", threshold.metric().name(),
                            "unit", threshold.limit().unit().name())));
        }
        return violations.isEmpty()
                ? RuleResult.passed(metadata, diagnostics)
                : RuleResult.failed(metadata, violations, diagnostics);
    }
}
