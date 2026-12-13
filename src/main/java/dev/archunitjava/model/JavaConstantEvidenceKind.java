package dev.archunitjava.model;

public enum JavaConstantEvidenceKind {
    CLASS_LITERAL,
    METHOD_TYPE,
    METHOD_HANDLE,
    DYNAMIC_CONSTANT,
    /** The type operand of an {@code instanceof} instruction, with its load site. */
    INSTANCEOF,
    /** The type operand of a {@code checkcast} instruction, with its load site. */
    CHECKCAST,
    /** The type of an {@code anewarray} or {@code multianewarray} instruction, with its load site. */
    ARRAY_CREATION,
    /** A class entry nothing else in the class file refers to, such as an inlined constant's owner. */
    CLASS_REFERENCE;

    /** Whether evidence of this kind is tied to one instruction in one member. */
    boolean hasLoadSite() {
        return this == CLASS_LITERAL || this == INSTANCEOF || this == CHECKCAST || this == ARRAY_CREATION;
    }
}
