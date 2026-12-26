package dev.archunitjava.importer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Bounded relevant constant-pool evidence for one class file. Above {@link #MAXIMUM_CONSTANTS}
 * values, the first load site of every type a class names (per evidence kind) is kept first, then
 * the other constants, then further load sites of the same type, so a type used on many lines
 * cannot crowd out the others.
 */
public record ParsedConstantPoolEvidence(
        List<ParsedConstantEvidence> constants, int originalEvidenceCount, boolean truncated) {
    public static final int MAXIMUM_CONSTANTS = 4096;

    public ParsedConstantPoolEvidence {
        Objects.requireNonNull(constants, "constants");
        constants = bounded(constants.stream()
                .map(value -> Objects.requireNonNull(value, "constant"))
                .toList());
        if (originalEvidenceCount < constants.size()) {
            throw new IllegalArgumentException("Original evidence count is too small");
        }
        if (truncated != (originalEvidenceCount > constants.size())) {
            throw new IllegalArgumentException("Constant-pool truncation flag is inconsistent");
        }
    }

    public static ParsedConstantPoolEvidence empty() {
        return new ParsedConstantPoolEvidence(List.of(), 0, false);
    }

    /**
     * At most {@link #MAXIMUM_CONSTANTS} values in natural order, chosen in three tiers: the first
     * value of each type a kind of evidence names (same kind and descriptor), the constants that
     * name no type through an instruction or class entry, and then further load sites.
     */
    static List<ParsedConstantEvidence> bounded(List<ParsedConstantEvidence> values) {
        List<ParsedConstantEvidence> sorted = values.stream().sorted().toList();
        if (sorted.size() <= MAXIMUM_CONSTANTS) return sorted;
        Set<String> named = new HashSet<>();
        List<ParsedConstantEvidence> types = new ArrayList<>();
        List<ParsedConstantEvidence> others = new ArrayList<>();
        List<ParsedConstantEvidence> further = new ArrayList<>();
        for (ParsedConstantEvidence value : sorted) {
            if (!namesType(value.kind())) {
                others.add(value);
            } else if (named.add(value.kind() + "\0" + value.descriptor())) {
                types.add(value);
            } else {
                further.add(value);
            }
        }
        List<ParsedConstantEvidence> kept = new ArrayList<>(MAXIMUM_CONSTANTS);
        for (List<ParsedConstantEvidence> tier : List.of(types, others, further)) {
            kept.addAll(tier.subList(0, Math.min(tier.size(), MAXIMUM_CONSTANTS - kept.size())));
        }
        return kept.stream().sorted().toList();
    }

    /** Kinds whose evidence is one class entry, and so one dependency edge per distinct type. */
    static boolean namesType(ParsedConstantEvidence.Kind kind) {
        return kind.hasLoadSite() || kind == ParsedConstantEvidence.Kind.CLASS_REFERENCE;
    }
}
