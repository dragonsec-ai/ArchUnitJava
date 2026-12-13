package dev.archunitjava.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.archunitjava.cli.CliAnalysisResult;
import dev.archunitjava.cli.CliAnalyzer;
import dev.archunitjava.cli.CliConfigurationLoader;
import dev.archunitjava.graph.DependencyEdge;
import dev.archunitjava.graph.TypeId;
import dev.archunitjava.junit.ArchitectureAnalysisAssertionError;
import dev.archunitjava.junit.ArchitectureAssertions;
import dev.archunitjava.junit.ArchitecturePolicyAssertionError;
import dev.archunitjava.pattern.JavaPattern;
import dev.archunitjava.pattern.PatternDomain;
import dev.archunitjava.selector.TypeSelector;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every way javac lets one class depend on another reaches the graph with its line, and what stays
 * invisible (reflection strings) is pinned. The probes are javac-compiled test sources that are
 * copied as bytes and never loaded.
 */
class ExtractionLoopholesTest {
    private static final String PREFIX = "dev.archunitjava.rules.fixtures.loopholes.";
    private static final List<String> TYPES = List.of(
            "db.Base", "db.Callback", "db.Constants", "db.DbException", "db.DbFailure", "db.Holder",
            "db.Holder$Limits", "db.Marker", "db.Repo", "sv.Sub",
            "ui.UiArrays", "ui.UiCast", "ui.UiCatch", "ui.UiClassLiteral", "ui.UiConstants",
            "ui.UiConstructorReference", "ui.UiInheritedReference", "ui.UiInstanceof", "ui.UiLambda",
            "ui.UiMethodCall", "ui.UiMethodReference", "ui.UiNestedConstants", "ui.UiPatternSwitch",
            "ui.UiReflection", "ui.UiThrows");

    @TempDir Path temporaryDirectory;
    private CliAnalysisResult analysis;

    @BeforeEach
    void importJavacProbesWithoutLoadingThem() throws IOException {
        for (String name : TYPES) {
            String resource = (PREFIX + name).replace('.', '/') + ".class";
            Path target = temporaryDirectory.resolve("classes").resolve(resource);
            Files.createDirectories(target.getParent());
            try (var input = ExtractionLoopholesTest.class.getResourceAsStream("/" + resource)) {
                assertNotNull(input, resource);
                Files.copy(input, target);
            }
        }
        Path configuration = temporaryDirectory.resolve("archunitjava.properties");
        Files.writeString(configuration, """
                schema=archunitjava.cli.v1
                inputs=classes
                rules=probe
                rule.probe.domain=types
                rule.probe.mode=no
                rule.probe.origins=glob:dev.archunitjava.rules.fixtures.loopholes.ui.**
                rule.probe.targets=glob:dev.archunitjava.rules.fixtures.loopholes.db.**
                """);
        analysis = new CliAnalyzer().analyze(
                CliConfigurationLoader.load(configuration, temporaryDirectory));
        assertTrue(analysis.imports().model().classFileDiagnostics().isEmpty());
        assertEquals(TYPES.size(), analysis.imports().model().types().size());
    }

    @Test
    void everyJavacDependencyFormReachesTheGraphWithItsLine() {
        var edges = new TreeSet<String>();
        for (DependencyEdge edge : analysis.graph().edges()) {
            String origin = ((TypeId) edge.origin()).binaryName();
            String target = ((TypeId) edge.target()).binaryName();
            if (!origin.startsWith(PREFIX + "ui.") || !target.startsWith(PREFIX + "db.")) continue;
            edge.evidence().forEach(evidence -> edges.add(origin.substring(PREFIX.length() + 3)
                    + " -> " + target.substring(PREFIX.length() + 3) + " " + edge.kind()
                    + " line=" + (evidence.lineNumber().isPresent() ? evidence.lineNumber().getAsInt() : "-")
                    + " in=" + evidence.ownerMember().map(member -> member.name()).orElse("-")));
        }
        assertEquals(new TreeSet<>(List.of(
                "UiArrays -> Marker TYPE_REFERENCE line=11 in=grid",
                "UiArrays -> Marker TYPE_REFERENCE line=7 in=array",
                "UiCast -> Marker TYPE_REFERENCE line=7 in=cast",
                "UiCatch -> DbFailure TYPE_REFERENCE line=9 in=parse",
                "UiClassLiteral -> Marker CLASS_LITERAL line=7 in=type",
                "UiConstants -> Constants TYPE_REFERENCE line=- in=-",
                "UiConstructorReference -> Repo CONSTRUCTOR_CALL line=8 in=factory",
                "UiInstanceof -> Marker INSTANCEOF line=7 in=test",
                "UiLambda -> Callback TYPE_REFERENCE line=7 in=callback",
                "UiMethodCall -> Repo METHOD_CALL line=7 in=m",
                "UiMethodReference -> Repo METHOD_CALL line=7 in=reference",
                "UiNestedConstants -> Holder$Limits TYPE_REFERENCE line=- in=-",
                "UiPatternSwitch -> Marker INSTANCEOF line=7 in=describe",
                "UiThrows -> DbException THROWS line=- in=m")), edges);
    }

    @Test
    void methodReferencesDependOnTheTypeNamedAtTheCallSite() {
        // javac's method handles name db.Base, which declares the inherited members; the source
        // names sv.Sub, exactly as the plain call sub.run() does.
        assertEquals(List.of(
                        "sv.Sub GENERIC_SIGNATURE line=- in=unbound",
                        "sv.Sub METHOD_CALL line=13 in=unbound",
                        "sv.Sub METHOD_CALL line=21 in=call",
                        "sv.Sub METHOD_CALL line=9 in=bound",
                        "sv.Sub METHOD_PARAMETER_TYPE line=- in=bound",
                        "sv.Sub METHOD_PARAMETER_TYPE line=- in=call"),
                edges("ui.UiInheritedReference", "sv.", "db."));
        // Sub::make leaves no trace of sv.Sub, and db.Base is extended, so it is not named for sure
    }

    @Test
    void nestingAndLambdaBookkeepingAddNoEdges() {
        assertEquals(List.of(), edges("db.Holder", "db.Holder$"));
        assertEquals(List.of(), edges("db.Holder$Limits", "db.Holder"));
        assertEquals(List.of("db.Holder$Limits TYPE_REFERENCE line=- in=-"),
                edges("ui.UiNestedConstants", "db.Holder"));
        for (String probe : List.of("ui.UiLambda", "ui.UiInheritedReference", "ui.UiMethodReference")) {
            TypeId origin = TypeId.ofBinaryName(PREFIX + probe);
            assertTrue(analysis.graph().edges().stream()
                    .filter(edge -> edge.origin().equals(origin))
                    .noneMatch(edge -> ((TypeId) edge.target()).binaryName().startsWith("java.lang.invoke.")),
                    probe);
        }
    }

    /** Edges from one probe type to the types whose names start with one of the prefixes. */
    private List<String> edges(String origin, String... targetPrefixes) {
        TypeId from = TypeId.ofBinaryName(PREFIX + origin);
        var lines = new TreeSet<String>();
        for (DependencyEdge edge : analysis.graph().edges()) {
            String target = ((TypeId) edge.target()).binaryName();
            if (!edge.origin().equals(from)) continue;
            for (String prefix : targetPrefixes) {
                if (!target.startsWith(PREFIX + prefix) || target.equals(PREFIX + origin)) continue;
                edge.evidence().forEach(evidence -> lines.add(target.substring(PREFIX.length())
                        + " " + edge.kind()
                        + " line=" + (evidence.lineNumber().isPresent() ? evidence.lineNumber().getAsInt() : "-")
                        + " in=" + evidence.ownerMember().map(member -> member.name()).orElse("-")));
            }
        }
        return List.copyOf(lines);
    }

    @Test
    void reflectionStringsStayInvisible() {
        TypeId reflection = TypeId.ofBinaryName(PREFIX + "ui.UiReflection");
        assertTrue(analysis.graph().edges().stream()
                .filter(edge -> edge.origin().equals(reflection))
                .noneMatch(edge -> ((TypeId) edge.target()).binaryName().startsWith(PREFIX + "db.")));
    }

    @Test
    void dependencyFailureNamesEveryReferenceWithItsLine() {
        var rule = DependencyRules.types(analysis.imports().model(), analysis.graph(),
                        glob("ui.**"), glob("db.**"), DependencyRuleSpec.noDependencies()
                                .withExternalDependencies(ExternalDependencyPolicy.IGNORE))
                .because("the UI reaches the database only through services");
        var failure = assertThrows(ArchitecturePolicyAssertionError.class,
                () -> ArchitectureAssertions.assertPasses(rule));

        assertEquals("""
                [FAIL:POLICY] (dependency:…)
                  Rule:     types where binary name matches 'dev.archunitjava.rules.fixtures.loopholes.ui.**' should not depend on types where binary name matches 'dev.archunitjava.rules.fixtures.loopholes.db.**', ignoring dependencies on code that is not imported
                  Because:  the UI reaches the database only through services
                  Compiled: 'dev.archunitjava.rules.fixtures.loopholes.ui.**' = /\\Adev\\.archunitjava\\.rules\\.fixtures\\.loopholes\\.ui\\.[\\s\\S]*\\z/
                            'dev.archunitjava.rules.fixtures.loopholes.db.**' = /\\Adev\\.archunitjava\\.rules\\.fixtures\\.loopholes\\.db\\.[\\s\\S]*\\z/

                  1. dev/archunitjava/rules/fixtures/loopholes/ui/UiClassLiteral.java:7 → dev.archunitjava.rules.fixtures.loopholes.db.Marker   class literal in type()
                  2. dev/archunitjava/rules/fixtures/loopholes/ui/UiConstructorReference.java:8 → dev.archunitjava.rules.fixtures.loopholes.db.Repo   constructor call in factory()
                  3. dev/archunitjava/rules/fixtures/loopholes/ui/UiArrays.java:7 → dev.archunitjava.rules.fixtures.loopholes.db.Marker   type reference in array()
                     dev/archunitjava/rules/fixtures/loopholes/ui/UiArrays.java:11 → dev.archunitjava.rules.fixtures.loopholes.db.Marker   type reference in grid()
                  4. dev/archunitjava/rules/fixtures/loopholes/ui/UiCast.java:7 → dev.archunitjava.rules.fixtures.loopholes.db.Marker   type reference in cast()
                  5. dev/archunitjava/rules/fixtures/loopholes/ui/UiMethodReference.java:7 → dev.archunitjava.rules.fixtures.loopholes.db.Repo   method call in reference()
                  6. dev/archunitjava/rules/fixtures/loopholes/ui/UiLambda.java:7 → dev.archunitjava.rules.fixtures.loopholes.db.Callback   type reference in callback()
                  7. dev/archunitjava/rules/fixtures/loopholes/ui/UiNestedConstants.java → dev.archunitjava.rules.fixtures.loopholes.db.Holder$Limits   type reference
                  8. dev/archunitjava/rules/fixtures/loopholes/ui/UiInstanceof.java:7 → dev.archunitjava.rules.fixtures.loopholes.db.Marker   instanceof in test()
                  9. dev/archunitjava/rules/fixtures/loopholes/ui/UiPatternSwitch.java:7 → dev.archunitjava.rules.fixtures.loopholes.db.Marker   instanceof in describe()
                  10. dev/archunitjava/rules/fixtures/loopholes/ui/UiMethodCall.java:7 → dev.archunitjava.rules.fixtures.loopholes.db.Repo   method call in m()
                  11. dev/archunitjava/rules/fixtures/loopholes/ui/UiCatch.java:9 → dev.archunitjava.rules.fixtures.loopholes.db.DbFailure   type reference in parse()
                  12. dev/archunitjava/rules/fixtures/loopholes/ui/UiThrows.java → dev.archunitjava.rules.fixtures.loopholes.db.DbException   throws in m()
                  13. dev/archunitjava/rules/fixtures/loopholes/ui/UiConstants.java → dev.archunitjava.rules.fixtures.loopholes.db.Constants   type reference

                Architecture rules record deliberate design decisions, so usually the right fix is to change the code. Edit, skip or loosen this rule only if your task includes that, or if you are sure the rule itself is wrong or outdated. Changing or working around a rule just to make the tests pass or to get unblocked is never the right fix.""",
                withoutRuleId(failure.getMessage()));
    }

    @Test
    void emptySelectionNamesThePatternAndTheSwitch() {
        var rule = DependencyRules.types(analysis.imports().model(), analysis.graph(),
                glob("uii.**"), glob("db.**"), DependencyRuleSpec.noDependencies());
        var failure = assertThrows(ArchitectureAnalysisAssertionError.class,
                () -> ArchitectureAssertions.assertPasses(rule));

        assertEquals("""
                Architecture rule selected nothing to check
                [ERROR:ANALYSIS] (dependency:…)
                  Rule:     types where binary name matches 'dev.archunitjava.rules.fixtures.loopholes.uii.**' should not depend on types where binary name matches 'dev.archunitjava.rules.fixtures.loopholes.db.**'
                  Compiled: 'dev.archunitjava.rules.fixtures.loopholes.uii.**' = /\\Adev\\.archunitjava\\.rules\\.fixtures\\.loopholes\\.uii\\.[\\s\\S]*\\z/
                            'dev.archunitjava.rules.fixtures.loopholes.db.**' = /\\Adev\\.archunitjava\\.rules\\.fixtures\\.loopholes\\.db\\.[\\s\\S]*\\z/

                  1. Empty test: no class matches 'dev.archunitjava.rules.fixtures.loopholes.uii.**' (the classes this rule checks), so it checks nothing.
                     This check is deliberate: a rule that selects no classes always passes and protects nothing.
                     Usually the pattern has a typo, or the classes were moved or renamed.
                     If the selection is meant to be empty, or you have another clear reason, you can turn this check off with CheckOptions.builder().allowEmptySelection(true) (CLI: emptySelection=allow).""",
                withoutRuleId(failure.getMessage()));
    }

    private static String withoutRuleId(String message) {
        return message.replaceAll("dependency:[0-9a-f]{64}", "dependency:…");
    }

    private static TypeSelector glob(String suffix) {
        return TypeSelector.binaryName(JavaPattern.glob(PatternDomain.QUALIFIED_NAME, PREFIX + suffix));
    }
}
