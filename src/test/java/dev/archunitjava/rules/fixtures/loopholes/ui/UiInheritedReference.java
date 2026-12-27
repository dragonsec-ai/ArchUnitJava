package dev.archunitjava.rules.fixtures.loopholes.ui;

import dev.archunitjava.rules.fixtures.loopholes.sv.Sub;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class UiInheritedReference {
    Runnable bound(Sub sub) {
        return sub::run;
    }

    Consumer<Sub> unbound() {
        return Sub::run;
    }

    Supplier<Object> inheritedStatic() {
        return Sub::make;
    }

    void call(Sub sub) {
        sub.run();
    }
}
