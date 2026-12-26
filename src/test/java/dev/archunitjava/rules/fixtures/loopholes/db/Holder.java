package dev.archunitjava.rules.fixtures.loopholes.db;

public final class Holder {
    public static final int TOP = 1;

    private Holder() {}

    public static final class Limits {
        public static final int MAX = 9;

        private Limits() {}
    }
}
