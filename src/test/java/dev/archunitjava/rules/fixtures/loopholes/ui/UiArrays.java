package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.db.Marker;

public final class UiArrays {
    Object array() {
        return new Marker[1];
    }

    Object grid() {
        return new Marker[1][1];
    }
}
