package dev.archunitjava.report;

/** Explicit bounds for human-oriented result renderers. */
public record ResultRenderLimits(
        int maxViolationsPerRule, int maxEvidencePerViolation, int maxDiagnosticsPerRule) {
    public ResultRenderLimits {
        if (maxViolationsPerRule < 0 || maxEvidencePerViolation < 0
                || maxDiagnosticsPerRule < 0) {
            throw new IllegalArgumentException("Result render limits must not be negative");
        }
    }

    /**
     * At most 100 violations per rule, 20 references per violation, and 100 diagnostics per rule;
     * renderers end each list they shorten with a line that says how many entries were left out.
     */
    public static ResultRenderLimits defaults() {
        return new ResultRenderLimits(100, 20, 100);
    }
}
