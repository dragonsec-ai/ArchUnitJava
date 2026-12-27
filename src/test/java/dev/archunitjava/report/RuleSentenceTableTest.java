package dev.archunitjava.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.archunitjava.diagram.plantuml.PlantUmlAdherenceOptions;
import dev.archunitjava.diagram.plantuml.PlantUmlDiagram;
import dev.archunitjava.diagram.plantuml.PlantUmlParser;
import dev.archunitjava.graph.DependencyGraph;
import dev.archunitjava.graph.DependencyKind;
import dev.archunitjava.importer.ClassFileInput;
import dev.archunitjava.importer.ClassFileInputEnumerator;
import dev.archunitjava.importer.ClassFileReader;
import dev.archunitjava.layers.LayerDefinitions;
import dev.archunitjava.layers.LayerModel;
import dev.archunitjava.layers.LayerSelector;
import dev.archunitjava.metrics.MetricAmount;
import dev.archunitjava.metrics.MetricComparison;
import dev.archunitjava.metrics.MetricName;
import dev.archunitjava.metrics.MetricThreshold;
import dev.archunitjava.metrics.MetricThresholdRules;
import dev.archunitjava.metrics.MetricUnit;
import dev.archunitjava.model.AnnotationVisibility;
import dev.archunitjava.model.JavaAnnotationValue;
import dev.archunitjava.model.JavaCodeAccessKind;
import dev.archunitjava.model.JavaMemberModifier;
import dev.archunitjava.model.JavaMemberSignature;
import dev.archunitjava.model.JavaModifier;
import dev.archunitjava.model.JavaModuleKind;
import dev.archunitjava.model.JavaNestingKind;
import dev.archunitjava.model.JavaTypeKind;
import dev.archunitjava.model.JavaTypeName;
import dev.archunitjava.model.JvmArrayType;
import dev.archunitjava.model.JvmPrimitiveType;
import dev.archunitjava.model.JvmReferenceType;
import dev.archunitjava.model.JvmType;
import dev.archunitjava.model.JvmVoidType;
import dev.archunitjava.model.TypeHierarchy;
import dev.archunitjava.model.TypeModelBuilder;
import dev.archunitjava.model.TypeModelResult;
import dev.archunitjava.pattern.JavaPattern;
import dev.archunitjava.pattern.PatternDomain;
import dev.archunitjava.result.Diagnostic;
import dev.archunitjava.result.RuleResult;
import dev.archunitjava.rules.AnnotationRuleSpec;
import dev.archunitjava.rules.AnnotationRules;
import dev.archunitjava.rules.AnnotationValueCondition;
import dev.archunitjava.rules.ArchitectureRule;
import dev.archunitjava.rules.CompilerAccessPolicy;
import dev.archunitjava.rules.CoverageRules;
import dev.archunitjava.rules.CycleRuleOptions;
import dev.archunitjava.rules.CycleRules;
import dev.archunitjava.rules.DependencyRuleSpec;
import dev.archunitjava.rules.DependencyRules;
import dev.archunitjava.rules.DirectiveFlagPolicy;
import dev.archunitjava.rules.DirectiveQualification;
import dev.archunitjava.rules.ExternalDependencyPolicy;
import dev.archunitjava.rules.HierarchyRelation;
import dev.archunitjava.rules.HierarchyRuleMode;
import dev.archunitjava.rules.HierarchyRuleSpec;
import dev.archunitjava.rules.InheritanceRules;
import dev.archunitjava.rules.LayerRules;
import dev.archunitjava.rules.MemberAccessRuleSpec;
import dev.archunitjava.rules.MemberAccessRules;
import dev.archunitjava.rules.ModuleCoveragePolicy;
import dev.archunitjava.rules.ModuleDescriptorRules;
import dev.archunitjava.rules.ModulePackageRuleSpec;
import dev.archunitjava.rules.ModuleRequireRuleSpec;
import dev.archunitjava.rules.ModuleRuleMode;
import dev.archunitjava.rules.NamingRuleOptions;
import dev.archunitjava.rules.NamingRules;
import dev.archunitjava.rules.NamingTarget;
import dev.archunitjava.rules.NonExplicitModulePolicy;
import dev.archunitjava.rules.PackageCoveragePolicy;
import dev.archunitjava.rules.PatternRuleMode;
import dev.archunitjava.rules.PlantUmlRules;
import dev.archunitjava.rules.PublicInterfaceRules;
import dev.archunitjava.rules.ReachabilityRuleOptions;
import dev.archunitjava.rules.ReachabilityRules;
import dev.archunitjava.rules.SelfDependencyPolicy;
import dev.archunitjava.rules.SliceRules;
import dev.archunitjava.rules.SyntheticEdgePolicy;
import dev.archunitjava.rules.TypeCoveragePolicy;
import dev.archunitjava.rules.TypeUseDependencyPolicy;
import dev.archunitjava.rules.UnknownAnnotationPolicy;
import dev.archunitjava.rules.UnknownInheritancePolicy;
import dev.archunitjava.selector.AnnotationQuery;
import dev.archunitjava.selector.MemberSelector;
import dev.archunitjava.selector.MemberVisibility;
import dev.archunitjava.selector.ModuleSelector;
import dev.archunitjava.selector.PackageSelector;
import dev.archunitjava.selector.TypeSelector;
import dev.archunitjava.selector.TypeVisibility;
import dev.archunitjava.selector.UnknownHierarchyPolicy;
import dev.archunitjava.slices.SliceDefinitions;
import dev.archunitjava.slices.SliceModel;
import dev.archunitjava.slices.SliceSelector;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** One row per rule terminal: the {@code Rule:} sentence each one prints. */
final class RuleSentenceTableTest {
    /**
     * Internal forms that must not reach a sentence: enum constants (selector operators such as AND
     * and established abbreviations are allowed), option dumps, pattern records, and raw lists.
     */
    private static final Pattern INTERNAL_FORM = Pattern.compile(
            "\\b(?!(?:AND|OR|NOT|EXCLUDING|JAR|JRT|LCOM|LCOM1|LCOM4)\\b)[A-Z][A-Z0-9_]+\\b"
                    + "|=(?:true|false)|PatternDescription\\[|\\bnamed \\[|\\bcomponents \\[|^all ");

    @TempDir Path temporaryDirectory;

    @Test
    void everyTerminalPrintsANaturalSentence() throws Exception {
        TypeModelResult model = model();
        DependencyGraph graph = DependencyGraph.builder().build();
        LayerModel layers = LayerDefinitions.builder()
                .required("ui", packages("app.ui"))
                .required("service", packages("app.service"))
                .required("db", packages("app.db"))
                .build(model);
        SliceModel slices = SliceDefinitions.builder()
                .assign("ui", packages("app.ui"))
                .assign("service", packages("app.service"))
                .assign("db", packages("app.db"))
                .build(model);
        PlantUmlDiagram layerDiagram = PlantUmlParser.parse("""
                @startuml
                component "ui" as ui <<layer>>
                component "service" as service <<layer>>
                component "db" as db <<layer>>
                ui --> service
                service --> db
                @enduml
                """, Set.of("layer"));
        PlantUmlDiagram sliceDiagram = PlantUmlParser.parse("""
                @startuml
                component "ui" as ui <<slice>>
                component "service" as service <<slice>>
                component "db" as db <<slice>>
                ui --> service
                @enduml
                """, Set.of("slice"));
        TypeSelector ui = TypeSelector.binaryName(glob("app.ui.**"));
        TypeSelector db = TypeSelector.binaryName(glob("app.db.**"));
        MemberSelector clients = MemberSelector.allOf(
                MemberSelector.codeUnits(), MemberSelector.declaredBy(exactType("client.Client")));
        MemberSelector service = MemberSelector.allOf(
                MemberSelector.declaredBy(exactType("target.Service")), MemberSelector.named("work"));

        List<Row> rows = new ArrayList<>();
        rows.add(row("DependencyRules.types no",
                DependencyRules.types(model, graph, ui, db, DependencyRuleSpec.noDependencies()),
                "types where binary name matches 'app.ui.**' should not depend on types where "
                        + "binary name matches 'app.db.**'"));
        rows.add(row("DependencyRules.types only",
                DependencyRules.types(model, graph, ui, db, DependencyRuleSpec.onlyDependencies()),
                "types where binary name matches 'app.ui.**' should only depend on types where "
                        + "binary name matches 'app.db.**'"));
        rows.add(row("DependencyRules.types any",
                DependencyRules.types(model, graph, ui, db, DependencyRuleSpec.anyDependency()),
                "types where binary name matches 'app.ui.**' should have at least one "
                        + "dependency on types where binary name matches 'app.db.**'"));
        rows.add(row("DependencyRules.types required",
                DependencyRules.types(model, graph, ui, db, DependencyRuleSpec.requiredDependency()),
                "types where binary name matches 'app.ui.**' should each depend on types where "
                        + "binary name matches 'app.db.**'"));
        rows.add(row("DependencyRules.packages",
                DependencyRules.packages(model, graph, PackageSelector.name(glob("app.ui")),
                        PackageSelector.name(glob("app.db")), DependencyRuleSpec.noDependencies()),
                "packages where package name matches 'app.ui' should not depend on packages "
                        + "where package name matches 'app.db'"));
        rows.add(row("CycleRules.typesAreAcyclic",
                CycleRules.typesAreAcyclic(model, graph, TypeSelector.packageName(glob("app.**"))),
                "types where package name matches 'app.**' should be free of dependency cycles"));
        rows.add(row("CycleRules.typesAreAcyclic options",
                CycleRules.typesAreAcyclic(model, graph, TypeSelector.all(), CycleRuleOptions.defaults()),
                "types should be free of dependency cycles"));
        rows.add(row("CycleRules.packagesAreAcyclic",
                CycleRules.packagesAreAcyclic(model, graph, PackageSelector.all()),
                "packages should be free of dependency cycles"));
        rows.add(row("CycleRules.packagesAreAcyclic options",
                CycleRules.packagesAreAcyclic(model, graph, PackageSelector.name(glob("app.**")),
                        CycleRuleOptions.defaults()),
                "packages where package name matches 'app.**' should be free of dependency "
                        + "cycles"));
        rows.add(row("NamingRules.types",
                NamingRules.types(model, TypeSelector.packageName(exact("api")), NamingTarget.SIMPLE_NAME,
                        JavaPattern.regex(PatternDomain.QUALIFIED_NAME, "[A-Z][A-Za-z0-9]*"),
                        PatternRuleMode.MUST_MATCH),
                "types where package name matches 'api' should have a simple name matching "
                        + "/[A-Z][A-Za-z0-9]*/"));
        rows.add(row("NamingRules.types options",
                NamingRules.types(model, TypeSelector.all(), NamingTarget.SOURCE_FILE,
                        JavaPattern.glob(PatternDomain.RESOURCE_PATH, "*Impl.java"),
                        PatternRuleMode.MUST_NOT_MATCH,
                        NamingRuleOptions.defaults().includingAnonymousTypes().includingLocalTypes()
                                .withGeneratedAnnotationBinaryNames(Set.of("gen.Generated"))),
                "types should not be declared in a source file matching '*Impl.java', including "
                        + "anonymous and local types, counting @gen.Generated as a sign of generated code"));
        rows.add(row("NamingRules.types binary name",
                NamingRules.types(model, ui, NamingTarget.BINARY_NAME, glob("app.ui.**View"),
                        PatternRuleMode.MUST_MATCH),
                "types where binary name matches 'app.ui.**' should have a binary name matching "
                        + "'app.ui.**View'"));
        rows.add(row("NamingRules.types package name",
                NamingRules.types(model, TypeSelector.simpleName(glob("*Repository")),
                        NamingTarget.PACKAGE_NAME, glob("app.db.**"), PatternRuleMode.MUST_MATCH),
                "types where simple name matches '*Repository' should reside in a package "
                        + "matching 'app.db.**'"));
        rows.add(row("NamingRules.types class file",
                NamingRules.types(model, ui, NamingTarget.CLASS_RESOURCE,
                        JavaPattern.glob(PatternDomain.RESOURCE_PATH, "app/ui/**"),
                        PatternRuleMode.MUST_MATCH),
                "types where binary name matches 'app.ui.**' should have a class file path "
                        + "matching 'app/ui/**'"));
        rows.add(row("NamingRules.types container",
                NamingRules.types(model, ui, NamingTarget.ARTIFACT_CONTAINER,
                        JavaPattern.glob(PatternDomain.RESOURCE_PATH, "**/ui.jar"),
                        PatternRuleMode.MUST_MATCH),
                "types where binary name matches 'app.ui.**' should come from a JAR or "
                        + "directory matching '**/ui.jar'"));
        rows.add(row("NamingRules.members",
                NamingRules.members(model, MemberSelector.all(), NamingTarget.SIMPLE_NAME,
                        glob("*_bad"), PatternRuleMode.MUST_NOT_MATCH),
                "members should not have a name matching '*_bad'"));
        rows.add(row("NamingRules.members options",
                NamingRules.members(model, MemberSelector.methods(), NamingTarget.SIMPLE_NAME,
                        glob("get*"), PatternRuleMode.MUST_MATCH,
                        NamingRuleOptions.defaults().includingGeneratedSubjects()),
                "methods should have a name matching 'get*', including generated members"));
        rows.add(row("NamingRules.packages",
                NamingRules.packages(model, PackageSelector.all(), NamingTarget.PACKAGE_NAME,
                        glob("generated"), PatternRuleMode.MUST_NOT_MATCH),
                "packages should not have a name matching 'generated'"));
        rows.add(row("InheritanceRules.types",
                InheritanceRules.types(model, exactType("impl.GrandChild"), exactType("api.Contract"),
                        HierarchyRuleSpec.transitive(HierarchyRelation.ASSIGNABLE_TO,
                                HierarchyRuleMode.MUST_NOT_MATCH)),
                "types where binary name matches 'impl.GrandChild' should not be assignable to "
                        + "types where binary name matches 'api.Contract', directly or transitively"));
        rows.add(row("InheritanceRules.types hierarchy",
                InheritanceRules.types(model, TypeHierarchy.of(model.types()), exactType("sealed.Root"),
                        exactType("sealed.Allowed"),
                        HierarchyRuleSpec.permitting(HierarchyRuleMode.MUST_NOT_MATCH)),
                "types where binary name matches 'sealed.Root' should not permit types where "
                        + "binary name matches 'sealed.Allowed'"));
        rows.add(row("InheritanceRules.types extends",
                InheritanceRules.types(model, ui, exactType("app.ui.View"),
                        HierarchyRuleSpec.direct(HierarchyRelation.EXTENDS, HierarchyRuleMode.MUST_MATCH)),
                "types where binary name matches 'app.ui.**' should extend types where binary "
                        + "name matches 'app.ui.View'"));
        rows.add(row("InheritanceRules.types implements",
                InheritanceRules.types(model, db, exactType("app.db.Repository"),
                        HierarchyRuleSpec.transitive(HierarchyRelation.IMPLEMENTS,
                                HierarchyRuleMode.MUST_MATCH)),
                "types where binary name matches 'app.db.**' should implement types where "
                        + "binary name matches 'app.db.Repository', directly or transitively"));
        rows.add(row("AnnotationRules.types",
                AnnotationRules.types(model, exactType("sample.Subject"),
                        AnnotationRuleSpec.forbid(AnnotationQuery.metaAnnotated("ann.Marker"))),
                "types where binary name matches 'sample.Subject' should not be meta-annotated "
                        + "with @ann.Marker"));
        rows.add(row("AnnotationRules.types inherited",
                AnnotationRules.types(model, exactType("sample.Child"),
                        AnnotationRuleSpec.forbid(AnnotationQuery.inherited("ann.InheritedMarker"))),
                "types where binary name matches 'sample.Child' should not be annotated with "
                        + "@ann.InheritedMarker, directly or through a superclass"));
        rows.add(row("AnnotationRules.members",
                AnnotationRules.members(model, MemberSelector.declaredBy(ui),
                        AnnotationRuleSpec.require(AnnotationQuery.direct("ann.Config")
                                        .withVisibility(AnnotationVisibility.RUNTIME_VISIBLE))
                                .withValueCondition(AnnotationValueCondition.equalTo("level",
                                        new JavaAnnotationValue.ScalarValue(
                                                JavaAnnotationValue.ScalarKind.INT, "3")))
                                .withValueCondition(AnnotationValueCondition.present("owner"))),
                "members declared by types where binary name matches 'app.ui.**' should be "
                        + "annotated with @ann.Config (runtime-visible) with level = 3 and owner set "
                        + "explicitly"));
        rows.add(row("AnnotationRules.parameters",
                AnnotationRules.parameters(model, MemberSelector.named("call"),
                        AnnotationRuleSpec.forbid(AnnotationQuery.direct("ann.Config"))),
                "parameters of members named 'call' should not be annotated with @ann.Config"));
        rows.add(row("AnnotationRules.packages",
                AnnotationRules.packages(model, PackageSelector.all(),
                        AnnotationRuleSpec.require(AnnotationQuery.direct("ann.Owned"))),
                "packages should be annotated with @ann.Owned"));
        rows.add(row("AnnotationRules.members type use",
                AnnotationRules.members(model, MemberSelector.fields(),
                        AnnotationRuleSpec.forbid(AnnotationQuery.typeUse("ann.Nullable"))),
                "fields should not carry @ann.Nullable as a type-use annotation"));
        rows.add(row("MemberAccessRules.accesses no",
                MemberAccessRules.accesses(model, clients, service,
                        MemberAccessRuleSpec.no(JavaCodeAccessKind.METHOD_CALL)),
                "(code units AND members declared by types where binary name matches "
                        + "'client.Client') should not call (members declared by types where binary name "
                        + "matches 'target.Service' AND members named 'work'), counting only method calls"));
        rows.add(row("MemberAccessRules.accesses only",
                MemberAccessRules.accesses(model, clients, service, MemberAccessRuleSpec.only(
                        JavaCodeAccessKind.METHOD_CALL, JavaCodeAccessKind.CONSTRUCTOR_CALL)),
                "(code units AND members declared by types where binary name matches "
                        + "'client.Client') should only call (members declared by types where binary name "
                        + "matches 'target.Service' AND members named 'work')"));
        rows.add(row("MemberAccessRules.accesses any",
                MemberAccessRules.accesses(model, clients, service,
                        MemberAccessRuleSpec.any(JavaCodeAccessKind.FIELD_READ)),
                "(code units AND members declared by types where binary name matches "
                        + "'client.Client') should access (members declared by types where binary name "
                        + "matches 'target.Service' AND members named 'work') at least once, counting "
                        + "only field reads"));
        rows.add(row("MemberAccessRules.accesses required",
                MemberAccessRules.accesses(model, clients, service,
                        MemberAccessRuleSpec.required(JavaCodeAccessKind.FIELD_READ,
                                        JavaCodeAccessKind.FIELD_WRITE)
                                .withCompilerAccesses(CompilerAccessPolicy.INCLUDE)),
                "(code units AND members declared by types where binary name matches "
                        + "'client.Client') should each access (members declared by types where binary "
                        + "name matches 'target.Service' AND members named 'work'), counting only field "
                        + "reads and field writes, including compiler-generated code"));
        rows.add(row("ModuleDescriptorRules.requires",
                ModuleDescriptorRules.requires(model, ModuleSelector.name(exact("app.module")),
                        glob("java.sql"), ModuleRequireRuleSpec.no(), NonExplicitModulePolicy.REJECT),
                "modules where module name matches 'app.module' should not require modules "
                        + "matching 'java.sql'"));
        rows.add(row("ModuleDescriptorRules.requires flags",
                ModuleDescriptorRules.requires(model, ModuleSelector.all(), glob("app.**"),
                        ModuleRequireRuleSpec.only().withTransitive(DirectiveFlagPolicy.FORBIDDEN)
                                .withStaticPhase(DirectiveFlagPolicy.REQUIRED),
                        NonExplicitModulePolicy.SKIP),
                "modules should only require modules matching 'app.**' (not transitive, "
                        + "static), skipping automatic and unnamed modules"));
        rows.add(row("ModuleDescriptorRules.exports",
                ModuleDescriptorRules.exports(model, ModuleSelector.all(), glob("app.internal.**"),
                        ModulePackageRuleSpec.no(), NonExplicitModulePolicy.REJECT),
                "modules should not export packages matching 'app.internal.**'"));
        rows.add(row("ModuleDescriptorRules.opens",
                ModuleDescriptorRules.opens(model, ModuleSelector.all(), glob("app.model.**"),
                        ModulePackageRuleSpec.only().targetedTo(glob("app.json")),
                        NonExplicitModulePolicy.REJECT),
                "modules should only open packages matching 'app.model.**' to modules matching "
                        + "'app.json'"));
        rows.add(row("ModuleDescriptorRules.uses",
                ModuleDescriptorRules.uses(model, ModuleSelector.all(), glob("app.spi.*"),
                        ModuleRuleMode.REQUIRED, NonExplicitModulePolicy.REJECT),
                "modules should use a service matching 'app.spi.*'"));
        rows.add(row("ModuleDescriptorRules.provides",
                ModuleDescriptorRules.provides(model, ModuleSelector.all(), glob("app.spi.*"),
                        glob("app.internal.**"), ModuleRuleMode.NO, NonExplicitModulePolicy.REJECT),
                "modules should not provide services matching 'app.spi.*' with providers "
                        + "matching 'app.internal.**'"));
        rows.add(row("MetricThresholdRules.enforce",
                MetricThresholdRules.enforce(List.of(), new MetricThreshold(MetricName.TYPE_MEMBER_COUNT,
                        MetricComparison.AT_MOST, MetricAmount.of(4, MetricUnit.MEMBERS))),
                "types should have at most 4 members"));
        rows.add(row("MetricThresholdRules.enforce ratio",
                MetricThresholdRules.enforce(List.of(), new MetricThreshold(
                        MetricName.HENDERSON_SELLERS_LCOM, MetricComparison.AT_MOST,
                        MetricAmount.of(0.8, MetricUnit.RATIO))),
                "types should have a Henderson-Sellers LCOM of at most 0.8"));
        rows.add(row("MetricThresholdRules.enforce at least",
                MetricThresholdRules.enforce(List.of(), new MetricThreshold(MetricName.ABSTRACTNESS,
                        MetricComparison.AT_LEAST, MetricAmount.of(0.25, MetricUnit.RATIO))),
                "components should have an abstractness of at least 0.25"));
        rows.add(row("MetricThresholdRules.enforce lines",
                MetricThresholdRules.enforce(List.of(), new MetricThreshold(MetricName.SOURCE_CODE_LINES,
                        MetricComparison.AT_MOST, MetricAmount.of(400, MetricUnit.LINES))),
                "source files should have at most 400 lines of code"));
        rows.add(row("MetricThresholdRules.enforce system",
                MetricThresholdRules.enforce(List.of(), new MetricThreshold(
                        MetricName.NORMALIZED_CUMULATIVE_COMPONENT_DEPENDENCY, MetricComparison.AT_MOST,
                        MetricAmount.of(1.5, MetricUnit.RATIO))),
                "the component graph should have a normalized cumulative component dependency "
                        + "of at most 1.5"));
        rows.add(row("LayerRules.noAccess",
                LayerRules.noAccess(layers, graph, LayerSelector.named("db"), LayerSelector.named("ui")),
                "layer 'db' should not access layer 'ui'"));
        rows.add(row("LayerRules.noAccess kinds",
                LayerRules.noAccess(layers, graph, LayerSelector.named("db"),
                        LayerSelector.names(List.of("ui", "service")),
                        EnumSet.of(DependencyKind.METHOD_CALL, DependencyKind.FIELD_ACCESS)),
                "layer 'db' should not access layers 'service' and 'ui', counting only field "
                        + "accesses and method calls"));
        rows.add(row("LayerRules.mayOnlyAccess",
                LayerRules.mayOnlyAccess(layers, graph, LayerSelector.named("ui"),
                        LayerSelector.named("service")),
                "layer 'ui' should only access layer 'service'"));
        rows.add(row("LayerRules.mayOnlyAccess kinds",
                LayerRules.mayOnlyAccess(layers, graph, LayerSelector.named("ui"),
                        LayerSelector.named("service"), EnumSet.of(DependencyKind.METHOD_CALL)),
                "layer 'ui' should only access layer 'service', counting only method calls"));
        rows.add(row("LayerRules.onlyAccessedBy",
                LayerRules.onlyAccessedBy(layers, graph, LayerSelector.named("service"),
                        LayerSelector.named("ui")),
                "layer 'service' should only be accessed by layer 'ui'"));
        rows.add(row("LayerRules.onlyAccessedBy kinds",
                LayerRules.onlyAccessedBy(layers, graph, LayerSelector.named("service"),
                        LayerSelector.named("ui"), EnumSet.of(DependencyKind.CONSTRUCTOR_CALL)),
                "layer 'service' should only be accessed by layer 'ui', counting only "
                        + "constructor calls"));
        rows.add(row("LayerRules.isolated",
                LayerRules.isolated(layers, graph, LayerSelector.named("db")),
                "layer 'db' should neither access nor be accessed by other layers"));
        rows.add(row("LayerRules.isolated kinds",
                LayerRules.isolated(layers, graph, LayerSelector.all(),
                        EnumSet.of(DependencyKind.EXTENDS, DependencyKind.IMPLEMENTS)),
                "layers should neither access nor be accessed by other layers, counting only "
                        + "extends clauses and implements clauses"));
        rows.add(row("SliceRules.noDependencies",
                SliceRules.noDependencies(slices, graph, SliceSelector.named("ui"),
                        SliceSelector.named("db")),
                "slice 'ui' should not depend on slice 'db'"));
        rows.add(row("SliceRules.noDependencies kinds",
                SliceRules.noDependencies(slices, graph, SliceSelector.named("ui"),
                        SliceSelector.named("db"), EnumSet.of(DependencyKind.METHOD_CALL)),
                "slice 'ui' should not depend on slice 'db', counting only method calls"));
        rows.add(row("SliceRules.mutuallyIndependent",
                SliceRules.mutuallyIndependent(slices, graph, SliceSelector.all()),
                "slices should not depend on each other"));
        rows.add(row("SliceRules.mutuallyIndependent kinds",
                SliceRules.mutuallyIndependent(slices, graph, SliceSelector.names(List.of("ui", "db")),
                        EnumSet.of(DependencyKind.TYPE_REFERENCE)),
                "slices 'db' and 'ui' should not depend on each other, counting only type "
                        + "references"));
        rows.add(row("PlantUmlRules.layers",
                PlantUmlRules.layers(model, layers, graph, layerDiagram),
                "layers 'db', 'service' and 'ui' should depend on each other exactly as the "
                        + "PlantUML diagram declares, with no dependencies to or from code outside the "
                        + "diagram"));
        rows.add(row("PlantUmlRules.layers options",
                PlantUmlRules.layers(model, layers, graph, layerDiagram,
                        PlantUmlAdherenceOptions.permissive()),
                "layers 'db', 'service' and 'ui' should depend on each other only as the "
                        + "PlantUML diagram declares"));
        rows.add(row("PlantUmlRules.slices",
                PlantUmlRules.slices(model, slices, graph, sliceDiagram),
                "slices 'db', 'service' and 'ui' should depend on each other exactly as the "
                        + "PlantUML diagram declares, with no dependencies to or from code outside the "
                        + "diagram"));
        rows.add(row("PlantUmlRules.slices options",
                PlantUmlRules.slices(model, slices, graph, sliceDiagram,
                        PlantUmlAdherenceOptions.permissive()),
                "slices 'db', 'service' and 'ui' should depend on each other only as the "
                        + "PlantUML diagram declares"));
        rows.add(row("PublicInterfaceRules.onlyAccessApprovedInterfaces",
                PublicInterfaceRules.onlyAccessApprovedInterfaces(model,
                        MemberSelector.declaredBy(exactType("client.Client")), exactType("api.Api"),
                        MemberSelector.allOf(MemberSelector.declaredBy(exactType("api.Api")),
                                MemberSelector.named("work"))),
                "members declared by types where binary name matches 'client.Client' should "
                        + "access other packages only through types where binary name matches 'api.Api' "
                        + "and (members declared by types where binary name matches 'api.Api' AND members "
                        + "named 'work'), which must be public and exported"));
        rows.add(row("ReachabilityRules.unreachablePublicLibraryTypes",
                ReachabilityRules.unreachablePublicLibraryTypes(model, graph,
                        TypeSelector.packageName(glob("app.**"))),
                "types where package name matches 'app.**' should be reachable from public "
                        + "types"));
        rows.add(row("ReachabilityRules.unreachableTypes",
                ReachabilityRules.unreachableTypes(model, graph, TypeSelector.all(),
                        exactType("app.Main"), TypeSelector.none(), exactType("app.Plugin"),
                        TypeSelector.packageName(glob("app.generated.**")),
                        ReachabilityRuleOptions.configuredEntryPoints()),
                "types should be reachable from types where binary name matches 'app.Main' or "
                        + "types where binary name matches 'app.Plugin' (used reflectively), ignoring "
                        + "types where package name matches 'app.generated.**'"));
        rows.add(row("ReachabilityRules.unreachablePublicLibraryPackages",
                ReachabilityRules.unreachablePublicLibraryPackages(model, graph, PackageSelector.all()),
                "packages should be reachable from packages containing public types"));
        rows.add(row("ReachabilityRules.unreachablePackages",
                ReachabilityRules.unreachablePackages(model, graph, PackageSelector.all(),
                        PackageSelector.name(exact("app")), PackageSelector.none(),
                        PackageSelector.none(), PackageSelector.none(),
                        ReachabilityRuleOptions.configuredEntryPoints()
                                .includingOnly(EnumSet.of(DependencyKind.METHOD_CALL))),
                "packages should be reachable from packages where package name matches 'app', "
                        + "counting only method calls"));
        rows.add(row("CoverageRules.types",
                CoverageRules.types(model, TypeSelector.all(), List.of(
                        TypeCoveragePolicy.named("ui", packages("app.ui")),
                        TypeCoveragePolicy.named("db", packages("app.db")))),
                "types should each belong to exactly one of the policies 'db' and 'ui'"));
        rows.add(row("CoverageRules.types exclusions",
                CoverageRules.types(model, TypeSelector.all(), TypeSelector.records(), List.of(
                        TypeCoveragePolicy.named("ui", packages("app.ui")))),
                "types should each belong to the policy 'ui', except records"));
        rows.add(row("CoverageRules.packages",
                CoverageRules.packages(model, PackageSelector.all(), List.of(
                        PackageCoveragePolicy.named("application", PackageSelector.name(glob("app.**"))))),
                "packages should each belong to the policy 'application'"));
        rows.add(row("CoverageRules.packages exclusions",
                CoverageRules.packages(model, PackageSelector.all(), PackageSelector.unnamed(), List.of(
                        PackageCoveragePolicy.named("application", PackageSelector.name(glob("app.**"))))),
                "packages should each belong to the policy 'application', except the unnamed "
                        + "package"));
        rows.add(row("CoverageRules.modules",
                CoverageRules.modules(model, ModuleSelector.all(), List.of(
                        ModuleCoveragePolicy.named("app", ModuleSelector.name(glob("app.**"))))),
                "modules should each belong to the policy 'app'"));
        rows.add(row("CoverageRules.modules exclusions",
                CoverageRules.modules(model, ModuleSelector.all(), ModuleSelector.name(exact("app.test")),
                        List.of(ModuleCoveragePolicy.named("app", ModuleSelector.name(glob("app.**"))))),
                "modules should each belong to the policy 'app', except modules where module "
                        + "name matches 'app.test'"));

        // Identities of the rows above, captured before any sentence was rewritten: changing how a
        // rule reads must never change its rule id, violation ids, or baseline fingerprints.
        MessageDigest identities = MessageDigest.getInstance("SHA-256");
        for (Row row : rows) {
            identities.update((row.name + "=" + row.rule.metadata().semanticIdentity() + "\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        assertEquals("2af5c612e536fad7a17ef9d7aa781a2a2c37933b874bef452bbd53f539a528ba",
                HexFormat.of().formatHex(identities.digest()));

        rows.add(row("DependencyRules.types non-default policies",
                DependencyRules.types(model, graph, ui, db, DependencyRuleSpec.noDependencies()
                        .withSelfDependencies(SelfDependencyPolicy.INCLUDE)
                        .withExternalDependencies(ExternalDependencyPolicy.TREAT_AS_NON_MATCHING)),
                "types where binary name matches 'app.ui.**' should not depend on types where "
                        + "binary name matches 'app.db.**', including self-dependencies, treating "
                        + "code that is not imported as not matching"));
        rows.add(row("CycleRules.packagesAreAcyclic non-default options",
                CycleRules.packagesAreAcyclic(model, graph, PackageSelector.all(),
                        CycleRuleOptions.defaults().withTypeUseDependencies(TypeUseDependencyPolicy.IGNORE)
                                .withSyntheticEdges(SyntheticEdgePolicy.INCLUDE)),
                "packages should be free of dependency cycles, counting only constructor calls, "
                        + "field accesses and method calls, including compiler-generated code"));
        rows.add(row("InheritanceRules.types direct assignability",
                InheritanceRules.types(model, ui, exactType("app.ui.View"),
                        HierarchyRuleSpec.direct(HierarchyRelation.ASSIGNABLE_TO, HierarchyRuleMode.MUST_MATCH)
                                .withUnknownHierarchy(UnknownInheritancePolicy.IGNORE)),
                "types where binary name matches 'app.ui.**' should be directly assignable to "
                        + "types where binary name matches 'app.ui.View', ignoring supertypes that "
                        + "are not imported"));
        rows.add(row("AnnotationRules.types bounded meta-annotation",
                AnnotationRules.types(model, ui, AnnotationRuleSpec.require(
                                AnnotationQuery.metaAnnotated("ann.Marker").withMaximumMetaDepth(2))
                        .withUnknownAnnotations(UnknownAnnotationPolicy.IGNORE)),
                "types where binary name matches 'app.ui.**' should be meta-annotated with "
                        + "@ann.Marker, at most 2 meta-annotation levels deep, ignoring annotations "
                        + "and superclasses that are not imported"));
        rows.add(row("ModuleDescriptorRules.exports unqualified",
                ModuleDescriptorRules.exports(model, ModuleSelector.kind(JavaModuleKind.EXPLICIT),
                        glob("app.api"), ModulePackageRuleSpec.required()
                                .withQualification(DirectiveQualification.UNQUALIFIED),
                        NonExplicitModulePolicy.REJECT),
                "explicit modules should export a package matching 'app.api' to all modules"));
        rows.add(row("MetricThresholdRules.enforce singular",
                MetricThresholdRules.enforce(List.of(), new MetricThreshold(MetricName.TYPE_METHOD_COUNT,
                        MetricComparison.AT_MOST, MetricAmount.of(1, MetricUnit.METHODS))),
                "types should have at most 1 method"));

        List<String> mismatches = new ArrayList<>();
        for (Row row : rows) {
            String sentence = RuleText.parse(row.rule.metadata().description()).text();
            if (!sentence.equals(row.expected)) {
                mismatches.add(row.name + "\n  expected: " + row.expected + "\n  actual:   " + sentence);
            }
            assertFalse(INTERNAL_FORM.matcher(sentence).find(), row.name + " leaks: " + sentence);
            assertFalse(sentence.endsWith("."), row.name + " ends with a period");
            assertEquals(sentence.substring(0, 1).toLowerCase(java.util.Locale.ROOT), sentence.substring(0, 1),
                    row.name + " starts in uppercase");
        }
        assertEquals(List.of(), mismatches, String.join("\n", mismatches));
    }

    @Test
    void selectorTextKeepsItsIdentityButIsShownInWords() {
        List<String[]> table = List.of(
                shown(TypeSelector.kind(JavaTypeKind.RECORD).description().text(), "records"),
                shown(TypeSelector.visibility(TypeVisibility.PACKAGE_PRIVATE).description().text(),
                        "package-private types"),
                shown(TypeSelector.modifier(JavaModifier.ABSTRACT).description().text(), "abstract types"),
                shown(TypeSelector.nesting(JavaNestingKind.TOP_LEVEL).description().text(), "top-level types"),
                shown(TypeSelector.inputKind(ClassFileInput.Kind.JAR).description().text(), "types from JARs"),
                shown(TypeSelector.annotatedWith(AnnotationQuery.direct("a.Service")).description().text(),
                        "types annotated with @a.Service"),
                shown(TypeSelector.annotatedWith(AnnotationQuery.metaAnnotated("a.Stereotype"))
                        .description().text(), "types meta-annotated with @a.Stereotype"),
                shown(TypeSelector.annotatedWith(AnnotationQuery.inherited("a.Marker")).description().text(),
                        "types annotated with @a.Marker (directly or through a superclass)"),
                shown(TypeSelector.assignableTo("a.Api", UnknownHierarchyPolicy.EXCLUDE).description().text(),
                        "types assignable to a.Api (excluding types with an incomplete hierarchy)"),
                shown(PackageSelector.originKind(ClassFileInput.Kind.DIRECTORY).description().text(),
                        "packages from directories"),
                shown(PackageSelector.containing(TypeSelector.binaryName(glob("a.**"))).description().text(),
                        "packages containing types where binary name matches 'a.**'"),
                shown(MemberSelector.visibility(MemberVisibility.PRIVATE).description().text(), "private members"),
                shown(MemberSelector.modifier(JavaMemberModifier.STATIC).description().text(), "static members"),
                shown(MemberSelector.annotatedWith(AnnotationQuery.typeUse("a.Nullable")).description().text(),
                        "members carrying @a.Nullable as a type-use annotation"),
                shown(MemberSelector.declaredBy(TypeSelector.binaryName(glob("a.**"))).description().text(),
                        "members declared by types where binary name matches 'a.**'"),
                shown(MemberSelector.declaredIn(PackageSelector.name(glob("a"))).description().text(),
                        "members declared in packages where package name matches 'a'"),
                shown(MemberSelector.fieldType(new JvmReferenceType("java.lang.String")).description().text(),
                        "fields of type java.lang.String"),
                shown(MemberSelector.returnType(JvmVoidType.VOID).description().text(), "code units returning void"),
                shown(MemberSelector.parameterTypes(JvmPrimitiveType.INT,
                                new JvmArrayType(new JvmReferenceType("java.lang.String"), 1))
                        .description().text(), "code units with parameters (int, java.lang.String[])"),
                shown(MemberSelector.parameterTypes(List.<JvmType>of()).description().text(), "code units without parameters"),
                shown(MemberSelector.signature(new JavaMemberSignature(
                                new JavaTypeName("a.Job"), "run", "(ILjava/lang/String;)V"))
                        .description().text(), "member a.Job#run(int, java.lang.String)"),
                shown(ModuleSelector.kind(JavaModuleKind.AUTOMATIC).description().text(), "automatic modules"),
                shown(ModuleSelector.allOf(ModuleSelector.kind(JavaModuleKind.EXPLICIT),
                                ModuleSelector.name(glob("app.**"))).description().text(),
                        "(module name matches 'app.**' AND explicit modules)"),
                shown(LayerSelector.named("ui").description().text(), "layer 'ui'"),
                // names are free text, so a list of several could also be one name with ", " in it
                shown(LayerSelector.names(List.of("ui", "db")).description().text(), "layers named [db, ui]"),
                shown(LayerSelector.named("db]").description().text(), "layers named [db]]"),
                shown(SliceSelector.names(List.of("a", "b", "c")).description().text(), "slices named [a, b, c]"));
        for (String[] row : table) {
            assertEquals(row[1], RuleText.parse(row[0]).text(), row[0]);
        }
        assertEquals("Keep A AND [B] apart", RuleText.parse("Keep A AND [B] apart").text(),
                "text that is not generated stays as written");
        assertTrue(TypeSelector.kind(JavaTypeKind.RECORD).description().text().endsWith("RECORD"),
                "the selector text itself, which rule ids hash, is unchanged");
    }

    @Test
    void emptySelectionsShowSelectorsInWords() throws Exception {
        TypeModelResult model = model();
        RuleResult members = NamingRules.members(model, MemberSelector.modifier(JavaMemberModifier.NATIVE),
                NamingTarget.SIMPLE_NAME, glob("*"), PatternRuleMode.MUST_MATCH,
                NamingRuleOptions.defaults().includingAnonymousTypes()).check();
        RuleResult metric = MetricThresholdRules.enforce(List.of(), new MetricThreshold(
                MetricName.TYPE_MEMBER_COUNT, MetricComparison.AT_MOST, MetricAmount.of(4, MetricUnit.MEMBERS)))
                .check();

        Diagnostic membersEmpty = empty(members);
        assertEquals("members with modifier NATIVE"
                        + " [anonymous=true, local=false, generated=false, generatedAnnotations=]",
                membersEmpty.context().get("selector"), "diagnostic data keeps the identity text");
        assertEquals("Empty test: no member matches native members, including anonymous types (the members"
                        + " this rule checks), so it checks nothing.",
                FailureText.emptyTest(membersEmpty, members.metadata().description(), false).getFirst());
        assertEquals("Empty test: this rule found no classes to check, so it checks nothing.",
                FailureText.emptyTest(empty(metric), metric.metadata().description(), false).getFirst());
    }

    @Test
    void emptyTestsNameWhatTheSelectorSelectsWhateverThePatternSays() throws Exception {
        TypeModelResult model = model();
        DependencyGraph graph = DependencyGraph.builder().build();
        RuleResult types = DependencyRules.types(model, graph, TypeSelector.packageName(glob("app.uii")),
                TypeSelector.binaryName(glob("app.db.**")), DependencyRuleSpec.noDependencies()).check();
        RuleResult packages = NamingRules.packages(model, PackageSelector.name(glob("app.uii")),
                NamingTarget.PACKAGE_NAME, glob("x.**"), PatternRuleMode.MUST_MATCH).check();
        RuleResult cycles = CycleRules.typesAreAcyclic(model, graph, TypeSelector.none()).check();
        RuleResult required = DependencyRules.types(model, graph, TypeSelector.binaryName(glob("app.ui.**")),
                TypeSelector.binaryName(glob("app.db.**")), DependencyRuleSpec.requiredDependency()).check();

        assertEquals("Empty test: no class matches 'app.uii' (the classes this rule checks), so it checks"
                        + " nothing.",
                FailureText.emptyTest(empty(types), types.metadata().description(), false).getFirst());
        assertEquals("Empty test: no package matches 'app.uii' (the packages this rule checks), so it checks"
                        + " nothing.",
                FailureText.emptyTest(empty(packages), packages.metadata().description(), false).getFirst());
        assertEquals("an empty set of types should be free of dependency cycles",
                RuleText.parse(cycles.metadata().description()).text());
        assertEquals("Empty test: no class matches TypeSelector.none() (the classes this rule checks), so it"
                        + " checks nothing.",
                FailureText.emptyTest(empty(cycles), cycles.metadata().description(), false).getFirst());
        assertEquals(List.of("app/ui/Ui.class   app.ui.Ui has no dependency on types where binary name matches"
                        + " 'app.db.**'"),
                ViolationText.lines(required.violations().getFirst(), 5, false));
    }

    private static Diagnostic empty(RuleResult result) {
        return result.diagnostics().stream()
                .filter(diagnostic -> diagnostic.code().equals(FailureText.EMPTY_SELECTION))
                .findFirst().orElseThrow();
    }

    private static String[] shown(String text, String expected) {
        return new String[] {text, expected};
    }

    private TypeModelResult model() throws IOException {
        for (String name : List.of("app.ui.Ui", "app.service.Service", "app.db.Db")) {
            Path file = temporaryDirectory.resolve(name.replace('.', '/') + ".class");
            Files.createDirectories(file.getParent());
            Files.write(file, ClassFile.of().build(ClassDesc.of(name), builder -> {}));
        }
        var resources = new ClassFileInputEnumerator()
                .enumerate(List.of(ClassFileInput.directory(temporaryDirectory)))
                .resources();
        return new TypeModelBuilder().build(new ClassFileReader().readAll(resources));
    }

    private static JavaPattern glob(String value) {
        return JavaPattern.glob(PatternDomain.QUALIFIED_NAME, value);
    }

    private static JavaPattern exact(String value) {
        return JavaPattern.exact(PatternDomain.QUALIFIED_NAME, value);
    }

    private static TypeSelector exactType(String binaryName) {
        return TypeSelector.binaryName(exact(binaryName));
    }

    private static TypeSelector packages(String name) {
        return TypeSelector.packageName(exact(name));
    }

    private static Row row(String name, ArchitectureRule rule, String expected) {
        return new Row(name, rule, expected);
    }

    private record Row(String name, ArchitectureRule rule, String expected) {}
}
