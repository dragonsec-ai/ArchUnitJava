package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.db.Callback;

public final class UiLambda {
    Object callback() {
        Callback callback = () -> {};
        return callback;
    }
}
