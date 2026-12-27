package dev.archunitjava.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.archunitjava.graph.DependencyEvidence;
import dev.archunitjava.graph.DependencyGraph;
import dev.archunitjava.graph.DependencyKind;
import dev.archunitjava.graph.LocationId;
import dev.archunitjava.graph.MemberId;
import dev.archunitjava.graph.TypeId;
import dev.archunitjava.importer.ClassFileInput;
import dev.archunitjava.importer.ClassFileInputEnumerator;
import dev.archunitjava.importer.ClassFileReader;
import dev.archunitjava.layers.LayerDefinitions;
import dev.archunitjava.layers.LayerId;
import dev.archunitjava.layers.LayerMembershipException;
import dev.archunitjava.layers.LayerModel;
import dev.archunitjava.layers.LayerOverlapPolicy;
import dev.archunitjava.layers.LayerPresence;
import dev.archunitjava.layers.LayerSelector;
import dev.archunitjava.model.TypeModelBuilder;
import dev.archunitjava.model.TypeModelResult;
import dev.archunitjava.pattern.JavaPattern;
import dev.archunitjava.pattern.PatternDomain;
import dev.archunitjava.report.Goldens;
import dev.archunitjava.result.RuleStatus;
import dev.archunitjava.selector.TypeSelector;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LayerRulesTest {
    private static final TypeId UI = TypeId.ofBinaryName("app.ui.Controller");
    private static final TypeId SERVICE = TypeId.ofBinaryName("app.service.Service");
    private static final TypeId REPOSITORY = TypeId.ofBinaryName("app.persistence.Repository");
    private static final TypeId EXTERNAL = TypeId.ofBinaryName("external.Client");
    private static final MemberId UI_WORK = MemberId.of(UI, "work", "()V");

    @TempDir Path temporaryDirectory;
    private TypeModelResult model;

    @BeforeEach
    void importTypes() throws IOException {
        writeType(UI.binaryName());
        writeType(SERVICE.binaryName());
        writeType(REPOSITORY.binaryName());
        writeType(EXTERNAL.binaryName());
        var resources = new ClassFileInputEnumerator()
                .enumerate(List.of(ClassFileInput.directory(temporaryDirectory)))
                .resources();
        model = new TypeModelBuilder().build(new ClassFileReader().readAll(resources));
    }

    @Test
    void requiredAndOptionalLayersHaveExplicitEmptyBehavior() {
        LayerModel layers = definitions().build(model);

        assertEquals(List.of("adapter", "persistence", "service", "ui"), layers.layers().stream()
                .map(layer -> layer.id().name()).toList());
        assertEquals(LayerPresence.OPTIONAL, layers.layers().getFirst().presence());
        assertTrue(layers.layers().getFirst().types().isEmpty());
        assertThrows(LayerMembershipException.class, () -> LayerDefinitions.builder()
                .required("missing", binary("missing.Type"))
                .build(model));

        DependencyGraph emptyGraph = DependencyGraph.builder()
                .addNode(UI).addNode(SERVICE).addNode(REPOSITORY).addNode(EXTERNAL)
                .build();
        assertEquals(RuleStatus.PASSED, LayerRules.isolated(
                layers, emptyGraph, LayerSelector.named("adapter")).check().status());
        assertEquals(RuleStatus.INCOMPLETE, LayerRules.isolated(
                layers, emptyGraph, LayerSelector.named("missing")).check().status());
    }

    @Test
    void ambiguousMembershipFailsUnlessDeterministicPolicyIsExplicit() {
        var ambiguous = LayerDefinitions.builder()
                .optional("ui", packages("app.ui"))
                .optional("aaa", packages("app.ui"));

        assertThrows(LayerMembershipException.class, () -> ambiguous.build(model));

        LayerModel resolved = ambiguous
                .overlapPolicy(LayerOverlapPolicy.FIRST_BY_NAME)
                .build(model);
        assertEquals(LayerId.named("aaa"), resolved.layerOf(UI).orElseThrow());
        assertTrue(resolved.layers().stream()
                .filter(layer -> layer.id().equals(LayerId.named("ui")))
                .findFirst().orElseThrow().types().isEmpty());
    }

    @Test
    void mayOnlyAccessNoAccessAndOnlyAccessedByShareUnderlyingEvidence() {
        LayerModel layers = definitions().build(model);
        DependencyEvidence uiService = evidence(UI_WORK, 10);
        DependencyEvidence uiRepository = evidence(UI_WORK, 20);
        DependencyEvidence externalService = evidence(null, 30);
        DependencyGraph graph = DependencyGraph.builder()
                .addNode(UI).addNode(SERVICE).addNode(REPOSITORY).addNode(EXTERNAL)
                .addDependency(UI, SERVICE, DependencyKind.METHOD_CALL, uiService)
                .addDependency(UI, REPOSITORY, DependencyKind.METHOD_CALL, uiRepository)
                .addDependency(EXTERNAL, SERVICE, DependencyKind.METHOD_CALL, externalService)
                .build();

        var mayOnly = LayerRules.mayOnlyAccess(
                layers,
                graph,
                LayerSelector.named("ui"),
                LayerSelector.named("service")).check();
        var forbidden = LayerRules.noAccess(
                layers,
                graph,
                LayerSelector.named("ui"),
                LayerSelector.named("persistence")).check();
        var inbound = LayerRules.onlyAccessedBy(
                layers,
                graph,
                LayerSelector.named("service"),
                LayerSelector.named("ui")).check();

        assertEquals(List.of(uiRepository), mayOnly.violations().getFirst().evidence());
        assertEquals(List.of(uiRepository), forbidden.violations().getFirst().evidence());
        assertEquals(List.of(externalService), inbound.violations().getFirst().evidence());
        assertEquals("layer:<unassigned>", inbound.violations().getFirst().subjects().stream()
                .filter(subject -> subject.role().equals("originLayer"))
                .findFirst().orElseThrow().id().stableKey());
        assertEquals("[member:app.ui.Controller#work()V]",
                mayOnly.violations().getFirst().attributes().get("underlyingMembers"));
        assertEquals(
                mayOnly.violations().getFirst().attributes().keySet(),
                forbidden.violations().getFirst().attributes().keySet());
        assertEquals(
                forbidden.violations().getFirst().attributes().keySet(),
                inbound.violations().getFirst().attributes().keySet());
        assertEquals("""
                [FAIL:POLICY] (layer-access:…)
                  Rule:     layer 'service' should only be accessed by layer 'ui'

                  1. <unassigned> → service
                     classes/Fixture.java:30 → app.service.Service   method call

                [FAIL:POLICY] (layer-access:…)
                  Rule:     layer 'ui' should only access layer 'service'

                  1. ui → persistence
                     classes/Fixture.java:20 → app.persistence.Repository   method call in work()

                Architecture rules record deliberate design decisions, so usually the right fix is to change the code. Edit, skip or loosen this rule only if your task includes that, or if you are sure the rule itself is wrong or outdated. Changing or working around a rule just to make the tests pass or to get unblocked is never the right fix.
                """, Goldens.render(mayOnly, inbound));
    }

    @Test
    void everyReferenceLineNamesTheTypeItReaches() {
        LayerModel layers = LayerDefinitions.builder()
                .required("ui", packages("app.ui"))
                .required("backend", TypeSelector.anyOf(packages("app.service"), packages("app.persistence")))
                .build(model);
        DependencyEvidence parameters = evidence(UI_WORK, 30);
        DependencyGraph graph = DependencyGraph.builder()
                .addNode(UI).addNode(SERVICE).addNode(REPOSITORY).addNode(EXTERNAL)
                .addDependency(UI, SERVICE, DependencyKind.METHOD_CALL, evidence(UI_WORK, 10))
                .addDependency(UI, REPOSITORY, DependencyKind.METHOD_CALL, evidence(UI_WORK, 20))
                .addDependency(UI, SERVICE, DependencyKind.METHOD_PARAMETER_TYPE, parameters)
                .addDependency(UI, REPOSITORY, DependencyKind.METHOD_PARAMETER_TYPE, parameters)
                .build();

        var result = LayerRules.noAccess(
                layers, graph, LayerSelector.named("ui"), LayerSelector.named("backend")).check();

        assertEquals("[type:app.service.Service:METHOD_CALL, type:app.persistence.Repository:METHOD_CALL,"
                        + " type:app.persistence.Repository:METHOD_PARAMETER_TYPE;"
                        + "type:app.service.Service:METHOD_PARAMETER_TYPE]",
                result.violations().getFirst().attributes().get("evidenceTargets"));
        assertEquals("""
                [FAIL:POLICY] (layer-access:…)
                  Rule:     layer 'ui' should not access layer 'backend'

                  1. ui → backend
                     classes/Fixture.java:10 → app.service.Service   method call in work()
                     classes/Fixture.java:20 → app.persistence.Repository   method call in work()
                     classes/Fixture.java:30 → app.persistence.Repository, app.service.Service   parameter type in work()

                Architecture rules record deliberate design decisions, so usually the right fix is to change the code. Edit, skip or loosen this rule only if your task includes that, or if you are sure the rule itself is wrong or outdated. Changing or working around a rule just to make the tests pass or to get unblocked is never the right fix.
                """, Goldens.render(result));
    }

    @Test
    void layerNamesWithCommasAndBracketsAreQuotedWhole() {
        LayerModel layers = LayerDefinitions.builder()
                .required("ui, legacy", packages("app.ui"))
                .required("db]", packages("app.persistence"))
                .build(model);

        assertEquals("layer 'ui, legacy' should not access layer 'db]'", LayerRules.noAccess(
                layers, DependencyGraph.builder().build(),
                LayerSelector.named("ui, legacy"), LayerSelector.named("db]")).metadata().description());
        assertEquals("an empty set of layers should not access layer 'db]'", LayerRules.noAccess(
                layers, DependencyGraph.builder().build(),
                LayerSelector.none(), LayerSelector.named("db]")).metadata().description());
    }

    @Test
    void isolatedAndIntentionallyEmptyAllowListsAreSupported() {
        LayerModel layers = definitions().build(model);
        DependencyGraph graph = DependencyGraph.builder()
                .addNode(UI).addNode(SERVICE).addNode(REPOSITORY).addNode(EXTERNAL)
                .addDependency(SERVICE, REPOSITORY, DependencyKind.FIELD_TYPE, evidence(null, 40))
                .build();

        assertEquals(RuleStatus.FAILED, LayerRules.isolated(
                layers, graph, LayerSelector.named("persistence")).check().status());
        assertEquals(RuleStatus.FAILED, LayerRules.mayOnlyAccess(
                layers,
                graph,
                LayerSelector.named("service"),
                LayerSelector.none()).check().status());
    }

    private LayerDefinitions.Builder definitions() {
        return LayerDefinitions.builder()
                .required("ui", packages("app.ui"))
                .required("service", packages("app.service"))
                .required("persistence", packages("app.persistence"))
                .optional("adapter", packages("app.adapter"));
    }

    private static TypeSelector binary(String value) {
        return TypeSelector.binaryName(JavaPattern.exact(PatternDomain.QUALIFIED_NAME, value));
    }

    private static TypeSelector packages(String value) {
        return TypeSelector.packageName(JavaPattern.exact(PatternDomain.QUALIFIED_NAME, value));
    }

    private static DependencyEvidence evidence(MemberId owner, int line) {
        return new DependencyEvidence(
                LocationId.ofResourcePath("classes/Fixture.class"),
                java.util.Optional.ofNullable(owner),
                java.util.OptionalInt.empty(),
                java.util.Optional.of("Fixture.java"),
                java.util.OptionalInt.of(line));
    }

    private void writeType(String binaryName) throws IOException {
        byte[] bytes = ClassFile.of().build(ClassDesc.of(binaryName), builder -> builder
                .withMethodBody(
                        "work",
                        MethodTypeDesc.of(ClassDesc.ofDescriptor("V")),
                        ClassFile.ACC_PUBLIC,
                        code -> code.return_()));
        Path target = temporaryDirectory.resolve(binaryName.replace('.', '/') + ".class");
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }
}
