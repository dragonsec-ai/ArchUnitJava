package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.db.Marker;

public final class UiInstanceof {
    boolean test(Object value) {
        return value instanceof Marker;
    }
}
