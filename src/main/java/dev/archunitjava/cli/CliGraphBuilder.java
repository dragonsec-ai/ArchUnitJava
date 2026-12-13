package dev.archunitjava.cli;

import dev.archunitjava.graph.DependencyEvidence;
import dev.archunitjava.graph.DependencyGraph;
import dev.archunitjava.graph.DependencyKind;
import dev.archunitjava.graph.MemberId;
import dev.archunitjava.graph.TypeId;
import dev.archunitjava.model.DeclarationDependencyEvidenceKind;
import dev.archunitjava.model.DeclarationDependencyExtractor;
import dev.archunitjava.model.DeclarationDependencyOwner;
import dev.archunitjava.model.DeclarationDependencySource;
import dev.archunitjava.model.DeclarationDependencySourceKind;
import dev.archunitjava.model.DeclarationLocation;
import dev.archunitjava.model.InvalidJvmDescriptorException;
import dev.archunitjava.model.JavaBootstrapArgument;
import dev.archunitjava.model.JavaCodeAccessKind;
import dev.archunitjava.model.JavaConstantEvidence;
import dev.archunitjava.model.JavaConstantEvidenceKind;
import dev.archunitjava.model.JavaDynamicCallSite;
import dev.archunitjava.model.JavaExceptionEvidence;
import dev.archunitjava.model.JavaExceptionEvidenceKind;
import dev.archunitjava.model.JavaMember;
import dev.archunitjava.model.JavaMemberSignature;
import dev.archunitjava.model.JavaMethodHandle;
import dev.archunitjava.model.JavaType;
import dev.archunitjava.model.JvmArrayType;
import dev.archunitjava.model.JvmDescriptors;
import dev.archunitjava.model.JvmReferenceType;
import dev.archunitjava.model.JvmType;
import dev.archunitjava.model.TypeModelResult;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Builds the CLI graph from library-owned static model values without loading target classes.
 *
 * <p>Edges come from declarations, field and method accesses, constructor calls, class literals,
 * {@code instanceof}, casts, array creation, caught and declared exceptions, method and constructor
 * references (to the type the reference names, where the class file shows it), lambda functional
 * interfaces, and type-pattern switch labels. A class constant that nothing else in the class file
 * uses (javac keeps one for each class whose compile-time constants it inlined) adds an edge without
 * a line, and only when no other edge already links the two types.
 */
final class CliGraphBuilder {
    private static final String SWITCH_BOOTSTRAPS = "java.lang.runtime.SwitchBootstraps";

    private CliGraphBuilder() {}

    static DependencyGraph build(TypeModelResult model) {
        Edges edges = new Edges(DependencyGraph.builder());
        model.types().forEach(type -> edges.graph.addNode(TypeId.ofBinaryName(type.binaryName())));
        var declarations = new DeclarationDependencyExtractor().extract(model.types());
        declarations.dependencies().forEach(dependency -> {
            TypeId origin = TypeId.ofBinaryName(dependency.origin().binaryName());
            TypeId target = TypeId.ofBinaryName(dependency.target().binaryName());
            dependency.sources().forEach(source -> edges.add(
                    origin, target,
                    declarationKind(source.kind(), dependency.evidenceKind()),
                    declarationEvidence(source)));
        });
        Set<String> extended = new HashSet<>();
        model.types().forEach(type -> type.superclass().ifPresent(value -> extended.add(value.binaryName())));
        for (JavaType type : model.types()) {
            TypeId origin = TypeId.ofBinaryName(type.binaryName());
            for (JavaMember member : type.declaredMembers()) {
                JavaMemberSignature signature = member.signature();
                MemberId owner = MemberId.of(origin, signature.name(), signature.descriptor());
                member.codeAccesses().forEach(access -> targetType(access.target().ownerType())
                        .ifPresent(target -> edges.add(origin, TypeId.ofBinaryName(target),
                                accessKind(access.kind()), access.location().dependencyEvidence(owner))));
                member.exceptionEvidence().forEach(exception -> exception(edges, origin, owner, exception));
                member.dynamicCallSites().forEach(site -> dynamic(edges, origin, owner, site, extended));
            }
            for (JavaConstantEvidence constant : type.constantPoolEvidence().constants()) {
                constant(edges, origin, constant);
            }
        }
        for (JavaType type : model.types()) {
            TypeId origin = TypeId.ofBinaryName(type.binaryName());
            DependencyEvidence evidence = typeEvidence(type.location());
            type.constantPoolEvidence().constants().stream()
                    .filter(constant -> constant.kind() == JavaConstantEvidenceKind.CLASS_REFERENCE)
                    .flatMap(constant -> constant.referencedTypes().stream())
                    .forEach(referenced -> targetType(referenced).ifPresent(name -> {
                        TypeId target = TypeId.ofBinaryName(name);
                        if (!target.equals(origin) && !edges.linked(origin, target)) {
                            edges.add(origin, target, DependencyKind.TYPE_REFERENCE, evidence);
                        }
                    }));
        }
        return edges.graph.build();
    }

    private static void exception(
            Edges edges, TypeId origin, MemberId owner, JavaExceptionEvidence exception) {
        if (exception.targetType().isEmpty()) return;
        TypeId target = TypeId.ofBinaryName(exception.targetType().orElseThrow().binaryName());
        if (exception.kind() == JavaExceptionEvidenceKind.DECLARED_THROWS) {
            edges.reference(origin, target, DependencyKind.THROWS,
                    memberEvidence(exception.declarationLocation(), owner));
        } else if (exception.kind() == JavaExceptionEvidenceKind.CAUGHT_HANDLER
                && exception.bytecodeLocation().isPresent()) {
            edges.reference(origin, target, DependencyKind.TYPE_REFERENCE,
                    exception.bytecodeLocation().orElseThrow().dependencyEvidence(owner));
        }
    }

    private static void dynamic(
            Edges edges, TypeId origin, MemberId owner, JavaDynamicCallSite site, Set<String> extended) {
        DependencyEvidence evidence = site.location().dependencyEvidence(owner);
        site.functionalInterfaces().forEach(type -> edges.reference(
                origin, TypeId.ofBinaryName(type.binaryName()), DependencyKind.TYPE_REFERENCE, evidence));
        site.lambdaImplementation().ifPresent(handle -> namedType(site, handle, extended)
                .flatMap(CliGraphBuilder::targetType)
                .ifPresent(target -> edges.reference(
                        origin, TypeId.ofBinaryName(target), handleKind(handle), evidence)));
        boolean typeSwitch = site.bootstrapMethod().ownerType() instanceof JvmReferenceType bootstrap
                && bootstrap.binaryName().equals(SWITCH_BOOTSTRAPS);
        for (int index = 0; index < site.bootstrapArguments().size(); index++) {
            JavaBootstrapArgument argument = site.bootstrapArguments().get(index);
            // a lambda's or method reference's implementation is the second argument, handled above
            if (index != 1 || site.lambdaImplementation().isEmpty()) {
                argument.methodHandle().ifPresent(handle -> targetType(handle.ownerType()).ifPresent(target ->
                        edges.reference(origin, TypeId.ofBinaryName(target), handleKind(handle), evidence)));
            }
            if (argument.kind().equals("CLASS")) {
                descriptorType(argument.encodedValue()).ifPresent(target -> edges.reference(
                        origin, TypeId.ofBinaryName(target),
                        typeSwitch ? DependencyKind.INSTANCEOF : DependencyKind.TYPE_REFERENCE,
                        evidence));
            }
        }
    }

    /**
     * The type a lambda's or method reference's implementation is named by at the call site, when
     * the class file shows it. javac's method handle names the class that declares the member,
     * which for an inherited member is a supertype the source never named. For an instance method
     * the receiver type is in the call site instead: the captured receiver of a bound reference
     * ({@code expr::m}), else the first parameter of the instantiated method type
     * ({@code Type::m}). A static method reached through a subclass ({@code Sub::make}) leaves no
     * trace of the subclass, so its declaring class counts only when no imported class extends it.
     */
    private static Optional<JvmType> namedType(
            JavaDynamicCallSite site, JavaMethodHandle handle, Set<String> extended) {
        return switch (handle.kind()) {
            case VIRTUAL, INTERFACE_VIRTUAL -> site.invocationType().parameterTypes().isEmpty()
                    ? instantiatedReceiver(site) : Optional.of(site.invocationType().parameterTypes().getFirst());
            case STATIC -> handle.ownerType() instanceof JvmReferenceType declaring
                    && extended.contains(declaring.binaryName())
                    ? Optional.empty() : Optional.of(handle.ownerType());
            default -> Optional.of(handle.ownerType());
        };
    }

    private static Optional<JvmType> instantiatedReceiver(JavaDynamicCallSite site) {
        if (site.bootstrapArguments().size() < 3) return Optional.empty();
        try {
            List<JvmType> parameters = JvmDescriptors.parseMethod(
                    site.bootstrapArguments().get(2).encodedValue()).parameterTypes();
            return parameters.isEmpty() ? Optional.empty() : Optional.of(parameters.getFirst());
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static DependencyKind handleKind(JavaMethodHandle handle) {
        return switch (handle.kind()) {
            case CONSTRUCTOR -> DependencyKind.CONSTRUCTOR_CALL;
            case GETTER, SETTER, STATIC_GETTER, STATIC_SETTER -> DependencyKind.FIELD_ACCESS;
            default -> DependencyKind.METHOD_CALL;
        };
    }

    private static void constant(Edges edges, TypeId origin, JavaConstantEvidence constant) {
        DependencyKind kind = switch (constant.kind()) {
            case CLASS_LITERAL -> DependencyKind.CLASS_LITERAL;
            case INSTANCEOF -> DependencyKind.INSTANCEOF;
            case CHECKCAST, ARRAY_CREATION -> DependencyKind.TYPE_REFERENCE;
            default -> null;
        };
        if (kind == null || constant.loadSite().isEmpty()) return;
        var site = constant.loadSite().orElseThrow();
        DependencyEvidence evidence = site.location().dependencyEvidence(
                MemberId.of(origin, site.owner().name(), site.owner().descriptor()));
        constant.referencedTypes().forEach(type -> targetType(type).ifPresent(target ->
                edges.reference(origin, TypeId.ofBinaryName(target), kind, evidence)));
    }

    private static DependencyEvidence declarationEvidence(DeclarationDependencySource source) {
        Optional<MemberId> owner = source.owner() instanceof DeclarationDependencyOwner.MemberOwner member
                ? Optional.of(MemberId.of(
                        TypeId.ofBinaryName(member.member().owner().binaryName()),
                        member.member().name(), member.member().descriptor()))
                : Optional.empty();
        return new DependencyEvidence(
                source.location().resource().locationId(),
                owner,
                OptionalInt.empty(),
                source.location().sourceFile().map(value -> value.value()),
                OptionalInt.empty());
    }

    private static DependencyEvidence memberEvidence(DeclarationLocation location, MemberId owner) {
        return new DependencyEvidence(
                location.resource().locationId(),
                Optional.of(owner),
                OptionalInt.empty(),
                location.sourceFile().map(value -> value.value()),
                OptionalInt.empty());
    }

    private static DependencyEvidence typeEvidence(DeclarationLocation location) {
        return new DependencyEvidence(
                location.resource().locationId(),
                Optional.empty(),
                OptionalInt.empty(),
                location.sourceFile().map(value -> value.value()),
                OptionalInt.empty());
    }

    private static DependencyKind declarationKind(
            DeclarationDependencySourceKind source, DeclarationDependencyEvidenceKind evidence) {
        if (evidence == DeclarationDependencyEvidenceKind.ANNOTATION) return DependencyKind.ANNOTATION;
        if (evidence == DeclarationDependencyEvidenceKind.GENERIC_ONLY) {
            return DependencyKind.GENERIC_SIGNATURE;
        }
        return switch (source) {
            case SUPERCLASS -> DependencyKind.EXTENDS;
            case INTERFACE -> DependencyKind.IMPLEMENTS;
            case FIELD_DESCRIPTOR, RECORD_COMPONENT_DESCRIPTOR -> DependencyKind.FIELD_TYPE;
            case METHOD_PARAMETER_DESCRIPTOR -> DependencyKind.METHOD_PARAMETER_TYPE;
            case METHOD_RETURN_DESCRIPTOR -> DependencyKind.METHOD_RETURN_TYPE;
            case CLASS_GENERIC_SIGNATURE, FIELD_GENERIC_SIGNATURE, METHOD_GENERIC_SIGNATURE,
                    RECORD_COMPONENT_GENERIC_SIGNATURE -> DependencyKind.GENERIC_SIGNATURE;
            case ANNOTATION_DEFAULT_VALUE, ANNOTATION_TYPE, ANNOTATION_VALUE ->
                    DependencyKind.ANNOTATION;
            case PERMITTED_SUBCLASS -> DependencyKind.TYPE_REFERENCE;
        };
    }

    private static DependencyKind accessKind(JavaCodeAccessKind kind) {
        return switch (kind) {
            case CONSTRUCTOR_CALL -> DependencyKind.CONSTRUCTOR_CALL;
            case FIELD_READ, FIELD_WRITE -> DependencyKind.FIELD_ACCESS;
            case METHOD_CALL -> DependencyKind.METHOD_CALL;
        };
    }

    private static Optional<String> descriptorType(String descriptor) {
        try {
            return targetType(JvmDescriptors.parseField(descriptor));
        } catch (InvalidJvmDescriptorException invalid) {
            return Optional.empty();
        }
    }

    private static Optional<String> targetType(JvmType type) {
        if (type instanceof JvmReferenceType reference) return Optional.of(reference.binaryName());
        if (type instanceof JvmArrayType array) return targetType(array.elementType());
        return Optional.empty();
    }

    /** Graph builder that also remembers which origin and target types are already linked. */
    private static final class Edges {
        private final DependencyGraph.Builder graph;
        private final Set<String> linked = new HashSet<>();

        Edges(DependencyGraph.Builder graph) {
            this.graph = graph;
        }

        void add(TypeId origin, TypeId target, DependencyKind kind, DependencyEvidence evidence) {
            graph.addNode(origin).addNode(target).addDependency(origin, target, kind, evidence);
            linked.add(origin.binaryName() + '\0' + target.binaryName());
        }

        /** Adds an edge found in code or constants; a type's references to itself add nothing. */
        void reference(TypeId origin, TypeId target, DependencyKind kind, DependencyEvidence evidence) {
            if (!origin.equals(target)) add(origin, target, kind, evidence);
        }

        boolean linked(TypeId origin, TypeId target) {
            return linked.contains(origin.binaryName() + '\0' + target.binaryName());
        }
    }
}
