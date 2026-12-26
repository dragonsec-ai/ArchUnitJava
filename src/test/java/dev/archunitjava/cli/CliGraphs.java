package dev.archunitjava.cli;

import dev.archunitjava.graph.DependencyGraph;
import dev.archunitjava.model.TypeModelResult;

/** Test access to the CLI's package-private graph builder, so tests use the production edges. */
public final class CliGraphs {
    private CliGraphs() {}

    public static DependencyGraph build(TypeModelResult model) {
        return CliGraphBuilder.build(model);
    }
}
