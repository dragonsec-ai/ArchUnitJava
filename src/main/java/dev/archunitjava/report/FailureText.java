package dev.archunitjava.report;

import dev.archunitjava.result.Diagnostic;
import dev.archunitjava.result.RuleMetadata;
import dev.archunitjava.result.RuleResult;
import dev.archunitjava.result.RuleStatus;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Human-readable failure text shared by the console and JUnit XML renderers: the rule header, the
 * numbered violations and empty tests, and the closing note.
 */
final class FailureText {
    /** Printed once per failure message when at least one real rule violation is present. */
    static final String CLOSING_NOTE = "Architecture rules record deliberate design decisions, so usually"
            + " the right fix is to change the code. Edit, skip or loosen this rule only if your task"
            + " includes that, or if you are sure the rule itself is wrong or outdated. Changing or"
            + " working around a rule just to make the tests pass or to get unblocked is never the"
            + " right fix.";

    /** Diagnostic code of the shared empty-selection gate ({@code RuleTerminal.EMPTY_SELECTION_CODE}). */
    static final String EMPTY_SELECTION = "rule.selection.empty";

    private static final Set<String> TARGET_ROLES = Set.of(
            "targets", "relatedLayers", "approvedTypes", "approvedMembers");
    private static final String RULE = "Rule:     ";
    private static final String BECAUSE = "Because:  ";
    private static final String COMPILED = "Compiled: ";

    private FailureText() {}

    /**
     * Appends the header, numbered entries, and remaining diagnostics of one rule. Every line starts
     * with {@code indent}; nothing is appended for a rule that passed without empty tests or notes.
     */
    static void appendRule(
            StringBuilder out, RuleResult result, ResultRenderLimits limits, boolean color, String indent) {
        List<Diagnostic> emptyTests = result.diagnostics().stream()
                .filter(diagnostic -> diagnostic.code().equals(EMPTY_SELECTION))
                .toList();
        List<Diagnostic> others = result.diagnostics().stream()
                .filter(diagnostic -> !diagnostic.code().equals(EMPTY_SELECTION))
                .toList();
        if (printsHeader(result)) {
            List<String> header = header(result.metadata(), color);
            header.forEach(line -> out.append(indent).append(line).append('\n'));
            if (!header.isEmpty()) out.append('\n');
        }
        List<List<String>> entries = new ArrayList<>();
        emptyTests.forEach(diagnostic -> entries.add(emptyTest(diagnostic, result.metadata().description(), color)));
        int count = Math.min(result.violations().size(), limits.maxViolationsPerRule());
        for (int index = 0; index < count; index++) {
            entries.add(ViolationText.lines(result.violations().get(index), limits.maxEvidencePerViolation(), color));
        }
        for (int index = 0; index < entries.size(); index++) {
            String number = (index + 1) + ".";
            List<String> lines = entries.get(index);
            out.append(indent).append(ConsoleText.style(number, "1;31", color)).append(' ')
                    .append(lines.getFirst()).append('\n');
            String continuation = indent + " ".repeat(number.length() + 1);
            lines.stream().skip(1).forEach(line -> out.append(continuation).append(line).append('\n'));
        }
        omitted(out, indent, "violations", result.violations().size() - count);
        int shown = Math.min(others.size(), limits.maxDiagnosticsPerRule());
        for (int index = 0; index < shown; index++) {
            Diagnostic diagnostic = others.get(index);
            out.append(indent).append("! ").append(ConsoleText.sanitize(diagnostic.code())).append(" [")
                    .append(diagnostic.severity()).append("] ")
                    .append(ConsoleText.sanitize(diagnostic.context().toString())).append('\n');
        }
        omitted(out, indent, "diagnostics", others.size() - shown);
    }

    /** True when the rule's header and entries are printed: it failed or selected nothing. */
    static boolean printsHeader(RuleResult result) {
        return result.status() == RuleStatus.FAILED || result.status() == RuleStatus.INCOMPLETE
                || result.diagnostics().stream().anyMatch(diagnostic -> diagnostic.code().equals(EMPTY_SELECTION));
    }

    /**
     * True when the description is a rule sentence. Results created from a bare rule id
     * ({@code RuleMetadata.of(id, id)}) have none, so no {@code Rule:} line is printed for them.
     */
    static boolean hasSentence(RuleMetadata metadata) {
        return !metadata.description().equals(metadata.semanticIdentity());
    }

    /** {@code Rule:}, {@code Because:}, and {@code Compiled:} lines, labels padded to one column. */
    static List<String> header(RuleMetadata metadata, boolean color) {
        RuleText.Parsed sentence = hasSentence(metadata)
                ? RuleText.parse(metadata.description()) : new RuleText.Parsed("", List.of(), "");
        List<String> lines = new ArrayList<>();
        if (hasSentence(metadata)) {
            lines.add(ConsoleText.style(RULE, "2", color)
                    + ConsoleText.style(ConsoleText.sanitize(sentence.text()), "1", color));
        }
        metadata.rationale().ifPresent(reason -> lines.add(ConsoleText.style(BECAUSE, "2", color)
                + ConsoleText.sanitize(reason)));
        List<String> compiled = RuleText.compiled(sentence.patterns());
        for (int index = 0; index < compiled.size(); index++) {
            String label = index == 0 ? COMPILED : " ".repeat(COMPILED.length());
            lines.add(ConsoleText.style(label + ConsoleText.sanitize(compiled.get(index)), "2", color));
        }
        return lines;
    }

    /** True when a failure message must end with the closing note. */
    static boolean hasRuleViolations(Collection<RuleResult> results) {
        return results.stream().anyMatch(result -> !result.violations().isEmpty());
    }

    static String closingNote(boolean color) {
        return ConsoleText.style(CLOSING_NOTE, "2", color);
    }

    /** Display text for a rule name or sentence: generated pattern records become the patterns as written. */
    static String displayText(String value) {
        return RuleText.parse(value).text();
    }

    /**
     * The name a report shows for a rule: a name the user gave is shown exactly as written; only a
     * generated name (the rule sentence) is put into words.
     */
    static String displayName(RuleMetadata metadata) {
        return hasSentence(metadata) && metadata.displayName().equals(metadata.description())
                ? displayText(metadata.displayName()) : metadata.displayName();
    }

    /**
     * The four-line empty-test explanation for one {@code rule.selection.empty} diagnostic. The
     * noun comes from what the selector selects, never from pattern content; {@code description} is
     * the rule sentence, which names the kind of a selection that starts with a shared attribute.
     */
    static List<String> emptyTest(Diagnostic diagnostic, String description, boolean color) {
        String selector = diagnostic.context().getOrDefault("selector", "");
        String role = diagnostic.context().getOrDefault("role", "subjects");
        RuleText.Parsed parsed = RuleText.parse(selector);
        String[] noun = selector.startsWith(MEASURED) ? measured(description) : noun(parsed.skeleton(), selector, description);
        String first;
        if (selector.isBlank() || selector.startsWith(MEASURED)) {
            first = "Empty test: this rule found no " + noun[1] + " to check, so it checks nothing.";
        } else {
            String none = NONE.get(selector);
            String patterns = none != null ? none
                    : onlyPatterns(parsed.skeleton()) ? String.join(" or ", parsed.patterns().stream()
                            .map(RuleText.Pattern::asWritten).toList())
                    : parsed.text();
            String scope = TARGET_ROLES.contains(role) ? "the dependencies this rule targets"
                    : role.equals("entryPoints") ? "the entry points this rule starts from"
                    : "the " + noun[1] + " this rule checks";
            first = "Empty test: no " + noun[0] + " matches " + patterns + " (" + scope
                    + "), so it checks nothing.";
        }
        return List.of(
                ConsoleText.style(ConsoleText.sanitize(first), "33", color),
                "This check is deliberate: a rule that selects no " + noun[1]
                        + " always passes and protects nothing.",
                "Usually the pattern has a typo, or the " + noun[1] + " were moved or renamed.",
                "If the selection is meant to be empty, or you have another clear reason, you can turn"
                        + " this check off with CheckOptions.builder().allowEmptySelection(true)"
                        + " (CLI: emptySelection=allow).");
    }

    /** Selector text of a metric threshold rule, which measures every subject of its metric. */
    private static final String MEASURED = "subjects measured for ";

    /** The selectors that select nothing on purpose, by the API call that creates them. */
    private static final java.util.Map<String, String> NONE = java.util.Map.of(
            "no types", "TypeSelector.none()",
            "no packages", "PackageSelector.none()",
            "no declared members", "MemberSelector.none()",
            "no modules", "ModuleSelector.none()",
            "no layers", "LayerSelector.none()");

    /** A skeleton made only of attribute patterns joined by OR, such as {@code anyOf} builds. */
    private static final java.util.regex.Pattern ONLY_PATTERNS;

    static {
        String condition = "(?:binary name|canonical name|simple name|package name|resource path|member name"
                + "|module name) matches \uE000[0-9]+\uE001";
        ONLY_PATTERNS = java.util.regex.Pattern.compile(
                condition + "|\\(" + condition + "(?: OR " + condition + ")+\\)");
    }

    private static boolean onlyPatterns(String skeleton) {
        return ONLY_PATTERNS.matcher(skeleton).matches();
    }

    /** The noun for a metric rule's subjects, from the sentence that begins its description. */
    private static String[] measured(String description) {
        if (description.startsWith("packages ")) return new String[] {"package", "packages"};
        if (description.startsWith("source files ")) return new String[] {"source file", "source files"};
        if (description.startsWith("types ")) return new String[] {"class", "classes"};
        if (description.startsWith("components ") || description.startsWith("the component graph ")) {
            return new String[] {"component", "components"};
        }
        return new String[] {"subject", "subjects"};
    }

    /**
     * Singular and plural noun for what a selector selects, read from the generated text before the
     * first pattern. {@code package name matches} starts both type and package selections; the rule
     * sentence tells them apart ("types where ..." or "packages where ...").
     */
    static String[] noun(String skeleton, String selector, String description) {
        String value = skeleton.strip();
        while (value.startsWith("(") || value.startsWith("NOT (") || value.startsWith("AND [")) {
            value = value.substring(value.startsWith("(") ? 1 : 5).strip();
        }
        if (value.startsWith("package name matches")) {
            if (description.contains("types where " + selector)) return new String[] {"class", "classes"};
            return new String[] {"package", "packages"};
        }
        if (startsWithAny(value, "members", "member ", "code units", "fields of type",
                "all declared members", "no declared members", "parameters of", "declared by", "declared in")) {
            return new String[] {"member", "members"};
        }
        if (startsWithAny(value, "packages", "named packages", "unnamed package", "all packages", "no packages")) {
            return new String[] {"package", "packages"};
        }
        if (startsWithAny(value, "layers", "all layers", "no layers")) return new String[] {"layer", "layers"};
        if (startsWithAny(value, "slices", "all slices")) return new String[] {"slice", "slices"};
        if (startsWithAny(value, "module", "all modules", "no modules")) {
            return new String[] {"module", "modules"};
        }
        if (value.startsWith("PlantUML")) return new String[] {"component", "components"};
        if (startsWithAny(value, "subjects", "union of")) return new String[] {"subject", "subjects"};
        return new String[] {"class", "classes"};
    }

    private static boolean startsWithAny(String value, String... prefixes) {
        for (String prefix : prefixes) {
            if (value.startsWith(prefix)) return true;
        }
        return false;
    }

    private static void omitted(StringBuilder out, String indent, String kind, int count) {
        if (count > 0) out.append(indent).append("... ").append(count).append(" more ").append(kind).append('\n');
    }
}
