package dev.archunitjava.report;

import dev.archunitjava.result.RuleMetadata;
import dev.archunitjava.result.RuleResult;
import dev.archunitjava.result.Severity;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Deterministic plain-text output for people, coding agents, and terminal CI logs. A failing rule
 * prints its sentence, rationale, and compiled globs, then one numbered entry per violation with
 * the exact references to change; the report ends with a short note on how to treat failures.
 */
public final class ConsoleResultRenderer {
    private ConsoleResultRenderer() {}

    public static String render(ResultReport report) {
        return render(report, ResultRenderLimits.defaults());
    }

    public static String render(ResultReport report, ResultRenderLimits limits) {
        ResultReport value = Objects.requireNonNull(report, "report");
        ResultRenderLimits bounds = Objects.requireNonNull(limits, "limits");
        StringBuilder out = new StringBuilder();
        List<RuleResult> results = value.results();
        for (int index = 0; index < results.size(); index++) {
            out.append(statusLine(results.get(index))).append('\n');
            int before = out.length();
            FailureText.appendRule(out, results.get(index), bounds, false, "  ");
            if (out.length() > before && index < results.size() - 1) out.append('\n');
        }
        if (FailureText.hasRuleViolations(results)) {
            out.append('\n').append(FailureText.closingNote(false)).append('\n');
        }
        return out.toString();
    }

    /** Opt-in formatted report; the existing render overloads stay free of ANSI codes. */
    public static String renderPretty(ResultReport report, ConsoleColor color) {
        return renderPretty(report, ResultRenderLimits.defaults(), color, ConsoleColor.terminal(),
                System.getenv());
    }

    /** Renders with explicit limits and terminal context; labels are always escaped before styling. */
    public static String renderPretty(ResultReport report, ResultRenderLimits limits,
            ConsoleColor color, boolean terminal, Map<String, String> environment) {
        Objects.requireNonNull(report, "report");
        Objects.requireNonNull(limits, "limits");
        boolean useColor = Objects.requireNonNull(color, "color").enabled(terminal, environment);
        StringBuilder out = new StringBuilder(ConsoleText.style("ARCHUNITJAVA | Architecture report", "1;36", useColor))
                .append('\n').append("=====================================\n");
        for (RuleResult result : report.results()) {
            String code = switch (result.status()) {
                case PASSED -> "1;32";
                case FAILED, INCOMPLETE -> "1;31";
                case SKIPPED -> "1;33";
            };
            out.append(ConsoleText.style(statusLine(result), code, useColor)).append('\n');
            FailureText.appendRule(out, result, limits, useColor, "  ");
            out.append('\n');
        }
        out.append("Summary:");
        for (var status : dev.archunitjava.result.RuleStatus.values()) {
            out.append(' ').append(status).append('=')
                    .append(report.results().stream().filter(result -> result.status() == status).count());
        }
        out.append('\n');
        if (FailureText.hasRuleViolations(report.results())) {
            out.append('\n').append(FailureText.closingNote(useColor)).append('\n');
        }
        return out.toString();
    }

    /**
     * Marker, name, rule id, and non-default severity. The name is left out when the {@code Rule:}
     * line below repeats it, so the sentence is printed once.
     */
    private static String statusLine(RuleResult result) {
        RuleMetadata metadata = result.metadata();
        boolean repeated = FailureText.printsHeader(result) && FailureText.hasSentence(metadata)
                && metadata.displayName().equals(metadata.description());
        String name = repeated ? ""
                : ConsoleText.sanitize(FailureText.displayName(metadata)) + ' ';
        return marker(result) + ' ' + name + "(" + ConsoleText.sanitize(result.ruleId()) + ")"
                + (metadata.severity() == Severity.ERROR ? "" : " [" + metadata.severity() + "]");
    }

    private static String marker(RuleResult result) {
        return switch (result.status()) {
            case PASSED -> "[PASS]";
            case FAILED -> "[FAIL:POLICY]";
            case SKIPPED -> "[SKIP]";
            case INCOMPLETE -> "[ERROR:ANALYSIS]";
        };
    }
}
