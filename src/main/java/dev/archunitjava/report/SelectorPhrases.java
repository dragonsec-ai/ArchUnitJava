package dev.archunitjava.report;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Display words for the internal forms inside generated selector text, such as enum constants,
 * JVM descriptors, and option dumps. Selector text is part of rule and violation identities, so it
 * is never changed; only its display is. Text that is not generated passes through unchanged.
 */
final class SelectorPhrases {
    private static final String TYPE_ATTRIBUTE =
            "(?:\\(|NOT \\()*(?:binary name |canonical name |simple name |package name |resource path )";
    private static final Pattern NAMING_OPTIONS = Pattern.compile(
            " \\[anonymous=(true|false), local=(true|false), generated=(true|false),"
                    + " generatedAnnotations=([^\\]]*)\\]");
    private static final Pattern ANNOTATED = Pattern.compile(
            "\\b(types|members) (DIRECT_DECLARATION|META_ANNOTATION|INHERITED_DECLARATION|TYPE_USE)"
                    + " annotated with ([^\\s,()\\[\\]]+)");
    private static final Pattern TYPE_KIND =
            Pattern.compile("\\btypes of kind (ANNOTATION|CLASS|ENUM|INTERFACE|RECORD)\\b");
    private static final Pattern VISIBILITY = Pattern.compile(
            "\\b(types|members) with (PUBLIC|PROTECTED|PRIVATE|PACKAGE_PRIVATE) visibility");
    private static final Pattern MODIFIER = Pattern.compile("\\b(types|members) with modifier ([A-Z_]+)\\b");
    private static final Pattern NESTING =
            Pattern.compile("\\btypes with nesting kind (ANONYMOUS|LOCAL|MEMBER|TOP_LEVEL|UNKNOWN)\\b");
    private static final Pattern INPUT_KIND = Pattern.compile(
            "\\b(types from input kind|packages with origin kind) (AUTO|DIRECTORY|JAR|JRT_MODULE)\\b");
    private static final Pattern MODULE_KIND =
            Pattern.compile("\\bmodules of kind (EXPLICIT|AUTOMATIC|UNNAMED)\\b");
    private static final Pattern MEASURED = Pattern.compile("\\bmeasured for ([A-Z][A-Z0-9_]*)\\b");
    private static final Pattern UNKNOWN_HIERARCHY =
            Pattern.compile(" \\(unknown: (INCLUDE|EXCLUDE|FAIL)\\)");
    private static final Pattern TYPE_OWNER =
            Pattern.compile("\\b(declared by |containing )(?=" + TYPE_ATTRIBUTE + ")");
    private static final Pattern PACKAGE_OWNER =
            Pattern.compile("\\b(declared in )(?=(?:\\(|NOT \\()*package name )");
    private static final Pattern PARAMETER_OWNER =
            Pattern.compile("\\b(parameters of )(?=(?:\\(|NOT \\()*member name )");
    private static final String DESCRIPTOR = "\\[*(?:L[^;\\s\\[\\]]+;|[BCDFIJSZ])";
    private static final Pattern FIELD_TYPE = Pattern.compile("\\bfields of type (" + DESCRIPTOR + ")");
    private static final Pattern RETURN_TYPE =
            Pattern.compile("\\bcode units returning (" + DESCRIPTOR + "|V)(?![\\w/;])");
    private static final Pattern PARAMETER_TYPES =
            Pattern.compile("\\bcode units with parameter descriptors \\[([^\\]]*)\\]");
    private static final Pattern MEMBER_SIGNATURE = Pattern.compile(
            "\\bmember ([^\\s#]+)#([^\\s#(]+)\\(((?:" + DESCRIPTOR + ")*)\\)(?:" + DESCRIPTOR + "|V)");
    /**
     * One name in a generated name list. Names are free text and the list separates them with
     * {@code ", "}, so only a list of one name without brackets or that separator is certain.
     */
    private static final String ONE_NAME = "\\[((?:[^\\[\\],]|,(?! ))+)\\](?=$|[ ,)])";
    private static final Pattern NAMED = Pattern.compile("\\b(layers|slices) named " + ONE_NAME);
    private static final Pattern PLANTUML =
            Pattern.compile("\\bPlantUML (layer|slice) components " + ONE_NAME);
    private static final Pattern NO_EXCLUSIONS = Pattern.compile(" excluding no (types|packages|modules)\\b");

    private SelectorPhrases() {}

    /** The display form of generated text; patterns must already be replaced by placeholders. */
    static String display(String text) {
        String value = andGroups(text);
        value = replace(NAMING_OPTIONS, value, SelectorPhrases::namingOptions);
        value = replace(ANNOTATED, value, match -> match.group(1) + switch (match.group(2)) {
            case "DIRECT_DECLARATION" -> " annotated with @" + match.group(3);
            case "META_ANNOTATION" -> " meta-annotated with @" + match.group(3);
            case "INHERITED_DECLARATION" -> " annotated with @" + match.group(3)
                    + " (directly or through a superclass)";
            default -> " carrying @" + match.group(3) + " as a type-use annotation";
        });
        value = replace(TYPE_KIND, value, match -> switch (match.group(1)) {
            case "ANNOTATION" -> "annotation types";
            case "CLASS" -> "classes";
            case "ENUM" -> "enums";
            case "INTERFACE" -> "interfaces";
            default -> "records";
        });
        value = replace(VISIBILITY, value,
                match -> words(match.group(2)).replace(' ', '-') + " " + match.group(1));
        value = replace(MODIFIER, value, match -> switch (match.group(2)) {
            case "ENUM" -> match.group(1).equals("members") ? "enum constants" : "enum types";
            case "STRICT" -> "strictfp " + match.group(1);
            default -> words(match.group(2)) + " " + match.group(1);
        });
        value = replace(NESTING, value, match -> switch (match.group(1)) {
            case "TOP_LEVEL" -> "top-level types";
            case "UNKNOWN" -> "types with unknown nesting";
            default -> words(match.group(1)) + " types";
        });
        value = replace(INPUT_KIND, value, match -> (match.group(1).startsWith("types")
                ? "types" : "packages") + " from " + switch (match.group(2)) {
                    case "AUTO" -> "auto-detected inputs";
                    case "DIRECTORY" -> "directories";
                    case "JAR" -> "JARs";
                    default -> "JRT modules";
                });
        value = replace(MODULE_KIND, value, match -> words(match.group(1)) + " modules");
        value = replace(MEASURED, value, match -> "measured for " + words(match.group(1)));
        value = replace(UNKNOWN_HIERARCHY, value, match -> switch (match.group(1)) {
            case "INCLUDE" -> " (including types with an incomplete hierarchy)";
            case "EXCLUDE" -> " (excluding types with an incomplete hierarchy)";
            default -> " (failing on an incomplete hierarchy)";
        });
        value = replace(TYPE_OWNER, value, match -> match.group(1) + "types where ");
        value = replace(PACKAGE_OWNER, value, match -> match.group(1) + "packages where ");
        value = replace(PARAMETER_OWNER, value, match -> match.group(1) + "members where ");
        value = replace(FIELD_TYPE, value, match -> "fields of type " + typeName(match.group(1)));
        value = replace(RETURN_TYPE, value, match -> "code units returning " + typeName(match.group(1)));
        value = replace(PARAMETER_TYPES, value, match -> match.group(1).isBlank()
                ? "code units without parameters"
                : "code units with parameters (" + String.join(", ", List.of(match.group(1).split(", "))
                        .stream().map(SelectorPhrases::typeName).toList()) + ")");
        value = replace(MEMBER_SIGNATURE, value, match -> "member " + match.group(1) + "#" + match.group(2)
                + "(" + String.join(", ", descriptors(match.group(3))) + ")");
        value = replace(NAMED, value, match -> names(match.group(1), match.group(2)));
        value = replace(PLANTUML, value, match -> names(match.group(1) + "s", match.group(2)));
        return replace(NO_EXCLUSIONS, value, match -> "");
    }

    private static String namingOptions(MatchResult match) {
        List<String> included = new ArrayList<>();
        if (match.group(1).equals("true")) included.add("anonymous types");
        if (match.group(2).equals("true")) included.add("local types");
        boolean generated = match.group(3).equals("true");
        if (generated) included.add("generated code");
        String words = included.isEmpty() ? "" : ", including " + join(included);
        if (!generated && !match.group(4).isEmpty()) {
            words += ", counting " + join(List.of(match.group(4).split(",")).stream()
                    .map(name -> "@" + name).toList()) + " as a sign of generated code";
        }
        return words;
    }

    /** {@code layer 'a'} for a list of exactly one name. */
    private static String names(String plural, String name) {
        return plural.substring(0, plural.length() - 1) + " '" + name + "'";
    }

    /** {@code AND [a, b]} becomes {@code (a AND b)}, like the other selector groups. */
    private static String andGroups(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int from = 0;
        while (true) {
            int start = text.indexOf("AND [", from);
            if (start < 0) break;
            int end = closing(text, start + 4);
            boolean generated = start == 0 || text.charAt(start - 1) == '['
                    || text.startsWith("where ", start - 6) || text.startsWith(", ", start - 2)
                    || text.startsWith("excluding ", start - 10);
            if (!generated || end < 0) {
                out.append(text, from, start + 5);
                from = start + 5;
                continue;
            }
            List<String> items = new ArrayList<>();
            for (String item : topLevelItems(text.substring(start + 5, end))) items.add(andGroups(item));
            out.append(text, from, start).append('(').append(String.join(" AND ", items)).append(')');
            from = end + 1;
        }
        return out.append(text, from, text.length()).toString();
    }

    private static int closing(String text, int open) {
        int depth = 0;
        for (int index = open; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '[' || character == '(') depth++;
            if (character == ']' || character == ')') depth--;
            if (depth == 0) return character == ']' ? index : -1;
        }
        return -1;
    }

    private static List<String> topLevelItems(String list) {
        List<String> items = new ArrayList<>();
        int depth = 0;
        int from = 0;
        for (int index = 0; index < list.length(); index++) {
            char character = list.charAt(index);
            if (character == '[' || character == '(') depth++;
            if (character == ']' || character == ')') depth--;
            if (depth == 0 && list.startsWith(", ", index)) {
                items.add(list.substring(from, index));
                from = index + 2;
            }
        }
        items.add(list.substring(from));
        return items;
    }

    private static List<String> descriptors(String sequence) {
        List<String> names = new ArrayList<>();
        Matcher matcher = Pattern.compile(DESCRIPTOR).matcher(sequence);
        while (matcher.find()) names.add(typeName(matcher.group()));
        return names;
    }

    private static String typeName(String descriptor) {
        int dimensions = 0;
        while (dimensions < descriptor.length() && descriptor.charAt(dimensions) == '[') dimensions++;
        String base = descriptor.substring(dimensions);
        String name = switch (base) {
            case "B" -> "byte";
            case "C" -> "char";
            case "D" -> "double";
            case "F" -> "float";
            case "I" -> "int";
            case "J" -> "long";
            case "S" -> "short";
            case "Z" -> "boolean";
            case "V" -> "void";
            default -> base.length() > 2 && base.startsWith("L") && base.endsWith(";")
                    ? base.substring(1, base.length() - 1).replace('/', '.') : base;
        };
        return name + "[]".repeat(dimensions);
    }

    private static String words(String constant) {
        return constant.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String join(List<String> values) {
        if (values.size() < 2) return String.join("", values);
        return String.join(", ", values.subList(0, values.size() - 1)) + " and " + values.getLast();
    }

    private static String replace(Pattern pattern, String text, Function<MatchResult, String> replacement) {
        return pattern.matcher(text).replaceAll(match -> Matcher.quoteReplacement(replacement.apply(match)));
    }
}
