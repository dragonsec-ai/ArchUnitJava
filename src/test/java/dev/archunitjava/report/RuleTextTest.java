package dev.archunitjava.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.archunitjava.pattern.JavaPattern;
import dev.archunitjava.pattern.PatternDomain;
import dev.archunitjava.pattern.PatternSyntax;
import dev.archunitjava.selector.TypeSelector;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

final class RuleTextTest {
    @Test
    void generatedTextShowsPatternsAsWritten() {
        String text = TypeSelector.anyOf(
                        TypeSelector.binaryName(JavaPattern.glob(PatternDomain.QUALIFIED_NAME, "com.x.**")),
                        TypeSelector.binaryName(JavaPattern.regex(PatternDomain.QUALIFIED_NAME, "[A-Z][a-z]+\\]")),
                        TypeSelector.simpleName(JavaPattern.exact(PatternDomain.QUALIFIED_NAME, "Foo")))
                .description().text();

        RuleText.Parsed parsed = RuleText.parse(text);

        assertEquals("(binary name matches 'com.x.**' OR binary name matches /[A-Z][a-z]+\\]/"
                + " OR simple name matches 'Foo')", parsed.text());
        assertEquals(List.of(PatternSyntax.GLOB, PatternSyntax.REGEX, PatternSyntax.EXACT),
                parsed.patterns().stream().map(RuleText.Pattern::syntax).toList());
    }

    @Test
    void textThatOnlyResemblesAPatternRecordIsLeftAsIs() {
        for (String text : List.of(
                "PatternDescription[syntax=WHAT, domain=QUALIFIED_NAME, expression=x]",
                "PatternDescription[syntax=GLOB, domain=ELSEWHERE, expression=x]",
                "PatternDescription[syntax=GLOB, domain=QUALIFIED_NAME, expression=[unclosed",
                "PatternDescription[syntax=GLOB, domain=QUALIFIED_NAME, expression=]")) {
            RuleText.Parsed parsed = RuleText.parse(text);
            assertEquals(text, parsed.text());
            assertTrue(parsed.patterns().isEmpty());
        }
    }

    @Test
    void patternsMayContainBracketsAndSelectorWords() {
        for (String glob : List.of("app.u]i.**", "app.[ui.**", "app.AND [x, y].NOT (z).**", "a] b",
                "app.it's, ui.**", "x OR binary name matches y")) {
            String text = TypeSelector.binaryName(JavaPattern.glob(PatternDomain.QUALIFIED_NAME, glob))
                    .description().text();
            RuleText.Parsed parsed = RuleText.parse(text);
            assertEquals("binary name matches '" + glob + "'", parsed.text(), glob);
            assertEquals(List.of(glob), parsed.patterns().stream().map(RuleText.Pattern::expression).toList());
            assertEquals("binary name matches " + RuleText.Parsed.marker(0), parsed.skeleton());
        }
        for (String regex : List.of("app\\.ui]?\\..*", "app\\.[0-9]", "app\\.[^\\]]+\\..*", "a]")) {
            String text = TypeSelector.anyOf(
                            TypeSelector.binaryName(JavaPattern.trustedRegex(PatternDomain.QUALIFIED_NAME, regex)),
                            TypeSelector.simpleName(JavaPattern.glob(PatternDomain.QUALIFIED_NAME, "Foo]")))
                    .description().text();
            assertEquals("(binary name matches /" + regex + "/ OR simple name matches 'Foo]')",
                    RuleText.parse(text).text(), regex);
        }
    }

    @Test
    void textWithoutExactlyOneConsistentReadingIsShownUnchanged() {
        for (String text : List.of(
                "PatternDescription[syntax=GLOB, domain=QUALIFIED_NAME, expression=a]b",
                "x) PatternDescription[syntax=GLOB, domain=QUALIFIED_NAME, expression=a]",
                "types of kind RECORD \uE000 PatternDescription[syntax=GLOB, domain=QUALIFIED_NAME, expression=a]")) {
            RuleText.Parsed parsed = RuleText.parse(text);
            assertEquals(text, parsed.text());
            assertEquals(text, parsed.skeleton());
            assertTrue(parsed.patterns().isEmpty());
        }
    }

    @Test
    void compiledLinesCoverEachGlobOnceAndSkipRegexExactAndWildcardFreePatterns() {
        List<RuleText.Pattern> patterns = List.of(
                new RuleText.Pattern(PatternSyntax.GLOB, PatternDomain.QUALIFIED_NAME, "app.ui.**"),
                new RuleText.Pattern(PatternSyntax.REGEX, PatternDomain.QUALIFIED_NAME, "app\\..*"),
                new RuleText.Pattern(PatternSyntax.GLOB, PatternDomain.QUALIFIED_NAME, "app.ui.**"),
                new RuleText.Pattern(PatternSyntax.EXACT, PatternDomain.QUALIFIED_NAME, "app.Main"),
                new RuleText.Pattern(PatternSyntax.GLOB, PatternDomain.QUALIFIED_NAME, "app.db"),
                new RuleText.Pattern(PatternSyntax.GLOB, PatternDomain.QUALIFIED_NAME, "app\\*"),
                new RuleText.Pattern(PatternSyntax.GLOB, PatternDomain.RESOURCE_PATH, "app/*.class"));

        assertEquals(List.of(
                "'app.ui.**' = /\\Aapp\\.ui\\.[\\s\\S]*\\z/",
                "'app/*.class' = /\\Aapp/[^/]*\\.class\\z/"), RuleText.compiled(patterns));
    }

    /**
     * The displayed regex is never used for matching, but it must say exactly what the matcher
     * does: probe both with the same candidates, including every regex metacharacter, escapes,
     * separators, and supplementary code points.
     */
    @Test
    void displayedGlobRegexMatchesExactlyWhatTheGlobMatches() {
        List<String> globs = List.of(
                "com.example.**", "com.*.api", "a?c", "**", "*", "?", "a\\*b", "a\\\\b", "a\\?b",
                "$x.^y", "(a|b)", "[ab]", "{1,2}", "a+b", "x.y", "ü.ß.**", "😀*", "a b", "a-b&&c",
                "#x", "a\\.b", "**.Test*", "\\Q*\\E", "a**b", "***", ".**.", "a\\b");
        Random random = new Random(20261213L);
        for (PatternDomain domain : PatternDomain.values()) {
            for (String glob : globs) {
                JavaPattern matcher = JavaPattern.glob(domain, glob);
                Optional<String> display = RuleText.displayGlobRegex(domain, glob);
                assertTrue(display.isPresent(), glob);
                Pattern shown = Pattern.compile(display.orElseThrow());
                int matches = 0;
                for (String candidate : candidates(glob, random)) {
                    boolean expected = matcher.matches(candidate);
                    assertEquals(expected, shown.matcher(candidate).matches(),
                            domain + " glob '" + glob + "' vs /" + display.orElseThrow() + "/ on '" + candidate + "'");
                    if (expected) matches++;
                }
                assertTrue(matches > 0, "no matching probe for " + glob);
            }
        }
        assertEquals(Optional.empty(), RuleText.displayGlobRegex(PatternDomain.QUALIFIED_NAME, "trailing\\"));
    }

    /** Expansions of the glob plus random strings over its own characters and both separators. */
    private static Set<String> candidates(String glob, Random random) {
        Set<String> result = new LinkedHashSet<>();
        for (String fill : List.of("", "x", "x.y", "x/y", "..", "/", "😀", "\n")) {
            result.add(expand(glob, fill));
        }
        List<Integer> alphabet = new ArrayList<>();
        (glob + "./xyz\\*?$^()[]{}|+😀\n").codePoints().distinct().forEach(alphabet::add);
        for (int index = 0; index < 400; index++) {
            StringBuilder candidate = new StringBuilder();
            int length = random.nextInt(9);
            for (int position = 0; position < length; position++) {
                candidate.appendCodePoint(alphabet.get(random.nextInt(alphabet.size())));
            }
            result.add(candidate.toString());
        }
        return result;
    }

    /** The glob with escapes resolved and every wildcard replaced by {@code fill} (or one character). */
    private static String expand(String glob, String fill) {
        StringBuilder out = new StringBuilder();
        for (int offset = 0; offset < glob.length();) {
            int codePoint = glob.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint == '\\' && offset < glob.length()) {
                int escaped = glob.codePointAt(offset);
                offset += Character.charCount(escaped);
                out.appendCodePoint(escaped);
            } else if (codePoint == '*') {
                while (offset < glob.length() && glob.charAt(offset) == '*') offset++;
                out.append(fill);
            } else if (codePoint == '?') {
                out.append(fill.isEmpty() ? "q" : fill.substring(0, fill.offsetByCodePoints(0, 1)));
            } else {
                out.appendCodePoint(codePoint);
            }
        }
        return out.toString();
    }
}
