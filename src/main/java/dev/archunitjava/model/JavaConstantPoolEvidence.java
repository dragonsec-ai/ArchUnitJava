package dev.archunitjava.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Bounded typed constant-pool evidence for one imported type. Above {@link #MAXIMUM_CONSTANTS}
 * values, the first load site of every type the class names (per evidence kind) is kept first,
 * then the other constants, then further load sites of the same type, so a type used on many lines
 * cannot crowd out the others.
 */
public record JavaConstantPoolEvidence(
        List<JavaConstantEvidence> constants, int originalEvidenceCount, boolean truncated) {
    public static final int MAXIMUM_CONSTANTS = 4096;

    public JavaConstantPoolEvidence {
        Objects.requireNonNull(constants, "constants");
        constants = bounded(constants.stream()
                .map(value -> Objects.requireNonNull(value, "constant"))
                .sorted()
                .toList());
        if (originalEvidenceCount < constants.size()) {
            throw new IllegalArgumentException("Original evidence count is too small");
        }
        if (truncated != (originalEvidenceCount > constants.size())) {
            throw new IllegalArgumentException("Constant-pool truncation flag is inconsistent");
        }
    }

    /**
     * The first value of each type a kind of evidence names (same kind and descriptor), then the
     * constants that name no type through an instruction or class entry, then further load sites.
     */
    private static List<JavaConstantEvidence> bounded(List<JavaConstantEvidence> sorted) {
        if (sorted.size() <= MAXIMUM_CONSTANTS) return sorted;
        Set<String> named = new HashSet<>();
        List<JavaConstantEvidence> types = new ArrayList<>();
        List<JavaConstantEvidence> others = new ArrayList<>();
        List<JavaConstantEvidence> further = new ArrayList<>();
        for (JavaConstantEvidence value : sorted) {
            boolean namesType = value.kind().hasLoadSite()
                    || value.kind() == JavaConstantEvidenceKind.CLASS_REFERENCE;
            if (!namesType) {
                others.add(value);
            } else if (named.add(value.kind() + "\0" + value.descriptor())) {
                types.add(value);
            } else {
                further.add(value);
            }
        }
        List<JavaConstantEvidence> kept = new ArrayList<>(MAXIMUM_CONSTANTS);
        for (List<JavaConstantEvidence> tier : List.of(types, others, further)) {
            kept.addAll(tier.subList(0, Math.min(tier.size(), MAXIMUM_CONSTANTS - kept.size())));
        }
        return kept.stream().sorted().toList();
    }
}
