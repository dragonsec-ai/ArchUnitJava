package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.db.DbFailure;

public final class UiCatch {
    int parse(String value) {
        try {
            return Integer.parseInt(value);
        } catch (DbFailure failure) {
            return 0;
        }
    }
}
