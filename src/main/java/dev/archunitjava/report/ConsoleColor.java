package dev.archunitjava.report;

import java.io.Console;
import java.util.Map;
import java.util.Objects;

/**
 * ANSI policy. {@code NEVER} is always plain. Otherwise a non-empty {@code NO_COLOR} turns colour
 * off, {@code FORCE_COLOR} turns it on (or off when it is {@code 0} or {@code false}), {@code CI}
 * and {@code TERM=dumb} turn it off, and {@code ALWAYS} or a detected terminal turns it on.
 */
public enum ConsoleColor {
    NEVER, AUTO, ALWAYS;

    public boolean enabled() {
        return enabled(terminal(), System.getenv());
    }

    /** Explicit terminal context for embedded applications and deterministic rendering. */
    public boolean enabled(boolean terminal, Map<String, String> environment) {
        Objects.requireNonNull(environment, "environment");
        if (this == NEVER) return false;
        String noColor = environment.get("NO_COLOR");
        if (noColor != null && !noColor.isEmpty()) return false;
        String force = environment.get("FORCE_COLOR");
        if (force != null) return !force.equals("0") && !force.equalsIgnoreCase("false");
        if (environment.containsKey("CI") || "dumb".equals(environment.get("TERM"))) return false;
        return this == ALWAYS || terminal;
    }

    /** True only when this JVM's console is an interactive terminal, not a pipe or captured stream. */
    static boolean terminal() {
        Console console = System.console();
        return console != null && console.isTerminal();
    }
}
