package dev.archunitjava.report;

import dev.archunitjava.result.RuleResult;
import java.util.List;

/** Plain console text of rule results for golden tests, with 64-digit rule digests shortened. */
public final class Goldens {
    private Goldens() {}

    public static String render(RuleResult... results) {
        return ConsoleResultRenderer.render(ResultReport.of(List.of(results)))
                .replaceAll("([a-z-]+):[0-9a-f]{64}", "$1:…");
    }
}
