package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.db.Repo;

public final class UiMethodReference {
    Runnable reference() {
        return Repo::touch;
    }
}
