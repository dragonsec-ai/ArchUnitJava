package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.db.Marker;

public final class UiClassLiteral {
    Object type() {
        return Marker.class;
    }
}
