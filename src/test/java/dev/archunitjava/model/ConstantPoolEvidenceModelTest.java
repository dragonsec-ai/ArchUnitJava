package dev.archunitjava.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.archunitjava.importer.ClassFileInput;
import dev.archunitjava.importer.ClassFileInputEnumerator;
import dev.archunitjava.importer.ClassFileReader;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DynamicConstantDesc;
import java.lang.constant.MethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConstantPoolEvidenceModelTest {
    private static final ClassDesc VOID = ClassDesc.ofDescriptor("V");
    private static final ClassDesc STRING = ClassDesc.of("java.lang.String");
    private static final ClassDesc INTEGER = ClassDesc.of("java.lang.Integer");
    private static final ClassDesc TARGET = ClassDesc.of("target.Actions");

    @TempDir Path temporaryDirectory;

    @Test
    void classLiteralsHaveTypedTargetsAndExactLoadSites() throws IOException {
        JavaConstantEvidence literal = importType(constantClass()).constantPoolEvidence().constants().stream()
                .filter(value -> value.kind() == JavaConstantEvidenceKind.CLASS_LITERAL)
                .filter(value -> value.descriptor().equals("Ltarget/Literal;"))
                .findFirst().orElseThrow();

        assertEquals(List.of("target.Literal"), literal.referencedTypes().stream()
                .map(type -> ((JvmReferenceType) type).binaryName())
                .toList());
        assertEquals("run", literal.loadSite().orElseThrow().owner().name());
        assertEquals(40, literal.loadSite().orElseThrow().location()
                .lineNumber().orElseThrow());
    }

    @Test
    void typeInstructionsHaveLoadSitesAndUnusedClassEntriesAreTypeLevelReferences() throws IOException {
        byte[] bytes = ClassFile.of().build(ClassDesc.of("sample.Constants"), builder -> {
            // javac keeps an otherwise unused class entry for each class whose constants it inlined
            builder.constantPool().classEntry(ClassDesc.of("target.Inlined"));
            builder.constantPool().classEntry(builder.constantPool().utf8Entry("bad;name"));
            builder.withMethodBody("run", MethodTypeDesc.of(VOID), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                    code -> code.lineNumber(41)
                            .aconst_null().instanceOf(ClassDesc.of("target.Checked")).pop()
                            .aconst_null().checkcast(ClassDesc.of("target.Cast")).pop()
                            .iconst_1().anewarray(ClassDesc.of("target.Element")).pop()
                            .iconst_1().iconst_1().multianewarray(ClassDesc.of("target.Grid").arrayType(2), 2).pop()
                            .return_());
        });
        JavaType type = importType(bytes);

        List<String> evidence = type.constantPoolEvidence().constants().stream()
                .filter(value -> value.kind() != JavaConstantEvidenceKind.METHOD_TYPE)
                .map(value -> value.kind() + " " + value.referencedTypes().stream()
                        .map(referenced -> referenced instanceof JvmArrayType array
                                ? ((JvmReferenceType) array.elementType()).binaryName() + "[]"
                                : ((JvmReferenceType) referenced).binaryName())
                        .toList()
                        + value.loadSite().map(site -> " in " + site.owner().name() + ":"
                                + site.location().lineNumber().orElseThrow()).orElse(""))
                .sorted().toList();
        assertEquals(List.of(
                "ARRAY_CREATION [target.Element] in run:41",
                "ARRAY_CREATION [target.Grid[]] in run:41",
                "CHECKCAST [target.Cast] in run:41",
                "CLASS_REFERENCE [target.Inlined]",
                "INSTANCEOF [target.Checked] in run:41"), evidence);
    }

    @Test
    void methodTypesAndHandlesPreserveTypedSignaturesAndReferenceKinds() throws IOException {
        JavaConstantPoolEvidence pool = importType(constantClass()).constantPoolEvidence();
        JavaConstantEvidence methodType = pool.constants().stream()
                .filter(value -> value.kind() == JavaConstantEvidenceKind.METHOD_TYPE)
                .filter(value -> value.descriptor()
                        .equals("(Ljava/lang/String;)Ljava/lang/Integer;"))
                .findFirst().orElseThrow();
        assertEquals(List.of("java.lang.Integer", "java.lang.String"), methodType.referencedTypes().stream()
                .map(type -> ((JvmReferenceType) type).binaryName())
                .sorted()
                .toList());

        JavaMethodHandle handle = pool.constants().stream()
                .filter(value -> value.kind() == JavaConstantEvidenceKind.METHOD_HANDLE)
                .map(value -> value.methodHandle().orElseThrow())
                .filter(value -> value.name().equals("apply"))
                .findFirst().orElseThrow();
        assertEquals(JavaMethodHandleKind.STATIC, handle.kind());
        assertEquals(6, handle.referenceKind());
        assertEquals("target.Actions", ((JvmReferenceType) handle.ownerType()).binaryName());
        assertEquals("(Ljava/lang/String;)Ljava/lang/String;", handle.lookupDescriptor());
    }

    @Test
    void dynamicConstantsRetainBootstrapProvenanceWithoutResolution() throws IOException {
        JavaDynamicConstant dynamic = importType(constantClass()).constantPoolEvidence().constants().stream()
                .filter(value -> value.kind() == JavaConstantEvidenceKind.DYNAMIC_CONSTANT)
                .map(value -> value.dynamicConstant().orElseThrow())
                .filter(value -> value.name().equals("VALUE"))
                .findFirst().orElseThrow();

        assertEquals("java.lang.String", ((JvmReferenceType) dynamic.constantType()).binaryName());
        assertEquals("java.lang.invoke.ConstantBootstraps",
                ((JvmReferenceType) dynamic.bootstrapMethod().ownerType()).binaryName());
        assertEquals("nullConstant", dynamic.bootstrapMethod().name());
        assertTrue(dynamic.bootstrapArguments().isEmpty());
    }

    @Test
    void retainedConstantEvidenceHasAHardDeterministicLimit() {
        List<JavaConstantEvidence> evidence = new ArrayList<>();
        for (int index = 1; index <= 4200; index++) {
            evidence.add(new JavaConstantEvidence(
                    JavaConstantEvidenceKind.METHOD_TYPE,
                    index,
                    "()V",
                    List.of(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty()));
        }
        JavaConstantPoolEvidence pool = new JavaConstantPoolEvidence(evidence, 4200, true);

        assertEquals(JavaConstantPoolEvidence.MAXIMUM_CONSTANTS, pool.constants().size());
        assertEquals(1, pool.constants().getFirst().constantPoolIndex());
        assertEquals(JavaConstantPoolEvidence.MAXIMUM_CONSTANTS,
                pool.constants().getLast().constantPoolIndex());
        assertTrue(pool.truncated());
        org.junit.jupiter.api.Assertions.assertThrows(
                UnsupportedOperationException.class, () -> pool.constants().clear());
    }

    @Test
    void aTypeUsedOnManyLinesCannotCrowdOutTheOtherTypes() throws IOException {
        byte[] bytes = ClassFile.of().build(ClassDesc.of("sample.Constants"), builder -> {
            builder.withMethodBody("run", MethodTypeDesc.of(VOID), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                    code -> {
                        for (int line = 1; line <= 4100; line++) {
                            code.lineNumber(line).aconst_null().checkcast(ClassDesc.of("target.Crowd")).pop();
                        }
                        code.lineNumber(5000).aconst_null().checkcast(ClassDesc.of("target.Cast")).pop()
                                .aconst_null().instanceOf(ClassDesc.of("target.Checked")).pop()
                                .ldc(ClassDesc.of("target.Literal")).pop()
                                .return_();
                    });
            // created last, so its constant-pool index sorts after every other entry
            builder.constantPool().classEntry(ClassDesc.of("target.Inlined"));
        });
        JavaConstantPoolEvidence pool = importType(bytes).constantPoolEvidence();

        assertTrue(pool.truncated());
        assertEquals(4104, pool.originalEvidenceCount());
        assertEquals(JavaConstantPoolEvidence.MAXIMUM_CONSTANTS, pool.constants().size());
        assertEquals(List.of(
                        "CHECKCAST target.Cast",
                        "CHECKCAST target.Crowd",
                        "CLASS_LITERAL target.Literal",
                        "CLASS_REFERENCE target.Inlined",
                        "INSTANCEOF target.Checked"),
                pool.constants().stream()
                        .map(value -> value.kind() + " "
                                + ((JvmReferenceType) value.referencedTypes().getFirst()).binaryName())
                        .distinct().sorted().toList());
    }

    @Test
    void identicalLoadSitesOnOneLineAreRecordedOnce() throws IOException {
        byte[] bytes = ClassFile.of().build(ClassDesc.of("sample.Constants"), builder -> builder
                .withMethodBody("run", MethodTypeDesc.of(VOID), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.lineNumber(5)
                                .aconst_null().checkcast(ClassDesc.of("target.Cast")).pop()
                                .aconst_null().checkcast(ClassDesc.of("target.Cast")).pop()
                                .ldc(ClassDesc.of("target.Literal")).pop()
                                .ldc(ClassDesc.of("target.Literal")).pop()
                                .lineNumber(6)
                                .aconst_null().checkcast(ClassDesc.of("target.Cast")).pop()
                                .return_()));

        assertEquals(List.of("CHECKCAST target.Cast:5", "CHECKCAST target.Cast:6", "CLASS_LITERAL target.Literal:5"),
                importType(bytes).constantPoolEvidence().constants().stream()
                        .map(value -> value.kind() + " "
                                + ((JvmReferenceType) value.referencedTypes().getFirst()).binaryName() + ":"
                                + value.loadSite().orElseThrow().location().lineNumber().orElseThrow())
                        .sorted().toList());
    }

    @Test
    void evidenceThatCannotBeDecodedIsSkippedAndTheClassIsKept() throws IOException {
        // Each class file holds something the parser cannot decode, next to c(), which casts to z.Z
        // on line 10. Such classes were always imported; the new evidence must not reject them.
        java.util.SortedMap<String, byte[]> cases = new java.util.TreeMap<>();
        cases.put("stack map chops a missing local", crafted(50, raw -> raw.method(0x09, "m", "()V",
                raw.code(0, 0, new byte[] {(byte) 0xb1}, raw.attribute("StackMapTable",
                        new byte[] {0, 1, (byte) 250, 0, 0})))));
        cases.put("stack map has an unknown tag", crafted(50, raw -> raw.method(0x09, "m", "()V",
                raw.code(1, 0, new byte[] {(byte) 0xb1}, raw.attribute("StackMapTable",
                        new byte[] {0, 1, 64, 9})))));
        cases.put("stack map names a Utf8 entry", crafted(50, raw -> {
            int utf8 = raw.utf8("z/Z");
            return raw.method(0x09, "m", "()V", raw.code(1, 0, new byte[] {(byte) 0xb1},
                    raw.attribute("StackMapTable", new byte[] {0, 1, 64, 7, (byte) (utf8 >> 8), (byte) utf8})));
        }));
        cases.put("cast to an illegal class name", crafted(52, raw -> castTo(raw, raw.classEntry("a.b"))));
        cases.put("cast to a Utf8 entry", crafted(52, raw -> castTo(raw, raw.utf8("z/Z"))));
        cases.put("unused class entry and an undecodable stack map", crafted(50, raw -> {
            raw.classEntry("q/Inlined");
            return raw.method(0x09, "m", "()V", raw.code(1, 0, new byte[] {(byte) 0xb1},
                    raw.attribute("StackMapTable", new byte[] {0, 1, 64, 9})));
        }));

        for (var entry : cases.entrySet()) {
            Path directory = Files.createDirectories(temporaryDirectory.resolve("case" + cases.headMap(entry.getKey()).size()));
            Path file = Files.createDirectories(directory.resolve("m")).resolve("A.class");
            Files.write(file, entry.getValue());
            var resource = new ClassFileInputEnumerator()
                    .enumerate(List.of(ClassFileInput.directory(directory)))
                    .resources().getFirst();
            var read = new ClassFileReader().read(resource);
            assertEquals(List.of(), read.diagnostics(), entry.getKey());
            JavaType type = new TypeModelBuilder().build(read).types().getFirst();
            assertEquals("m.A", type.binaryName(), entry.getKey());
            assertEquals(List.of("CHECKCAST z.Z in c:10"), type.constantPoolEvidence().constants().stream()
                    .map(value -> value.kind() + " "
                            + ((JvmReferenceType) value.referencedTypes().getFirst()).binaryName()
                            + " in " + value.loadSite().orElseThrow().owner().name() + ":"
                            + value.loadSite().orElseThrow().location().lineNumber().orElseThrow())
                    .toList(), entry.getKey());
        }
    }

    /** {@code static Object d(Object o)} casting to the given constant-pool entry on line 20. */
    private static byte[] castTo(RawClass raw, int entry) {
        return raw.method(0x09, "d", "(Ljava/lang/Object;)Ljava/lang/Object;", raw.code(1, 1,
                new byte[] {0x2a, (byte) 0xc0, (byte) (entry >> 8), (byte) entry, (byte) 0xb0},
                raw.lines(20)));
    }

    /** Class m.A with the given extra method and c(), which casts to z.Z on line 10. */
    private static byte[] crafted(int major, java.util.function.Function<RawClass, byte[]> extra) {
        RawClass raw = new RawClass();
        int self = raw.classEntry("m/A");
        int superclass = raw.classEntry("java/lang/Object");
        int target = raw.classEntry("z/Z");
        byte[] cast = raw.method(0x09, "c", "(Ljava/lang/Object;)Ljava/lang/Object;", raw.code(1, 1,
                new byte[] {0x2a, (byte) 0xc0, (byte) (target >> 8), (byte) target, (byte) 0xb0},
                raw.lines(10)));
        byte[] method = extra.apply(raw);
        byte[] source = raw.attribute("SourceFile", raw.u2(raw.utf8("A.java")));
        return raw.build(major, self, superclass, List.of(cast, method), source);
    }

    /** Writes a class file byte by byte, so it can hold what the ClassFile API refuses to write. */
    private static final class RawClass {
        private final java.io.ByteArrayOutputStream pool = new java.io.ByteArrayOutputStream();
        private int entries;

        int utf8(String value) {
            byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            pool.write(1);
            pool.writeBytes(u2(bytes.length));
            pool.writeBytes(bytes);
            return ++entries;
        }

        int classEntry(String internalName) {
            int name = utf8(internalName);
            pool.write(7);
            pool.writeBytes(u2(name));
            return ++entries;
        }

        byte[] attribute(String name, byte[] payload) {
            return concat(u2(utf8(name)), u4(payload.length), payload);
        }

        byte[] code(int maxStack, int maxLocals, byte[] code, byte[]... attributes) {
            return attribute("Code", concat(u2(maxStack), u2(maxLocals), u4(code.length), code, u2(0),
                    u2(attributes.length), concat(attributes)));
        }

        byte[] lines(int line) {
            return attribute("LineNumberTable", concat(u2(1), u2(0), u2(line)));
        }

        byte[] method(int flags, String name, String descriptor, byte[]... attributes) {
            return concat(u2(flags), u2(utf8(name)), u2(utf8(descriptor)), u2(attributes.length),
                    concat(attributes));
        }

        byte[] build(int major, int self, int superclass, List<byte[]> methods, byte[]... attributes) {
            return concat(u4(0xCAFEBABE), u2(0), u2(major), u2(entries + 1), pool.toByteArray(),
                    u2(0x21), u2(self), u2(superclass), u2(0), u2(0),
                    u2(methods.size()), concat(methods.toArray(byte[][]::new)),
                    u2(attributes.length), concat(attributes));
        }

        byte[] u2(int value) {
            return new byte[] {(byte) (value >> 8), (byte) value};
        }

        private static byte[] u4(int value) {
            return new byte[] {(byte) (value >> 24), (byte) (value >> 16), (byte) (value >> 8), (byte) value};
        }

        private static byte[] concat(byte[]... parts) {
            var out = new java.io.ByteArrayOutputStream();
            for (byte[] part : parts) out.writeBytes(part);
            return out.toByteArray();
        }
    }

    private byte[] constantClass() {
        MethodTypeDesc methodType = MethodTypeDesc.of(INTEGER, STRING);
        DirectMethodHandleDesc handle = MethodHandleDesc.ofMethod(
                DirectMethodHandleDesc.Kind.STATIC,
                TARGET,
                "apply",
                MethodTypeDesc.of(STRING, STRING));
        DynamicConstantDesc<?> dynamic = DynamicConstantDesc.ofNamed(
                ConstantDescs.BSM_NULL_CONSTANT, "VALUE", STRING);
        return ClassFile.of().build(ClassDesc.of("sample.Constants"), builder -> builder
                .withMethodBody(
                        "run",
                        MethodTypeDesc.of(VOID),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.lineNumber(40)
                                .ldc(ClassDesc.of("target.Literal")).pop()
                                .ldc(methodType).pop()
                                .ldc(handle).pop()
                                .ldc(dynamic).pop()
                                .return_()));
    }

    private JavaType importType(byte[] bytes) throws IOException {
        Path file = temporaryDirectory.resolve("sample/Constants.class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
        var resource = new ClassFileInputEnumerator()
                .enumerate(List.of(ClassFileInput.directory(temporaryDirectory)))
                .resources().getFirst();
        return new TypeModelBuilder().build(new ClassFileReader().read(resource))
                .types().getFirst();
    }
}
