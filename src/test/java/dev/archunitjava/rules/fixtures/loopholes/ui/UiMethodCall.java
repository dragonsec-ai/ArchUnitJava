package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.db.Repo;

public final class UiMethodCall {
    void m() {
        Repo.touch();
    }
}
