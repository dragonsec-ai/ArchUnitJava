package dev.archunitjava.rules.fixtures.loopholes.ui;

public final class UiReflection {
    Object load() throws ClassNotFoundException {
        return Class.forName("dev.archunitjava.rules.fixtures.loopholes.db.Marker");
    }
}
