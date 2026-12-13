package dev.archunitjava.report;

import dev.archunitjava.pattern.PatternDomain;
import dev.archunitjava.pattern.PatternSyntax;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Presentation of generated rule and selector text. Pattern records embedded in that text are shown
 * as the patterns were written ({@code 'glob'} or {@code /regex/}); the underlying text, rule
 * identities, and matching are unchanged.
 */
final class RuleText {
    private static final String TOKEN = "PatternDescription[syntax=";
    private static final String DOMAIN = ", domain=";
    private static final String EXPRESSION = ", expression=";
    private static final String REGEX_METACHARACTERS = "\\^$.|?*+()[]{}";
    /** Private-use characters marking a pattern while the surrounding text is put into words. */
    private static final char PLACEHOLDER_START = '\uE000';
    private static final char PLACEHOLDER_END = '\uE001';

    private RuleText() {}

    /** One pattern found in generated text. */
    record Pattern(PatternSyntax syntax, PatternDomain domain, String expression) {
        String asWritten() {
            return syntax == PatternSyntax.REGEX || syntax == PatternSyntax.TRUSTED_REGEX
                    ? "/" + expression + "/" : "'" + expression + "'";
        }
    }

    /**
     * Generated text with its patterns rewritten, the patterns in order of appearance, and the
     * skeleton: the generated text with each pattern replaced by a numbered marker. When the
     * patterns cannot be told apart from the text around them for certain, the text is shown
     * unchanged, there are no patterns, and the skeleton is the text itself.
     */
    record Parsed(String text, List<Pattern> patterns, String skeleton) {
        /** The marker standing for pattern {@code index} in the skeleton. */
        static String marker(int index) {
            return PLACEHOLDER_START + Integer.toString(index) + PLACEHOLDER_END;
        }
    }

    /**
     * Patterns become their written form and the internal forms of generated selector text become
     * words ({@link SelectorPhrases}); pattern expressions themselves are never rewritten. A pattern
     * expression may contain any text, so a pattern counts as delimited only when exactly one
     * reading of the whole text is consistent; otherwise the text is shown exactly as it is.
     */
    static Parsed parse(String text) {
        if (text.indexOf(PLACEHOLDER_START) >= 0 || text.indexOf(PLACEHOLDER_END) >= 0) {
            return new Parsed(text, List.of(), text);
        }
        List<int[]> spans = text.contains(TOKEN) ? delimit(text) : List.of();
        if (spans == null) return new Parsed(text, List.of(), text);
        StringBuilder skeleton = new StringBuilder(text.length());
        List<Pattern> patterns = new ArrayList<>();
        int from = 0;
        for (int[] span : spans) {
            skeleton.append(text, from, span[0]).append(Parsed.marker(patterns.size()));
            patterns.add(pattern(text, span[0], span[1]));
            from = span[1] + 1;
        }
        skeleton.append(text, from, text.length());
        String display = SelectorPhrases.display(skeleton.toString());
        StringBuilder shown = new StringBuilder(display.length());
        int index = 0;
        while (index < display.length()) {
            int start = display.indexOf(PLACEHOLDER_START, index);
            int end = start < 0 ? -1 : display.indexOf(PLACEHOLDER_END, start);
            if (end < 0) break;
            shown.append(display, index, start)
                    .append(patterns.get(Integer.parseInt(display.substring(start + 1, end))).asWritten());
            index = end + 1;
        }
        return new Parsed(shown.append(display, index, display.length()).toString(),
                List.copyOf(patterns), skeleton.toString());
    }

    /**
     * {@code Compiled:} lines for every glob with a wildcard, deduplicated. Regex, exact, and
     * wildcard-free patterns are omitted because they match exactly what is written.
     */
    static List<String> compiled(List<Pattern> patterns) {
        Map<String, String> lines = new LinkedHashMap<>();
        for (Pattern pattern : patterns) {
            if (pattern.syntax() != PatternSyntax.GLOB || !hasWildcard(pattern.expression())) continue;
            String key = pattern.domain().name() + '\0' + pattern.expression();
            if (lines.containsKey(key)) continue;
            displayGlobRegex(pattern.domain(), pattern.expression()).ifPresent(regex ->
                    lines.put(key, pattern.asWritten() + " = /" + regex + "/"));
        }
        return List.copyOf(lines.values());
    }

    /**
     * A readable regular expression with exactly the semantics of {@code JavaPattern.glob}: the
     * matcher quotes every literal code point with {@code \Q..\E}; this form escapes only regex
     * metacharacters. It is used for display only and never for matching.
     */
    static java.util.Optional<String> displayGlobRegex(PatternDomain domain, String expression) {
        char separator = domain.separator();
        StringBuilder regex = new StringBuilder("\\A");
        for (int offset = 0; offset < expression.length();) {
            int codePoint = expression.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint == '\\') {
                if (offset == expression.length()) return java.util.Optional.empty();
                int escaped = expression.codePointAt(offset);
                offset += Character.charCount(escaped);
                literal(regex, escaped);
            } else if (codePoint == '*') {
                if (offset < expression.length() && expression.codePointAt(offset) == '*') {
                    offset += 1;
                    regex.append("[\\s\\S]*");
                } else {
                    regex.append("[^").append(separator).append("]*");
                }
            } else if (codePoint == '?') {
                regex.append("[^").append(separator).append(']');
            } else {
                literal(regex, codePoint);
            }
        }
        return java.util.Optional.of(regex.append("\\z").toString());
    }

    private static boolean hasWildcard(String expression) {
        for (int index = 0; index < expression.length(); index++) {
            char character = expression.charAt(index);
            if (character == '\\') {
                index++;
            } else if (character == '*' || character == '?') {
                return true;
            }
        }
        return false;
    }

    private static void literal(StringBuilder regex, int codePoint) {
        if (codePoint < 128 && REGEX_METACHARACTERS.indexOf(codePoint) >= 0) regex.append('\\');
        regex.appendCodePoint(codePoint);
    }

    /**
     * The {@code [start, closing bracket]} span of every pattern record, or null when the text
     * does not have exactly one consistent reading. Every valid record header starts a pattern, and
     * an expression never contains a header. A record ends at a {@code ]} followed by the end of
     * the text, a space, a comma, or a closing bracket, and the text between records must keep its
     * own brackets and parentheses balanced (array descriptors such as {@code [I} aside).
     */
    private static List<int[]> delimit(String text) {
        List<Integer> headers = new ArrayList<>();
        for (int start = text.indexOf(TOKEN); start >= 0; start = text.indexOf(TOKEN, start + 1)) {
            if (expressionStart(text, start) > 0) headers.add(start);
        }
        if (headers.isEmpty()) return List.of();
        Search search = new Search(text, headers);
        search.run(0, 0, new ArrayDeque<>(), new ArrayList<>());
        return search.solutions == 1 && !search.exhausted ? search.found : null;
    }

    /** Backtracking over the possible ends of each record, counting consistent readings up to two. */
    private static final class Search {
        private static final int BUDGET = 200_000;
        private final String text;
        private final List<Integer> headers;
        private int steps;
        private int solutions;
        private boolean exhausted;
        private List<int[]> found;

        Search(String text, List<Integer> headers) {
            this.text = text;
            this.headers = headers;
        }

        void run(int header, int from, ArrayDeque<Character> open, List<int[]> spans) {
            if (solutions > 1 || exhausted) return;
            int next = header < headers.size() ? headers.get(header) : text.length();
            ArrayDeque<Character> stack = open.clone();
            if (!outside(from, next, stack)) return;
            if (header == headers.size()) {
                if (stack.isEmpty() && ++solutions == 1) found = List.copyOf(spans);
                return;
            }
            int limit = header + 1 < headers.size() ? headers.get(header + 1) : text.length();
            int expression = expressionStart(text, next);
            for (int end = text.indexOf(']', expression + 1); end >= 0 && end < limit;
                    end = text.indexOf(']', end + 1)) {
                if (++steps > BUDGET) {
                    exhausted = true;
                    return;
                }
                if (!closes(end) || text.substring(expression, end).isBlank()) continue;
                spans.add(new int[] {next, end});
                run(header + 1, end + 1, stack, spans);
                spans.removeLast();
                if (solutions > 1 || exhausted) return;
            }
        }

        /** True when a record may end at this bracket. */
        private boolean closes(int end) {
            if (end + 1 == text.length()) return true;
            char next = text.charAt(end + 1);
            return next == ' ' || next == ',' || next == ')' || next == ']';
        }

        /** Checks the generated text between records, updating the open brackets and parentheses. */
        private boolean outside(int from, int to, ArrayDeque<Character> stack) {
            steps += to - from;
            if (steps > BUDGET) {
                exhausted = true;
                return false;
            }
            for (int index = from; index < to; index++) {
                char character = text.charAt(index);
                if (character == '(') {
                    stack.push('(');
                } else if (character == ')') {
                    if (stack.isEmpty() || stack.pop() != '(') return false;
                } else if (character == '[' && structural(index)) {
                    stack.push('[');
                } else if (character == ']') {
                    if (stack.isEmpty() || stack.pop() != '[') return false;
                }
            }
            return true;
        }

        /** Brackets that generated text opens (lists and options), as opposed to array descriptors. */
        private boolean structural(int index) {
            for (String before : List.of("AND ", "named ", "components ", "descriptors ")) {
                if (index >= before.length() && text.startsWith(before, index - before.length())) return true;
            }
            return text.startsWith("anonymous=", index + 1);
        }
    }

    /** Index where the expression of the record header at {@code start} begins, or -1. */
    private static int expressionStart(String text, int start) {
        int domainMark = text.indexOf(DOMAIN, start + TOKEN.length());
        if (domainMark < 0 || syntax(text.substring(start + TOKEN.length(), domainMark)) == null) {
            return -1;
        }
        int expressionMark = text.indexOf(EXPRESSION, domainMark + DOMAIN.length());
        if (expressionMark < 0
                || domain(text.substring(domainMark + DOMAIN.length(), expressionMark)) == null) {
            return -1;
        }
        return expressionMark + EXPRESSION.length();
    }

    private static Pattern pattern(String text, int start, int end) {
        int domainMark = text.indexOf(DOMAIN, start + TOKEN.length());
        int expressionMark = text.indexOf(EXPRESSION, domainMark + DOMAIN.length());
        return new Pattern(
                syntax(text.substring(start + TOKEN.length(), domainMark)),
                domain(text.substring(domainMark + DOMAIN.length(), expressionMark)),
                text.substring(expressionMark + EXPRESSION.length(), end));
    }

    private static PatternSyntax syntax(String value) {
        for (PatternSyntax candidate : PatternSyntax.values()) {
            if (candidate.name().equals(value)) return candidate;
        }
        return null;
    }

    private static PatternDomain domain(String value) {
        for (PatternDomain candidate : PatternDomain.values()) {
            if (candidate.name().equals(value)) return candidate;
        }
        return null;
    }
}
