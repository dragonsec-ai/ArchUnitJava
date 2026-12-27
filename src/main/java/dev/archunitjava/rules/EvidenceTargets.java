package dev.archunitjava.rules;

import dev.archunitjava.graph.DependencyEdge;
import dev.archunitjava.graph.DependencyEvidence;
import dev.archunitjava.graph.TypeId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The type each reference behind an aggregated dependency (between packages, layers, slices, or
 * diagram components) refers to, so a report can show every reference line with its own target.
 * It is derived from the evidence, so baselines leave it out of a violation's identity.
 */
final class EvidenceTargets {
    /**
     * Violation attribute with one entry per piece of evidence, in the violation's evidence order.
     * An entry lists the reference's targets as {@code type:<binary name>:<KIND>}, joined by
     * {@code ;} (which no binary name contains), or is empty when no target is known.
     */
    static final String ATTRIBUTE = "evidenceTargets";

    private EvidenceTargets() {}

    /** A map that keys evidence the way a violation orders and deduplicates it. */
    static Map<DependencyEvidence, Set<String>> create() {
        return new TreeMap<>();
    }

    /** Records the target and kind of every piece of the edge's evidence. */
    static void record(Map<DependencyEvidence, Set<String>> targets, DependencyEdge edge, TypeId target) {
        String value = target.stableKey() + ":" + edge.kind().name();
        edge.evidence().forEach(evidence -> targets.computeIfAbsent(evidence, ignored -> new TreeSet<>()).add(value));
    }

    /** An immutable copy that keeps the evidence order. */
    static Map<DependencyEvidence, Set<String>> freeze(Map<DependencyEvidence, Set<String>> targets) {
        TreeMap<DependencyEvidence, Set<String>> copy = new TreeMap<>();
        targets.forEach((evidence, values) -> copy.put(evidence, Set.copyOf(values)));
        return java.util.Collections.unmodifiableMap(copy);
    }

    /** The attribute value for the evidence as a violation holds it (sorted and distinct). */
    static String value(
            Collection<DependencyEvidence> evidence, Collection<Map<DependencyEvidence, Set<String>>> sources) {
        List<String> entries = new ArrayList<>();
        for (DependencyEvidence item : new TreeSet<>(evidence)) {
            TreeSet<String> targets = new TreeSet<>();
            for (Map<DependencyEvidence, Set<String>> source : sources) {
                Set<String> found = source.get(item);
                if (found != null) targets.addAll(found);
            }
            entries.add(String.join(";", targets));
        }
        return entries.toString();
    }
}
