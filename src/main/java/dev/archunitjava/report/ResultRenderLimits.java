package dev.archunitjava.report;

/** Optional bounds for human-oriented result renderers. */
public record ResultRenderLimits(
        int maxViolationsPerRule, int maxEvidencePerViolation, int maxDiagnosticsPerRule) {
    public ResultRenderLimits {
        if (maxViolationsPerRule < 0 || maxEvidencePerViolation < 0
                || maxDiagnosticsPerRule < 0) {
            throw new IllegalArgumentException("Result render limits must not be negative");
        }
    }

    /**
     * Lists every violation and every reference, because each one is something to fix; output
     * stays proportional to the analyzed input. Diagnostics are capped at 100 per rule.
     */
    public static ResultRenderLimits defaults() {
        return new ResultRenderLimits(Integer.MAX_VALUE, Integer.MAX_VALUE, 100);
    }
}
