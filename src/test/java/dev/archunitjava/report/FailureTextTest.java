package dev.archunitjava.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.archunitjava.graph.DependencyEvidence;
import dev.archunitjava.graph.LocationId;
import dev.archunitjava.graph.MemberId;
import dev.archunitjava.graph.TypeId;
import dev.archunitjava.pattern.JavaPattern;
import dev.archunitjava.pattern.PatternDomain;
import dev.archunitjava.result.Diagnostic;
import dev.archunitjava.result.RuleMetadata;
import dev.archunitjava.result.RuleResult;
import dev.archunitjava.result.Severity;
import dev.archunitjava.result.Violation;
import dev.archunitjava.result.ViolationId;
import dev.archunitjava.result.ViolationSubject;
import dev.archunitjava.selector.PackageSelector;
import dev.archunitjava.selector.TypeSelector;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class FailureTextTest {
    private static final TypeId ORDERS = TypeId.ofBinaryName("app.ui.Orders");
    private static final TypeId DB = TypeId.ofBinaryName("app.db.Db");
    private static final DependencyEvidence CALL = DependencyEvidence.at(
            LocationId.ofResourcePath("directory/0/classes/app/ui/Orders.class"),
            MemberId.of(ORDERS, "m", "()V"), 4, "Orders.java", 3);
    private static final String NOTE = FailureText.CLOSING_NOTE;

    @Test
    void consoleJunitXmlAndSarifShareOneFailureText() {
        ResultReport report = ResultReport.of(List.of(dependencyFailure()));

        assertEquals("""
                [FAIL:POLICY] (dependency:ui-db)
                  Rule:     types where binary name matches 'app.ui.**' should not depend on types where binary name matches 'app.db.**'
                  Because:  the UI reaches the database only through services
                  Compiled: 'app.ui.**' = /\\Aapp\\.ui\\.[\\s\\S]*\\z/
                            'app.db.**' = /\\Aapp\\.db\\.[\\s\\S]*\\z/

                  1. app/ui/Orders.java:3 → app.db.Db   method call in m()

                Architecture rules record deliberate design decisions, so usually the right fix is to change the code. Edit, skip or loosen this rule only if your task includes that, or if you are sure the rule itself is wrong or outdated. Changing or working around a rule just to make the tests pass or to get unblocked is never the right fix.
                """, ConsoleResultRenderer.render(report));

        String xml = JunitXmlResultRenderer.render(report);
        assertTrue(xml.contains("<testcase classname=\"architecture\" name=\"types where binary name "
                + "matches &apos;app.ui.**&apos; should not depend on types where binary name matches "
                + "&apos;app.db.**&apos;\""), xml);
        assertTrue(xml.contains("""
                Rule:     types where binary name matches &apos;app.ui.**&apos; should not depend on \
                types where binary name matches &apos;app.db.**&apos;
                Because:  the UI reaches the database only through services
                """), xml);
        assertTrue(xml.contains("\n\n1. app/ui/Orders.java:3 → app.db.Db   method call in m()\n\n" + NOTE), xml);

        String sarif = SarifResultRenderer.render(report);
        assertTrue(sarif.contains("\"text\":\"app/ui/Orders.java:3 → app.db.Db   method call in m()\""), sarif);
        assertFalse(sarif.contains("Architecture rules record"));
        assertFalse(ResultJsonRenderer.render(report).contains("Architecture rules record"));
    }

    @Test
    void closingNoteIsPrintedOnceAndOnlyWithRealViolations() {
        RuleResult emptyOnly = emptySelection();
        String empty = ConsoleResultRenderer.render(ResultReport.of(List.of(emptyOnly)));
        String both = ConsoleResultRenderer.render(ResultReport.of(List.of(dependencyFailure(), emptyOnly)));

        assertFalse(empty.contains(NOTE));
        assertFalse(JunitXmlResultRenderer.render(ResultReport.of(List.of(emptyOnly))).contains(NOTE));
        assertTrue(both.endsWith("\n\n" + NOTE + "\n"));
        assertEquals(both.indexOf(NOTE), both.lastIndexOf(NOTE));
        assertTrue(both.contains("  1. app/ui/Orders.java:3"));
        assertTrue(both.contains("  1. Empty test: no package matches 'app.uii' (the packages this rule checks),"
                + " so it checks nothing.\n"
                + "     This check is deliberate: a rule that selects no packages always passes and protects nothing.\n"
                + "     Usually the pattern has a typo, or the packages were moved or renamed.\n"
                + "     If the selection is meant to be empty, or you have another clear reason, you can turn this"
                + " check off with CheckOptions.builder().allowEmptySelection(true) (CLI: emptySelection=allow).\n"));
    }

    @Test
    void emptyTestWordingAdaptsNounRoleAndMissingSelector() {
        assertEquals("Empty test: no class matches 'app.ui.**' or 'Foo' (the dependencies this rule targets),"
                        + " so it checks nothing.",
                FailureText.emptyTest(emptyDiagnostic("targets", TypeSelector.anyOf(
                        TypeSelector.binaryName(JavaPattern.glob(PatternDomain.QUALIFIED_NAME, "app.ui.**")),
                        TypeSelector.simpleName(JavaPattern.exact(PatternDomain.QUALIFIED_NAME, "Foo")))
                        .description().text()), "", false).getFirst());
        assertEquals("Empty test: this rule found no classes to check, so it checks nothing.",
                FailureText.emptyTest(emptyDiagnostic("origins", ""), "", false).getFirst());
        assertEquals("\u001b[33mEmpty test: no member matches members named 'run' (the members this rule checks),"
                        + " so it checks nothing.\u001b[0m",
                FailureText.emptyTest(emptyDiagnostic("callers", "members named 'run'"), "", true).getFirst());
    }

    @Test
    void colourMarksStructureOnlyWhenTheEnvironmentAllowsIt() {
        ResultReport report = ResultReport.of(List.of(dependencyFailure()));
        String plain = ConsoleResultRenderer.renderPretty(
                report, ResultRenderLimits.defaults(), ConsoleColor.AUTO, false, Map.of());
        String forced = ConsoleResultRenderer.renderPretty(
                report, ResultRenderLimits.defaults(), ConsoleColor.AUTO, false, Map.of("FORCE_COLOR", "1"));

        assertFalse(plain.contains("\u001b["));
        assertEquals(plain, forced.replaceAll("\u001b\\[[0-9;]*m", ""));
        assertTrue(forced.contains("\u001b[2mRule:     \u001b[0m\u001b[1mtypes where"));
        assertTrue(forced.contains("\u001b[2mBecause:  \u001b[0mthe UI reaches"));
        assertTrue(forced.contains("\u001b[2mCompiled: 'app.ui.**' = "));
        assertTrue(forced.contains("\u001b[1;31m1.\u001b[0m \u001b[34mapp/ui/Orders.java\u001b[0m"
                + "\u001b[90m:3\u001b[0m → app.db.Db   \u001b[2mmethod call in m()\u001b[0m"));
        assertTrue(forced.contains("\u001b[2m" + NOTE + "\u001b[0m"));
        assertEquals(plain, ConsoleResultRenderer.renderPretty(report, ResultRenderLimits.defaults(),
                ConsoleColor.ALWAYS, true, Map.of("NO_COLOR", "1", "FORCE_COLOR", "1")));
        assertEquals(plain, ConsoleResultRenderer.renderPretty(report, ResultRenderLimits.defaults(),
                ConsoleColor.AUTO, true, Map.of("FORCE_COLOR", "0")));
        assertFalse(ConsoleResultRenderer.render(report).contains("\u001b["));
    }

    @Test
    void violationsWithoutADedicatedFormatterPrintTheirOwnFields() {
        Violation custom = new Violation(new ViolationId("custom-1"), "custom.rule", Severity.ERROR,
                List.of(new ViolationSubject("subject", ORDERS)), List.of(CALL), Map.of("limit", "3"));
        Violation incomplete = new Violation(new ViolationId("forbidden-1"), "dependency.forbidden",
                Severity.ERROR, List.of(new ViolationSubject("origin", ORDERS)), List.of(), Map.of());

        assertEquals(List.of("custom.rule subject=type:app.ui.Orders limit=3",
                        "app/ui/Orders.java:3   in m()"),
                ViolationText.lines(custom, Integer.MAX_VALUE, false));
        assertEquals(List.of("dependency.forbidden origin=type:app.ui.Orders"),
                ViolationText.lines(incomplete, Integer.MAX_VALUE, false));
    }

    @Test
    void resultsWithoutARuleSentenceGetNoRuleLine() {
        Violation custom = new Violation(new ViolationId("custom-1"), "custom.rule", Severity.ERROR,
                List.of(new ViolationSubject("subject", ORDERS)), List.of(), Map.of());

        assertEquals("""
                [FAIL:POLICY] my-rule (my-rule)
                  1. custom.rule subject=type:app.ui.Orders

                """ + NOTE + "\n",
                ConsoleResultRenderer.render(ResultReport.of(List.of(
                        RuleResult.failed("my-rule", List.of(custom), List.of())))));
    }

    private static RuleResult dependencyFailure() {
        String sentence = "types where " + glob("app.ui.**") + " should not depend on types where " + glob("app.db.**");
        Violation violation = new Violation(new ViolationId("dependency:ui-db:1"), "dependency.forbidden",
                Severity.ERROR,
                List.of(new ViolationSubject("origin", ORDERS), new ViolationSubject("target", DB)),
                List.of(CALL), Map.of("dependencyKind", "METHOD_CALL"));
        return RuleResult.failed(RuleMetadata.of("dependency:ui-db", sentence)
                        .because("  the UI reaches the database only through services "),
                List.of(violation), List.of());
    }

    private static RuleResult emptySelection() {
        String selector = PackageSelector.name(JavaPattern.exact(PatternDomain.QUALIFIED_NAME, "app.uii"))
                .description().text();
        return RuleResult.incomplete(RuleMetadata.of("dependency:uii-db",
                        "packages where " + selector + " should not depend on packages where package name matches 'app.db'"),
                List.of(), List.of(emptyDiagnostic("origins", selector)));
    }

    private static Diagnostic emptyDiagnostic(String role, String selector) {
        return new Diagnostic(FailureText.EMPTY_SELECTION, Severity.ERROR, selector.isEmpty()
                ? Map.of("policy", "FAIL", "role", role)
                : Map.of("policy", "FAIL", "role", role, "selector", selector));
    }

    private static String glob(String expression) {
        return TypeSelector.binaryName(JavaPattern.glob(PatternDomain.QUALIFIED_NAME, expression))
                .description().text();
    }
}
