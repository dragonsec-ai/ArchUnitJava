package dev.archunitjava.importer;

import java.lang.classfile.AttributedElement;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.Attribute;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassFileElement;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CompoundElement;
import java.lang.classfile.TypeAnnotation;
import java.lang.classfile.Instruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.ThrowInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.NewMultiArrayInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.classfile.attribute.StackMapFrameInfo;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.ConstantDynamicEntry;
import java.lang.classfile.constantpool.MethodHandleEntry;
import java.lang.classfile.constantpool.MethodTypeEntry;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/** JDK Class-File API implementation. No JDK parser model escapes this class. */
final class JdkClassFileParserBackend implements ClassFileParserBackend {
    private final ClassFile classFile = ClassFile.of();

    @Override
    public ParsedClassHeader parse(byte[] bytes, TraversalObserver observer) {
        observer.phase(ClassFileTraversalPhase.PARSE_MODEL);
        ClassModel model = classFile.parse(bytes);
        observer.phase(ClassFileTraversalPhase.TRAVERSE_MODEL);
        traverse(model);
        observer.phase(ClassFileTraversalPhase.ADAPT_MODEL);
        String binaryName = model.thisClass().asInternalName().replace('/', '.');
        List<ParsedMember> members = new ArrayList<>();
        List<ParsedAnnotationOccurrence> annotations = new ArrayList<>();
        List<ParsedAnnotationDefault> annotationDefaults = new ArrayList<>();
        List<ParsedRecordComponent> recordComponents = new ArrayList<>();
        addDeclarationAnnotations(
                model, ParsedAnnotationOccurrence.Container.TYPE, "", "", annotations);
        addTypeAnnotations(
                model, ParsedAnnotationOccurrence.Container.TYPE, "", "", null, annotations);
        model.fields().forEach(field -> {
            String name = field.fieldName().stringValue();
            String descriptor = field.fieldType().stringValue();
            members.add(new ParsedMember(
                    ParsedMember.Kind.FIELD,
                    name,
                    descriptor,
                    field.flags().flagsMask(),
                    false,
                    List.of(),
                    signature(field),
                    List.of(),
                    List.of(),
                    List.of()));
            addDeclarationAnnotations(
                    field, ParsedAnnotationOccurrence.Container.FIELD, name, descriptor, annotations);
            addTypeAnnotations(
                    field,
                    ParsedAnnotationOccurrence.Container.FIELD,
                    name,
                    descriptor,
                    null,
                    annotations);
        });
        model.methods().forEach(method -> {
            String name = method.methodName().stringValue();
            String descriptor = method.methodType().stringValue();
            var code = method.code();
            List<ParsedLineNumber> lines = lineNumbers(code);
            members.add(new ParsedMember(
                    ParsedMember.Kind.METHOD,
                    name,
                    descriptor,
                    method.flags().flagsMask(),
                    code.isPresent(),
                    lines,
                    signature(method),
                    code.map(JdkClassFileParserBackend::codeAccesses).orElse(List.of()),
                    code.map(JdkClassFileParserBackend::dynamicCallSites).orElse(List.of()),
                    exceptionEvidence(method, code),
                    methodParameters(method)));
            addDeclarationAnnotations(
                    method, ParsedAnnotationOccurrence.Container.METHOD, name, descriptor, annotations);
            addParameterAnnotations(method, name, descriptor, annotations);
            addTypeAnnotations(
                    method,
                    ParsedAnnotationOccurrence.Container.METHOD,
                    name,
                    descriptor,
                    null,
                    annotations);
            code.ifPresent(value -> addTypeAnnotations(
                    value,
                    ParsedAnnotationOccurrence.Container.METHOD,
                    name,
                    descriptor,
                    requireCodeAttribute(value),
                    annotations));
            method.findAttributes(Attributes.annotationDefault()).stream()
                    .map(attribute -> new ParsedAnnotationDefault(
                            name, descriptor, annotationValue(attribute.defaultValue())))
                    .sorted()
                    .forEach(annotationDefaults::add);
        });
        model.findAttributes(Attributes.record()).stream()
                .flatMap(attribute -> attribute.components().stream())
                .sorted(Comparator.comparing(component -> component.name().stringValue()))
                .forEach(component -> {
                    String name = component.name().stringValue();
                    String descriptor = component.descriptor().stringValue();
                    recordComponents.add(new ParsedRecordComponent(
                            name, descriptor, signature(component)));
                    addDeclarationAnnotations(
                            component,
                            ParsedAnnotationOccurrence.Container.RECORD_COMPONENT,
                            name,
                            descriptor,
                            annotations);
                    addTypeAnnotations(
                            component,
                            ParsedAnnotationOccurrence.Container.RECORD_COMPONENT,
                            name,
                            descriptor,
                            null,
                            annotations);
                });
        var sourceFile = model.findAttributes(Attributes.sourceFile()).stream()
                .map(attribute -> attribute.sourceFile().stringValue())
                .sorted()
                .findFirst();
        var permittedSubclassAttributes = model.findAttributes(Attributes.permittedSubclasses());
        List<String> permittedSubclasses = permittedSubclassAttributes.stream()
                .flatMap(attribute -> attribute.permittedSubclasses().stream())
                .map(entry -> entry.asInternalName().replace('/', '.'))
                .sorted()
                .toList();
        List<ParsedInnerClass> innerClasses = model.findAttributes(Attributes.innerClasses()).stream()
                .flatMap(attribute -> attribute.classes().stream())
                .map(entry -> new ParsedInnerClass(
                        binaryName(entry.innerClass().asInternalName()),
                        entry.outerClass().map(value -> binaryName(value.asInternalName())),
                        entry.innerName().map(value -> value.stringValue()),
                        entry.flagsMask()))
                .sorted()
                .toList();
        List<ParsedEnclosingMethod> enclosingMethods = model
                .findAttributes(Attributes.enclosingMethod()).stream()
                .map(attribute -> new ParsedEnclosingMethod(
                        binaryName(attribute.enclosingClass().asInternalName()),
                        attribute.enclosingMethodName().map(value -> value.stringValue()),
                        attribute.enclosingMethodType().map(value -> value.stringValue())))
                .sorted()
                .toList();
        List<String> nestHosts = model.findAttributes(Attributes.nestHost()).stream()
                .map(attribute -> binaryName(attribute.nestHost().asInternalName()))
                .sorted()
                .toList();
        List<String> nestMembers = model.findAttributes(Attributes.nestMembers()).stream()
                .flatMap(attribute -> attribute.nestMembers().stream())
                .map(entry -> binaryName(entry.asInternalName()))
                .sorted()
                .toList();
        return new ParsedClassHeader(
                binaryName,
                model.flags().flagsMask(),
                model.majorVersion(),
                model.minorVersion(),
                model.isModuleInfo(),
                model.superclass().map(entry -> entry.asInternalName().replace('/', '.')),
                model.interfaces().stream()
                        .map(entry -> entry.asInternalName().replace('/', '.'))
                        .sorted()
                        .toList(),
                sourceFile,
                List.copyOf(members),
                List.copyOf(annotations),
                List.copyOf(annotationDefaults),
                signature(model),
                !model.findAttributes(Attributes.record()).isEmpty(),
                List.copyOf(recordComponents),
                !permittedSubclassAttributes.isEmpty(),
                permittedSubclasses,
                new ParsedNestingMetadata(
                        innerClasses, enclosingMethods, nestHosts, nestMembers),
                constantPoolEvidence(model),
                moduleDescriptor(model));
    }

    private static List<ParsedMethodParameter> methodParameters(
            java.lang.classfile.MethodModel method) {
        return method.findAttribute(Attributes.methodParameters()).stream()
                .flatMap(attribute -> java.util.stream.IntStream
                        .range(0, attribute.parameters().size())
                        .mapToObj(index -> {
                            var parameter = attribute.parameters().get(index);
                            return new ParsedMethodParameter(
                                    index,
                                    parameter.name().map(value -> value.stringValue()),
                                    parameter.flagsMask());
                        }))
                .toList();
    }

    private static String binaryName(String internalName) {
        return internalName.replace('/', '.');
    }

    private static Optional<String> signature(AttributedElement element) {
        return element.findAttributes(Attributes.signature()).stream()
                .map(attribute -> attribute.signature().stringValue())
                .sorted()
                .findFirst();
    }

    private static Optional<ParsedModuleDescriptor> moduleDescriptor(ClassModel model) {
        return model.findAttributes(Attributes.module()).stream()
                .map(attribute -> new ParsedModuleDescriptor(
                        attribute.moduleName().name().stringValue(),
                        attribute.moduleFlagsMask(),
                        attribute.moduleVersion().map(value -> value.stringValue()),
                        attribute.requires().stream()
                                .map(value -> new ParsedModuleRequire(
                                        value.requires().name().stringValue(),
                                        value.requiresFlagsMask(),
                                        value.requiresVersion().map(version -> version.stringValue())))
                                .toList(),
                        attribute.exports().stream()
                                .map(value -> new ParsedModulePackageDirective(
                                        ParsedModulePackageDirective.Kind.EXPORTS,
                                        binaryName(value.exportedPackage().name().stringValue()),
                                        value.exportsFlagsMask(),
                                        value.exportsTo().stream()
                                                .map(target -> target.name().stringValue())
                                                .toList()))
                                .toList(),
                        attribute.opens().stream()
                                .map(value -> new ParsedModulePackageDirective(
                                        ParsedModulePackageDirective.Kind.OPENS,
                                        binaryName(value.openedPackage().name().stringValue()),
                                        value.opensFlagsMask(),
                                        value.opensTo().stream()
                                                .map(target -> target.name().stringValue())
                                                .toList()))
                                .toList(),
                        attribute.uses().stream()
                                .map(value -> binaryName(value.asInternalName()))
                                .toList(),
                        attribute.provides().stream()
                                .map(value -> new ParsedModuleProvide(
                                        binaryName(value.provides().asInternalName()),
                                        value.providesWith().stream()
                                                .map(provider -> binaryName(provider.asInternalName()))
                                                .toList()))
                                .toList()))
                .findFirst();
    }

    private static ParsedConstantPoolEvidence constantPoolEvidence(ClassModel model) {
        List<ParsedConstantEvidence> evidence = new ArrayList<>();
        for (var entry : model.constantPool()) {
            if (entry instanceof MethodTypeEntry methodType) {
                evidence.add(new ParsedConstantEvidence(
                        ParsedConstantEvidence.Kind.METHOD_TYPE,
                        methodType.index(),
                        methodType.descriptor().stringValue(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
            } else if (entry instanceof MethodHandleEntry handle) {
                ParsedMethodHandle parsed = methodHandle(handle.asSymbol());
                evidence.add(new ParsedConstantEvidence(
                        ParsedConstantEvidence.Kind.METHOD_HANDLE,
                        handle.index(),
                        parsed.lookupDescriptor(),
                        Optional.of(parsed),
                        Optional.empty(),
                        Optional.empty()));
            } else if (entry instanceof ConstantDynamicEntry dynamic) {
                List<ParsedBootstrapArgument> arguments = dynamic.bootstrap().arguments().stream()
                        .map(value -> bootstrapArgument(value.constantValue()))
                        .toList();
                int retained = Math.min(arguments.size(), ParsedDynamicConstant.MAXIMUM_BOOTSTRAP_ARGUMENTS);
                ParsedDynamicConstant parsed = new ParsedDynamicConstant(
                        dynamic.name().stringValue(),
                        dynamic.type().stringValue(),
                        methodHandle(dynamic.bootstrap().bootstrapMethod().asSymbol()),
                        arguments.stream().limit(retained).toList(),
                        arguments.size(),
                        arguments.size() > retained);
                evidence.add(new ParsedConstantEvidence(
                        ParsedConstantEvidence.Kind.DYNAMIC_CONSTANT,
                        dynamic.index(),
                        dynamic.type().stringValue(),
                        Optional.empty(),
                        Optional.of(parsed),
                        Optional.empty()));
            }
        }
        model.methods().forEach(method -> method.code().ifPresent(code ->
                addInstructionEvidence(
                        method.methodName().stringValue(),
                        method.methodType().stringValue(),
                        code,
                        lineNumbers(method.code()),
                        evidence)));
        if (!model.isModuleInfo()) addUnreferencedClassEvidence(model, evidence);
        List<ParsedConstantEvidence> kept = ParsedConstantPoolEvidence.bounded(evidence);
        return new ParsedConstantPoolEvidence(kept, evidence.size(), evidence.size() > kept.size());
    }

    private static List<ParsedLineNumber> lineNumbers(Optional<java.lang.classfile.CodeModel> code) {
        return code.stream()
                .flatMap(value -> value.findAttributes(Attributes.lineNumberTable()).stream())
                .flatMap(attribute -> attribute.lineNumbers().stream())
                .map(line -> new ParsedLineNumber(line.startPc(), line.lineNumber()))
                .sorted()
                .toList();
    }

    /** The line of the greatest preceding table offset (the smallest line on ties), or -1. */
    private static int lineAt(List<ParsedLineNumber> lines, int bytecodeOffset) {
        ParsedLineNumber best = null;
        for (ParsedLineNumber line : lines) {
            if (line.bytecodeOffset() > bytecodeOffset) break;
            if (best == null || line.bytecodeOffset() > best.bytecodeOffset()) best = line;
        }
        return best == null ? -1 : best.lineNumber();
    }

    /**
     * Class literals and the type operands of instanceof, checkcast, and array creation, once per
     * constant, kind, and line of the member.
     */
    private static void addInstructionEvidence(
            String memberName,
            String memberDescriptor,
            java.lang.classfile.CodeModel code,
            List<ParsedLineNumber> lines,
            List<ParsedConstantEvidence> evidence) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        int bytecodeOffset = 0;
        for (Object element : code) {
            if (!(element instanceof Instruction instruction)) continue;
            ParsedConstantEvidence value = instructionEvidence(
                    instruction, new ParsedConstantLoadSite(memberName, memberDescriptor, bytecodeOffset));
            if (value != null && seen.add(value.kind() + "\0" + value.constantPoolIndex() + "\0"
                    + value.descriptor() + "\0" + lineAt(lines, bytecodeOffset))) {
                evidence.add(value);
            }
            bytecodeOffset += instruction.sizeInBytes();
        }
    }

    /**
     * Evidence for one instruction, or null. A type operand that cannot be decoded adds no
     * evidence and leaves the class as it is imported without it; a class literal that cannot be
     * decoded rejects the class, as it always has.
     */
    private static ParsedConstantEvidence instructionEvidence(
            Instruction instruction, ParsedConstantLoadSite site) {
        if (instruction instanceof ConstantInstruction.LoadConstantInstruction load
                && load.constantEntry() instanceof ClassEntry literal) {
            return new ParsedConstantEvidence(
                    ParsedConstantEvidence.Kind.CLASS_LITERAL,
                    literal.index(),
                    literal.asSymbol().descriptorString(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(site));
        }
        ClassEntry classEntry;
        ParsedConstantEvidence.Kind kind;
        String descriptor;
        try {
            if (instruction instanceof TypeCheckInstruction check) {
                classEntry = check.type();
                kind = check.opcode() == Opcode.INSTANCEOF
                        ? ParsedConstantEvidence.Kind.INSTANCEOF : ParsedConstantEvidence.Kind.CHECKCAST;
            } else if (instruction instanceof NewReferenceArrayInstruction array) {
                classEntry = array.componentType();
                kind = ParsedConstantEvidence.Kind.ARRAY_CREATION;
            } else if (instruction instanceof NewMultiArrayInstruction array) {
                classEntry = array.arrayType();
                kind = ParsedConstantEvidence.Kind.ARRAY_CREATION;
            } else {
                return null;
            }
            descriptor = classEntry.asSymbol().descriptorString();
        } catch (RuntimeException undecodable) {
            return null;
        }
        return new ParsedConstantEvidence(
                kind, classEntry.index(), descriptor, Optional.empty(), Optional.empty(), Optional.of(site));
    }

    /**
     * Class entries that the class file uses nowhere: no class structure, member reference,
     * instruction, handler, bootstrap argument, or stack-map frame refers to them. javac 9 and
     * later keep such an entry for each class whose compile-time constants it inlined, so it is
     * the only trace of that dependency. javac also lists every nested class with an entry in
     * {@code InnerClasses}, which is bookkeeping rather than use: a nested class listed only there
     * counts as unused unless it is this class's own nest, or a descriptor or signature in the
     * class file names it (javac lists those too). When anything this needs cannot be decoded,
     * no such entry is reported.
     */
    private static void addUnreferencedClassEvidence(
            ClassModel model, List<ParsedConstantEvidence> evidence) {
        java.util.Map<Integer, ClassEntry> unused = new java.util.TreeMap<>();
        try {
            java.util.Set<Integer> referenced = usedClassEntries(model);
            String self = model.thisClass().asInternalName();
            java.util.Set<Integer> listedNested = new java.util.HashSet<>();
            java.util.Set<Integer> ownMembers = new java.util.HashSet<>();
            model.findAttribute(Attributes.innerClasses()).ifPresent(attribute ->
                    attribute.classes().forEach(value -> {
                        listedNested.add(value.innerClass().index());
                        if (value.outerClass().filter(outer -> outer.asInternalName().equals(self)).isPresent()) {
                            ownMembers.add(value.innerClass().index());
                        }
                    }));
            for (var entry : model.constantPool()) {
                if (!(entry instanceof ClassEntry classEntry) || referenced.contains(classEntry.index())) continue;
                if (listedNested.contains(classEntry.index())
                        && (ownMembers.contains(classEntry.index())
                                || ownNest(self, classEntry.asInternalName())
                                || namedInDescriptor(model, classEntry.asInternalName()))) {
                    continue;
                }
                unused.put(classEntry.index(), classEntry);
            }
            if (!unused.isEmpty()) unused.keySet().removeAll(stackMapClassEntries(model));
        } catch (RuntimeException undecodable) {
            return; // what the class file uses is unknown, so no entry can be called unused
        }
        for (ClassEntry classEntry : unused.values()) {
            String descriptor;
            try {
                descriptor = classEntry.asSymbol().descriptorString();
            } catch (IllegalArgumentException invalid) {
                continue; // an unused malformed entry is no evidence and must not fail the class
            }
            evidence.add(new ParsedConstantEvidence(
                    ParsedConstantEvidence.Kind.CLASS_REFERENCE,
                    classEntry.index(),
                    descriptor,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty()));
        }
    }

    /**
     * Class entries used by the class structure, member references, bootstrap arguments, nesting
     * attributes (other than an {@code InnerClasses} inner-class entry), declared exceptions,
     * handlers, and instructions. An instruction operand that is not a class entry uses none.
     */
    private static java.util.Set<Integer> usedClassEntries(ClassModel model) {
        java.util.Set<Integer> referenced = new java.util.HashSet<>();
        referenced.add(model.thisClass().index());
        model.superclass().ifPresent(entry -> referenced.add(entry.index()));
        model.interfaces().forEach(entry -> referenced.add(entry.index()));
        for (var entry : model.constantPool()) {
            if (entry instanceof MemberRefEntry reference) referenced.add(reference.owner().index());
        }
        model.findAttribute(Attributes.bootstrapMethods()).ifPresent(attribute ->
                attribute.bootstrapMethods().forEach(method -> method.arguments().forEach(argument -> {
                    if (argument instanceof ClassEntry entry) referenced.add(entry.index());
                })));
        model.findAttribute(Attributes.innerClasses()).ifPresent(attribute ->
                attribute.classes().forEach(value ->
                        value.outerClass().ifPresent(entry -> referenced.add(entry.index()))));
        model.findAttribute(Attributes.enclosingMethod()).ifPresent(attribute ->
                referenced.add(attribute.enclosingClass().index()));
        model.findAttribute(Attributes.nestHost()).ifPresent(attribute ->
                referenced.add(attribute.nestHost().index()));
        model.findAttribute(Attributes.nestMembers()).ifPresent(attribute ->
                attribute.nestMembers().forEach(entry -> referenced.add(entry.index())));
        model.findAttribute(Attributes.permittedSubclasses()).ifPresent(attribute ->
                attribute.permittedSubclasses().forEach(entry -> referenced.add(entry.index())));
        for (var method : model.methods()) {
            method.findAttribute(Attributes.exceptions()).ifPresent(attribute ->
                    attribute.exceptions().forEach(entry -> referenced.add(entry.index())));
            method.code().ifPresent(code -> {
                code.exceptionHandlers().forEach(handler ->
                        handler.catchType().ifPresent(entry -> referenced.add(entry.index())));
                for (Object element : code) {
                    int index = operandClassEntry(element);
                    if (index > 0) referenced.add(index);
                }
            });
        }
        return referenced;
    }

    /** The class entry an instruction names, or 0 when it names none or cannot be decoded. */
    private static int operandClassEntry(Object element) {
        try {
            if (element instanceof NewObjectInstruction create) return create.className().index();
            if (element instanceof TypeCheckInstruction check) return check.type().index();
            if (element instanceof NewReferenceArrayInstruction array) return array.componentType().index();
            if (element instanceof NewMultiArrayInstruction array) return array.arrayType().index();
            if (element instanceof ConstantInstruction.LoadConstantInstruction load
                    && load.constantEntry() instanceof ClassEntry entry) {
                return entry.index();
            }
        } catch (RuntimeException undecodable) {
            return 0;
        }
        return 0;
    }

    /** Class entries named by stack-map frames, that is, the declared types of locals and stack values. */
    private static java.util.Set<Integer> stackMapClassEntries(ClassModel model) {
        java.util.Set<Integer> named = new java.util.HashSet<>();
        for (var method : model.methods()) {
            method.code().flatMap(code -> code.findAttribute(Attributes.stackMapTable())).ifPresent(table ->
                    table.entries().forEach(frame -> java.util.stream.Stream.concat(
                                    frame.locals().stream(), frame.stack().stream())
                            .forEach(type -> {
                                if (type instanceof StackMapFrameInfo.ObjectVerificationTypeInfo object) {
                                    named.add(object.className().index());
                                }
                            })));
        }
        return named;
    }

    /** True for this class, a class enclosing it, or a class nested in it. */
    private static boolean ownNest(String self, String other) {
        return other.equals(self) || self.startsWith(other + "$") || other.startsWith(self + "$");
    }

    /** True when a descriptor or signature in the constant pool names the class. */
    private static boolean namedInDescriptor(ClassModel model, String internalName) {
        String plain = "L" + internalName + ";";
        String generic = "L" + internalName + "<";
        for (var entry : model.constantPool()) {
            if (entry instanceof java.lang.classfile.constantpool.Utf8Entry utf8) {
                String value = utf8.stringValue();
                if (value.contains(plain) || value.contains(generic)) return true;
            }
        }
        return false;
    }

    private static List<ParsedCodeAccess> codeAccesses(java.lang.classfile.CodeModel code) {
        List<ParsedCodeAccess> result = new ArrayList<>();
        int bytecodeOffset = 0;
        for (Object element : code) {
            if (!(element instanceof Instruction instruction)) continue;
            if (instruction instanceof FieldInstruction field) {
                result.add(fieldAccess(field, bytecodeOffset));
            } else if (instruction instanceof InvokeInstruction invocation) {
                result.add(methodAccess(invocation, bytecodeOffset));
            }
            bytecodeOffset += instruction.sizeInBytes();
        }
        return result.stream().sorted().toList();
    }

    private static List<ParsedDynamicCallSite> dynamicCallSites(
            java.lang.classfile.CodeModel code) {
        List<ParsedDynamicCallSite> result = new ArrayList<>();
        int bytecodeOffset = 0;
        for (Object element : code) {
            if (!(element instanceof Instruction instruction)) continue;
            if (instruction instanceof InvokeDynamicInstruction dynamic) {
                result.add(new ParsedDynamicCallSite(
                        dynamic.name().stringValue(),
                        dynamic.type().stringValue(),
                        methodHandle(dynamic.bootstrapMethod()),
                        dynamic.bootstrapArgs().stream()
                                .map(JdkClassFileParserBackend::bootstrapArgument)
                                .toList(),
                        bytecodeOffset));
            }
            bytecodeOffset += instruction.sizeInBytes();
        }
        return result.stream().sorted().toList();
    }

    private static List<ParsedExceptionEvidence> exceptionEvidence(
            java.lang.classfile.MethodModel method,
            Optional<java.lang.classfile.CodeModel> code) {
        List<ParsedExceptionEvidence> result = new ArrayList<>();
        method.findAttributes(Attributes.exceptions()).stream()
                .flatMap(attribute -> attribute.exceptions().stream())
                .map(value -> new ParsedExceptionEvidence(
                        ParsedExceptionEvidence.Kind.DECLARED_THROWS,
                        Optional.of(ownerDescriptor(value.asInternalName())),
                        OptionalInt.empty()))
                .forEach(result::add);
        code.ifPresent(value -> {
            CodeAttribute attribute = requireCodeAttribute(value);
            value.exceptionHandlers().stream()
                    .map(handler -> new ParsedExceptionEvidence(
                            handler.catchType().isPresent()
                                    ? ParsedExceptionEvidence.Kind.CAUGHT_HANDLER
                                    : ParsedExceptionEvidence.Kind.CATCH_ALL_HANDLER,
                            handler.catchType().map(type -> ownerDescriptor(type.asInternalName())),
                            OptionalInt.of(attribute.labelToBci(handler.handler()))))
                    .forEach(result::add);
            int bytecodeOffset = 0;
            for (Object element : value) {
                if (!(element instanceof Instruction instruction)) continue;
                if (instruction instanceof ThrowInstruction) {
                    result.add(new ParsedExceptionEvidence(
                            ParsedExceptionEvidence.Kind.THROW_INSTRUCTION,
                            Optional.empty(),
                            OptionalInt.of(bytecodeOffset)));
                }
                bytecodeOffset += instruction.sizeInBytes();
            }
        });
        return result.stream().sorted().toList();
    }

    private static ParsedBootstrapArgument bootstrapArgument(ConstantDesc argument) {
        if (argument instanceof DirectMethodHandleDesc handle) {
            ParsedMethodHandle parsed = methodHandle(handle);
            return new ParsedBootstrapArgument(
                    "METHOD_HANDLE", handle.lookupDescriptor(), Optional.of(parsed));
        }
        if (argument instanceof MethodTypeDesc methodType) {
            return new ParsedBootstrapArgument(
                    "METHOD_TYPE", methodType.descriptorString(), Optional.empty());
        }
        if (argument instanceof ClassDesc classDesc) {
            return new ParsedBootstrapArgument(
                    "CLASS", classDesc.descriptorString(), Optional.empty());
        }
        if (argument instanceof String value) {
            return new ParsedBootstrapArgument("STRING", value, Optional.empty());
        }
        if (argument instanceof Float value) {
            return new ParsedBootstrapArgument(
                    "FLOAT_RAW_BITS",
                    Integer.toUnsignedString(Float.floatToRawIntBits(value)),
                    Optional.empty());
        }
        if (argument instanceof Double value) {
            return new ParsedBootstrapArgument(
                    "DOUBLE_RAW_BITS",
                    Long.toUnsignedString(Double.doubleToRawLongBits(value)),
                    Optional.empty());
        }
        return new ParsedBootstrapArgument(
                argument.getClass().getName(), String.valueOf(argument), Optional.empty());
    }

    private static ParsedMethodHandle methodHandle(DirectMethodHandleDesc handle) {
        return new ParsedMethodHandle(
                handle.kind().name(),
                handle.refKind(),
                handle.owner().descriptorString(),
                handle.methodName(),
                handle.lookupDescriptor(),
                handle.isOwnerInterface());
    }

    private static ParsedCodeAccess fieldAccess(FieldInstruction field, int offset) {
        ParsedCodeAccess.Kind kind = switch (field.opcode()) {
            case GETFIELD, GETSTATIC -> ParsedCodeAccess.Kind.FIELD_READ;
            case PUTFIELD, PUTSTATIC -> ParsedCodeAccess.Kind.FIELD_WRITE;
            default -> throw new IllegalArgumentException("Unexpected field opcode: " + field.opcode());
        };
        return new ParsedCodeAccess(
                kind,
                ParsedCodeAccess.Opcode.valueOf(field.opcode().name()),
                ownerDescriptor(field.owner().asInternalName()),
                field.name().stringValue(),
                field.type().stringValue(),
                false,
                offset);
    }

    private static ParsedCodeAccess methodAccess(InvokeInstruction invocation, int offset) {
        Opcode opcode = invocation.opcode();
        ParsedCodeAccess.Kind kind = invocation.name().stringValue().equals("<init>")
                ? ParsedCodeAccess.Kind.CONSTRUCTOR_CALL
                : ParsedCodeAccess.Kind.METHOD_CALL;
        return new ParsedCodeAccess(
                kind,
                ParsedCodeAccess.Opcode.valueOf(opcode.name()),
                ownerDescriptor(invocation.owner().asInternalName()),
                invocation.name().stringValue(),
                invocation.type().stringValue(),
                invocation.isInterface(),
                offset);
    }

    private static String ownerDescriptor(String internalName) {
        return internalName.startsWith("[") ? internalName : "L" + internalName + ";";
    }

    private static void addDeclarationAnnotations(
            AttributedElement element,
            ParsedAnnotationOccurrence.Container container,
            String ownerName,
            String ownerDescriptor,
            List<ParsedAnnotationOccurrence> output) {
        element.findAttributes(Attributes.runtimeVisibleAnnotations()).stream()
                .flatMap(attribute -> attribute.annotations().stream())
                .map(annotation -> declarationOccurrence(
                        ParsedAnnotationOccurrence.Visibility.RUNTIME_VISIBLE,
                        container,
                        ownerName,
                        ownerDescriptor,
                        annotation))
                .forEach(output::add);
        element.findAttributes(Attributes.runtimeInvisibleAnnotations()).stream()
                .flatMap(attribute -> attribute.annotations().stream())
                .map(annotation -> declarationOccurrence(
                        ParsedAnnotationOccurrence.Visibility.RUNTIME_INVISIBLE,
                        container,
                        ownerName,
                        ownerDescriptor,
                        annotation))
                .forEach(output::add);
    }

    private static ParsedAnnotationOccurrence declarationOccurrence(
            ParsedAnnotationOccurrence.Visibility visibility,
            ParsedAnnotationOccurrence.Container container,
            String ownerName,
            String ownerDescriptor,
            Annotation annotation) {
        return new ParsedAnnotationOccurrence(
                visibility,
                container,
                ownerName,
                ownerDescriptor,
                ParsedAnnotationOccurrence.Site.DECLARATION,
                OptionalInt.empty(),
                Optional.empty(),
                annotation(annotation));
    }

    private static void addParameterAnnotations(
            AttributedElement method,
            String ownerName,
            String ownerDescriptor,
            List<ParsedAnnotationOccurrence> output) {
        method.findAttributes(Attributes.runtimeVisibleParameterAnnotations()).forEach(attribute ->
                addParameterAnnotations(
                        attribute.parameterAnnotations(),
                        ParsedAnnotationOccurrence.Visibility.RUNTIME_VISIBLE,
                        ownerName,
                        ownerDescriptor,
                        output));
        method.findAttributes(Attributes.runtimeInvisibleParameterAnnotations()).forEach(attribute ->
                addParameterAnnotations(
                        attribute.parameterAnnotations(),
                        ParsedAnnotationOccurrence.Visibility.RUNTIME_INVISIBLE,
                        ownerName,
                        ownerDescriptor,
                        output));
    }

    private static void addParameterAnnotations(
            List<List<Annotation>> parameterAnnotations,
            ParsedAnnotationOccurrence.Visibility visibility,
            String ownerName,
            String ownerDescriptor,
            List<ParsedAnnotationOccurrence> output) {
        for (int index = 0; index < parameterAnnotations.size(); index++) {
            int parameterIndex = index;
            parameterAnnotations.get(index).stream()
                    .map(annotation -> new ParsedAnnotationOccurrence(
                            visibility,
                            ParsedAnnotationOccurrence.Container.METHOD,
                            ownerName,
                            ownerDescriptor,
                            ParsedAnnotationOccurrence.Site.PARAMETER,
                            OptionalInt.of(parameterIndex),
                            Optional.empty(),
                            annotation(annotation)))
                    .forEach(output::add);
        }
    }

    private static void addTypeAnnotations(
            AttributedElement element,
            ParsedAnnotationOccurrence.Container container,
            String ownerName,
            String ownerDescriptor,
            CodeAttribute code,
            List<ParsedAnnotationOccurrence> output) {
        element.findAttributes(Attributes.runtimeVisibleTypeAnnotations()).stream()
                .flatMap(attribute -> attribute.annotations().stream())
                .map(annotation -> typeOccurrence(
                        ParsedAnnotationOccurrence.Visibility.RUNTIME_VISIBLE,
                        container,
                        ownerName,
                        ownerDescriptor,
                        code,
                        annotation))
                .forEach(output::add);
        element.findAttributes(Attributes.runtimeInvisibleTypeAnnotations()).stream()
                .flatMap(attribute -> attribute.annotations().stream())
                .map(annotation -> typeOccurrence(
                        ParsedAnnotationOccurrence.Visibility.RUNTIME_INVISIBLE,
                        container,
                        ownerName,
                        ownerDescriptor,
                        code,
                        annotation))
                .forEach(output::add);
    }

    private static ParsedAnnotationOccurrence typeOccurrence(
            ParsedAnnotationOccurrence.Visibility visibility,
            ParsedAnnotationOccurrence.Container container,
            String ownerName,
            String ownerDescriptor,
            CodeAttribute code,
            TypeAnnotation annotation) {
        return new ParsedAnnotationOccurrence(
                visibility,
                container,
                ownerName,
                ownerDescriptor,
                ParsedAnnotationOccurrence.Site.TYPE_USE,
                OptionalInt.empty(),
                Optional.of(typeUseTarget(annotation, code)),
                annotation(annotation.annotation()));
    }

    private static ParsedAnnotationOccurrence.TypeUseTarget typeUseTarget(
            TypeAnnotation annotation, CodeAttribute code) {
        TypeAnnotation.TargetInfo target = annotation.targetInfo();
        String info;
        if (target instanceof TypeAnnotation.TypeParameterTarget value) {
            info = "typeParameter=" + value.typeParameterIndex();
        } else if (target instanceof TypeAnnotation.SupertypeTarget value) {
            info = "supertype=" + value.supertypeIndex();
        } else if (target instanceof TypeAnnotation.TypeParameterBoundTarget value) {
            info = "typeParameter=" + value.typeParameterIndex() + ",bound=" + value.boundIndex();
        } else if (target instanceof TypeAnnotation.FormalParameterTarget value) {
            info = "parameter=" + value.formalParameterIndex();
        } else if (target instanceof TypeAnnotation.ThrowsTarget value) {
            info = "throws=" + value.throwsTargetIndex();
        } else if (target instanceof TypeAnnotation.LocalVarTarget value) {
            CodeAttribute requiredCode = requireCodeAttribute(code);
            info = value.table().stream()
                    .map(entry -> requiredCode.labelToBci(entry.startLabel()) + "-"
                            + requiredCode.labelToBci(entry.endLabel()) + "@" + entry.index())
                    .sorted()
                    .reduce((left, right) -> left + "," + right)
                    .orElse("");
        } else if (target instanceof TypeAnnotation.CatchTarget value) {
            info = "exception=" + value.exceptionTableIndex();
        } else if (target instanceof TypeAnnotation.TypeArgumentTarget value) {
            info = "offset=" + requireCodeAttribute(code).labelToBci(value.target())
                    + ",argument=" + value.typeArgumentIndex();
        } else if (target instanceof TypeAnnotation.OffsetTarget value) {
            info = "offset=" + requireCodeAttribute(code).labelToBci(value.target());
        } else {
            info = "";
        }
        List<String> path = annotation.targetPath().stream()
                .map(component -> component.typePathKind().name() + ":" + component.typeArgumentIndex())
                .toList();
        return new ParsedAnnotationOccurrence.TypeUseTarget(
                target.targetType().name(), info, path);
    }

    private static CodeAttribute requireCodeAttribute(Object code) {
        if (code instanceof CodeAttribute attribute) return attribute;
        throw new IllegalArgumentException("Code type annotation requires a concrete Code attribute");
    }

    private static ParsedAnnotation annotation(Annotation annotation) {
        return new ParsedAnnotation(
                annotation.className().stringValue(),
                annotation.elements().stream()
                        .map(element -> new ParsedAnnotationElement(
                                element.name().stringValue(), annotationValue(element.value())))
                        .toList());
    }

    private static ParsedAnnotationValue annotationValue(AnnotationValue value) {
        if (value instanceof AnnotationValue.OfBoolean scalar) {
            return scalar(ParsedAnnotationValue.ScalarKind.BOOLEAN, Boolean.toString(scalar.booleanValue()));
        }
        if (value instanceof AnnotationValue.OfByte scalar) {
            return scalar(ParsedAnnotationValue.ScalarKind.BYTE, Byte.toString(scalar.byteValue()));
        }
        if (value instanceof AnnotationValue.OfChar scalar) {
            return scalar(ParsedAnnotationValue.ScalarKind.CHAR, Integer.toString(scalar.charValue()));
        }
        if (value instanceof AnnotationValue.OfShort scalar) {
            return scalar(ParsedAnnotationValue.ScalarKind.SHORT, Short.toString(scalar.shortValue()));
        }
        if (value instanceof AnnotationValue.OfInt scalar) {
            return scalar(ParsedAnnotationValue.ScalarKind.INT, Integer.toString(scalar.intValue()));
        }
        if (value instanceof AnnotationValue.OfLong scalar) {
            return scalar(ParsedAnnotationValue.ScalarKind.LONG, Long.toString(scalar.longValue()));
        }
        if (value instanceof AnnotationValue.OfFloat scalar) {
            return scalar(
                    ParsedAnnotationValue.ScalarKind.FLOAT_RAW_BITS,
                    Integer.toUnsignedString(Float.floatToRawIntBits(scalar.floatValue())));
        }
        if (value instanceof AnnotationValue.OfDouble scalar) {
            return scalar(
                    ParsedAnnotationValue.ScalarKind.DOUBLE_RAW_BITS,
                    Long.toUnsignedString(Double.doubleToRawLongBits(scalar.doubleValue())));
        }
        if (value instanceof AnnotationValue.OfString scalar) {
            return scalar(ParsedAnnotationValue.ScalarKind.STRING, scalar.stringValue());
        }
        if (value instanceof AnnotationValue.OfEnum enumValue) {
            return new ParsedAnnotationValue.EnumValue(
                    enumValue.className().stringValue(), enumValue.constantName().stringValue());
        }
        if (value instanceof AnnotationValue.OfClass classValue) {
            return new ParsedAnnotationValue.ClassValue(classValue.className().stringValue());
        }
        if (value instanceof AnnotationValue.OfAnnotation nested) {
            return new ParsedAnnotationValue.NestedAnnotationValue(annotation(nested.annotation()));
        }
        if (value instanceof AnnotationValue.OfArray array) {
            return new ParsedAnnotationValue.ArrayValue(
                    array.values().stream().map(JdkClassFileParserBackend::annotationValue).toList());
        }
        throw new IllegalArgumentException("Unsupported annotation value tag: " + value.tag());
    }

    private static ParsedAnnotationValue scalar(
            ParsedAnnotationValue.ScalarKind kind, String value) {
        return new ParsedAnnotationValue.ScalarValue(kind, value);
    }

    private static void traverse(CompoundElement<?> compound) {
        for (Object candidate : compound) {
            ClassFileElement element = (ClassFileElement) candidate;
            touchAttributes(element);
            if (element instanceof Attribute<?> attribute) {
                attribute.attributeName().stringValue();
            }
            if (element instanceof CompoundElement<?> nested) {
                traverse(nested);
            }
        }
    }

    private static void touchAttributes(ClassFileElement element) {
        if (element instanceof AttributedElement attributed) {
            for (Attribute<?> attribute : attributed.attributes()) {
                attribute.attributeName().stringValue();
            }
        }
    }
}
