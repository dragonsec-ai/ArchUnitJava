package dev.archunitjava.rules.fixtures.loopholes.db;

public class Base {
    public void run() {}

    public static Base make() {
        return new Base();
    }
}
