package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.db.Marker;

public final class UiPatternSwitch {
    String describe(Object value) {
        return switch (value) {
            case Marker _ -> "marker";
            default -> "other";
        };
    }
}
