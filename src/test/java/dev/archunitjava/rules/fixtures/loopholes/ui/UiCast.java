package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.db.Marker;

public final class UiCast {
    Object cast(Object value) {
        return (Marker) value;
    }
}
