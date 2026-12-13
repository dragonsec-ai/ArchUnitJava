package dev.archunitjava.rules;

import dev.archunitjava.graph.DependencyKind;
import dev.archunitjava.model.JavaAnnotationValue;
import dev.archunitjava.model.JvmDescriptors;
import dev.archunitjava.selector.SelectorDescription;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Building blocks for rule descriptions ("subject should ... object"). Presentation only: rule,
 * violation, and baseline identities are computed from the unchanged selector text and never from
 * these sentences. Selector text inside a sentence stays as generated; the report package shows it
 * with patterns as written.
 */
final class RuleSentences {
    private static final List<String> ATTRIBUTES = List.of(
            "binary name ", "canonical name ", "simple name ", "package name ", "resource path ",
            "member name ", "module name ");

    private RuleSentences() {}

    /**
     * Sentence subject or object for a selection of {@code kind} ("types", "packages", "members",
     * "modules", "layers", "slices"): attribute conditions read "types where binary name matches
     * ...", and a selection of everything reads just "types".
     */
    static String subject(String kind, SelectorDescription selector) {
        String text = selector.text();
        if (text.equals("all " + kind) || text.equals("all declared " + kind)) return kind;
        // "no types should ..." would read as the opposite of a rule that checks nothing
        if (selectsNothing(kind, selector)) return "an empty set of " + kind;
        if (text.equals("unnamed package")) return "the unnamed package";
        return startsWithAttribute(text) ? kind + " where " + text : text;
    }

    /**
     * A selection of named layers or slices: {@code layer 'ui'} or {@code layers 'a' and 'b'} when
     * the selected names are exactly the names in the selector text, so every name is known for
     * certain even if it contains commas or brackets; otherwise the selection as {@link #subject}
     * words it.
     */
    static String named(String kind, SelectorDescription selector, List<String> selected) {
        List<String> names = selected.stream().distinct().sorted().toList();
        if (!names.isEmpty() && selector.text().equals(kind + " named " + names)) {
            return (names.size() == 1 ? kind.substring(0, kind.length() - 1) : kind) + " " + quoted(names);
        }
        return subject(kind, selector);
    }

    /** True for the selectors that select nothing, such as {@code TypeSelector.none()}. */
    static boolean selectsNothing(String kind, SelectorDescription selector) {
        return selector.text().equals("no " + kind) || selector.text().equals("no declared " + kind);
    }

    /**
     * Nothing when every dependency kind counts, otherwise {@code ", counting only method calls"}
     * or, when most kinds count, {@code ", ignoring type references"}.
     */
    static String kinds(Set<DependencyKind> included) {
        if (included.isEmpty()) return ", counting no dependencies";
        EnumSet<DependencyKind> ignored = EnumSet.complementOf(EnumSet.copyOf(included));
        if (ignored.isEmpty()) return "";
        if (ignored.size() < included.size()) {
            return ", ignoring " + join(ignored.stream().map(RuleSentences::kind).toList(), "and");
        }
        return ", counting only "
                + join(EnumSet.copyOf(included).stream().map(RuleSentences::kind).toList(), "and");
    }

    /** {@code a}, {@code a and b}, {@code a, b and c} (or with {@code or}). */
    static String join(List<String> values, String conjunction) {
        if (values.size() < 2) return String.join("", values);
        return String.join(", ", values.subList(0, values.size() - 1))
                + " " + conjunction + " " + values.getLast();
    }

    /** Names in single quotes, joined: {@code 'a', 'b' and 'c'}. */
    static String quoted(List<String> names) {
        return join(names.stream().map(name -> "'" + name + "'").toList(), "and");
    }

    /** An annotation element value as Java source would write it. */
    static String value(JavaAnnotationValue value) {
        return switch (value) {
            case JavaAnnotationValue.ScalarValue scalar -> scalar(scalar);
            case JavaAnnotationValue.EnumValue constant ->
                    constant.enumType().binaryName() + "." + constant.constantName();
            case JavaAnnotationValue.ClassValue type -> typeName(type.descriptor()) + ".class";
            case JavaAnnotationValue.NestedAnnotationValue nested ->
                    "@" + nested.annotation().type().binaryName();
            case JavaAnnotationValue.ArrayValue array -> array.values().stream()
                    .map(RuleSentences::value).collect(Collectors.joining(", ", "{", "}"));
        };
    }

    private static String typeName(String descriptor) {
        try {
            return JvmDescriptors.parseField(descriptor).displayName();
        } catch (IllegalArgumentException invalid) {
            return descriptor;
        }
    }

    private static boolean startsWithAttribute(String text) {
        String value = text;
        while (true) {
            if (value.startsWith("(")) {
                value = value.substring(1);
            } else if (value.startsWith("NOT (") || value.startsWith("AND [")) {
                value = value.substring(5);
            } else {
                break;
            }
        }
        for (String attribute : ATTRIBUTES) {
            if (value.startsWith(attribute)) return true;
        }
        return false;
    }

    private static String scalar(JavaAnnotationValue.ScalarValue scalar) {
        String encoded = scalar.encodedValue();
        try {
            return switch (scalar.kind()) {
                case STRING -> "\"" + encoded + "\"";
                case CHAR -> "'" + Character.toString(Integer.parseInt(encoded)) + "'";
                case LONG -> encoded + "L";
                case FLOAT_RAW_BITS ->
                        Float.intBitsToFloat(Integer.parseUnsignedInt(encoded)) + "f";
                case DOUBLE_RAW_BITS ->
                        Double.toString(Double.longBitsToDouble(Long.parseUnsignedLong(encoded)));
                case BOOLEAN, BYTE, SHORT, INT -> encoded;
            };
        } catch (IllegalArgumentException malformed) {
            return encoded;
        }
    }

    private static String kind(DependencyKind kind) {
        return switch (kind) {
            case ANNOTATION -> "annotations";
            case CLASS_LITERAL -> "class literals";
            case CONSTRUCTOR_CALL -> "constructor calls";
            case EXTENDS -> "extends clauses";
            case FIELD_ACCESS -> "field accesses";
            case FIELD_TYPE -> "field types";
            case GENERIC_SIGNATURE -> "generic signatures";
            case IMPLEMENTS -> "implements clauses";
            case INSTANCEOF -> "instanceof checks";
            case METHOD_CALL -> "method calls";
            case METHOD_PARAMETER_TYPE -> "parameter types";
            case METHOD_RETURN_TYPE -> "return types";
            case THROWS -> "throws clauses";
            case TYPE_REFERENCE -> "type references";
        };
    }
}
