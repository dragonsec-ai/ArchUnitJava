package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.db.Repo;
import java.util.function.Supplier;

public final class UiConstructorReference {
    Supplier<Object> factory() {
        return Repo::new;
    }
}
