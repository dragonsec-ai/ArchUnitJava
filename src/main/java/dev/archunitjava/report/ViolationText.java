package dev.archunitjava.report;

import dev.archunitjava.graph.DependencyEvidence;
import dev.archunitjava.graph.MemberId;
import dev.archunitjava.graph.ModuleId;
import dev.archunitjava.graph.PackageId;
import dev.archunitjava.graph.StableId;
import dev.archunitjava.graph.TypeId;
import dev.archunitjava.layers.LayerId;
import dev.archunitjava.result.Violation;
import dev.archunitjava.result.ViolationSubject;
import dev.archunitjava.slices.SliceId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One plain-language formatter per violation family, shared by the console, JUnit XML, and SARIF
 * renderers. Violations stay structured data; this class owns their prose. Codes without a
 * dedicated formatter use a generic form built from the violation's own fields.
 */
final class ViolationText {
    static final String ARROW = " → ";
    private static final String GAP = "   ";
    private static final Pattern LOCATION = Pattern.compile(
            "(?:auto|directory|jar|jrt_module)/[0-9]+/[^/]+/(.+)");
    private static final Pattern VERSIONED = Pattern.compile("META-INF/versions/[0-9]+/(.+)");
    private static final Pattern TYPE_EDGE = Pattern.compile(
            "type:([^,\\]\\s]+?)->type:([^,\\]\\s]+?):([A-Z_]+)");
    private static final Pattern RECORD_TYPE_EDGE = Pattern.compile(
            "origin=TypeId\\[binaryName=([^\\]]+)], target=TypeId\\[binaryName=([^\\]]+)], kind=([A-Z_]+)");
    private static final Pattern LAMBDA = Pattern.compile("lambda\\$(.+)\\$[0-9]+");

    private ViolationText() {}

    /** The violation as lines: a first line plus continuation lines (one per extra reference). */
    static List<String> lines(Violation violation, int maxEvidence, boolean color) {
        Text text = new Text(violation, maxEvidence, color);
        String code = violation.code();
        List<String> lines = switch (code) {
            case "dependency.forbidden", "dependency.outside-only" -> text.dependency();
            case "dependency.required" -> text.missing("origin", "has no dependency on");
            case "dependency.any-required" -> text.missingAny("no selected origin depends on");
            case "cycle.detected" -> text.cycle();
            case "slice.dependency.forbidden" -> text.aggregated("originSlice", "targetSlice");
            case "slice.mutual-independence" -> text.mutual();
            case "plantuml.edge.forbidden" -> text.diagramEdge();
            case "plantuml.edge.missing" -> text.diagramMissing();
            case "naming.must-match", "naming.must-not-match" -> text.naming();
            case "annotation.forbidden", "annotation.required" -> text.annotation();
            case "hierarchy.forbidden", "hierarchy.required" -> text.hierarchy();
            case "public-interface.boundary-bypass" -> text.publicInterface();
            case "reachability.unreachable-region" -> text.reachability();
            case "coverage.unassigned", "coverage.multiply-assigned" -> text.coverage();
            case "metric.threshold" -> text.metric();
            default -> code.startsWith("layer.access.") ? text.aggregated("originLayer", "targetLayer")
                    : code.startsWith("member-access.") ? text.memberAccess()
                    : code.startsWith("module-descriptor.") ? text.module()
                    : null;
        };
        return lines == null || lines.isEmpty() ? text.fallback() : lines;
    }

    /**
     * A selector as the object of a sentence: a selection that starts with an attribute names what
     * it selects ({@code types where binary name matches 'app.db.**'}); anything else reads as is.
     * The decision is made on the generated text around the patterns, never on pattern content.
     */
    static String selection(String kind, String selector) {
        RuleText.Parsed parsed = RuleText.parse(selector);
        String value = parsed.skeleton();
        while (value.startsWith("(") || value.startsWith("NOT (") || value.startsWith("AND [")) {
            value = value.substring(value.startsWith("(") ? 1 : 5);
        }
        for (String attribute : List.of("binary name ", "canonical name ", "simple name ", "package name ",
                "resource path ", "member name ", "module name ")) {
            if (value.startsWith(attribute)) return kind + " where " + parsed.text();
        }
        return parsed.text();
    }

    /** Source-style path for evidence: package directory plus SourceFile, else the class entry. */
    static String sourcePath(DependencyEvidence evidence) {
        String path = evidence.location().resourcePath();
        Matcher location = LOCATION.matcher(path);
        String entry = location.matches() ? location.group(1) : path;
        Matcher versioned = VERSIONED.matcher(entry);
        if (versioned.matches()) entry = versioned.group(1);
        if (evidence.sourceFile().isPresent() && entry.endsWith(".class")) {
            return entry.substring(0, entry.lastIndexOf('/') + 1) + evidence.sourceFile().orElseThrow();
        }
        return entry;
    }

    /** Display name for a subject identity. */
    static String name(StableId id) {
        if (id instanceof TypeId type) return type.binaryName();
        if (id instanceof PackageId value) return value.isUnnamed() ? "(unnamed package)" : value.qualifiedName();
        if (id instanceof MemberId member) return member.owner().binaryName() + "#" + member(member.name(),
                member.descriptor());
        if (id instanceof LayerId layer) return layer.name();
        if (id instanceof SliceId slice) return slice.name();
        if (id instanceof ModuleId module) return module.name();
        return key(id.stableKey());
    }

    /** Display name for a stable key that appears inside violation attributes. */
    static String key(String stableKey) {
        int colon = stableKey.indexOf(':');
        if (colon < 0) return stableKey;
        String prefix = stableKey.substring(0, colon);
        String value = stableKey.substring(colon + 1);
        return switch (prefix) {
            case "module-descriptor" -> value.substring(value.indexOf(':') + 1);
            case "symbolic-member" -> {
                int hash = value.indexOf('#');
                yield hash < 0 ? value : descriptorName(value.substring(0, hash)) + "#"
                        + member(value.substring(hash + 1, firstOf(value, hash + 1)),
                                value.substring(firstOf(value, hash + 1)));
            }
            case "package" -> value.isEmpty() ? "(unnamed package)" : value;
            default -> value;
        };
    }

    private static int firstOf(String value, int from) {
        int paren = value.indexOf('(', from);
        return paren >= 0 ? paren : value.length();
    }

    private static String member(String name, String descriptor) {
        return descriptor.startsWith("(") ? name + "()" : name;
    }

    private static String descriptorName(String descriptor) {
        if (descriptor.startsWith("[")) return descriptorName(descriptor.substring(1)) + "[]";
        if (descriptor.startsWith("L") && descriptor.endsWith(";")) {
            return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
        }
        return descriptor;
    }

    static String clean(String value) {
        return ConsoleText.sanitize(value);
    }

    /** Lower-case words for an enum-style value: {@code METHOD_CALL} becomes {@code method call}. */
    static String words(String value) {
        return value.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static final class Text {
        private final Violation violation;
        private final int maxEvidence;
        private final boolean color;

        Text(Violation violation, int maxEvidence, boolean color) {
            this.violation = violation;
            this.maxEvidence = maxEvidence;
            this.color = color;
        }

        List<String> dependency() {
            StableId origin = subject("origin");
            StableId target = subject("target");
            if (origin == null || target == null) return null;
            String kind = attribute("dependencyKind");
            boolean aggregated = !(origin instanceof TypeId && target instanceof TypeId);
            List<String> lines = new ArrayList<>();
            if (aggregated) lines.add(clean(name(origin) + ARROW + name(target)));
            if (violation.evidence().isEmpty() && !aggregated) {
                lines.add(clean(name(origin) + ARROW + name(target))
                        + reference(kind == null ? null : kindPhrase(kind)));
            }
            List<Reference> targets = aggregated ? evidenceTargets() : null;
            if (targets != null) {
                referencesAt(lines, index -> new Reference(targets.get(index).target(), kind));
            } else {
                references(lines, evidence -> new Reference(aggregated ? null : name(target), kind));
            }
            return lines;
        }

        List<String> missing(String role, String phrase) {
            StableId origin = subject(role);
            String required = attribute("requiredTargetSelector");
            if (origin == null || required == null) return null;
            return List.of(declared(origin, clean(name(origin) + " " + phrase + " "
                    + selection(attributeOr("domain", "types"), required))));
        }

        List<String> missingAny(String phrase) {
            return missingAny(phrase, attributeOr("domain", "types"));
        }

        List<String> missingAny(String phrase, String kind) {
            String required = attribute("requiredTargetSelector");
            if (required == null) return null;
            return List.of(clean(phrase + " " + selection(kind, required)));
        }

        List<String> cycle() {
            List<String> path = keys(attribute("representativeCycle"));
            List<String> lines = new ArrayList<>();
            Map<String, String> successor = new LinkedHashMap<>();
            if (path.size() >= 2) {
                for (int index = 0; index + 1 < path.size(); index++) {
                    successor.putIfAbsent(path.get(index), path.get(index + 1));
                }
                lines.add(clean("cycle: " + String.join(ARROW, path.stream()
                        .map(ViolationText::key).toList())));
            } else {
                List<String> nodes = violation.subjects().stream()
                        .map(subject -> name(subject.id())).toList();
                lines.add(clean("cycle among " + attributeOr("componentSize", "" + nodes.size())
                        + " " + attributeOr("domain", "subjects") + ": " + String.join(", ", nodes)));
            }
            boolean packages = "packages".equals(attribute("domain"));
            references(lines, evidence -> {
                String origin = originKey(evidence, successor.keySet(), packages);
                String next = origin == null ? null : successor.get(origin);
                return new Reference(next == null ? null : key(next), null);
            });
            if ("true".equals(attribute("evidenceTruncated"))) {
                lines.add("(more references exist; the cycle rule's evidence limit was reached)");
            }
            return lines;
        }

        List<String> aggregated(String originRole, String targetRole) {
            StableId origin = subject(originRole);
            StableId target = subject(targetRole);
            if (origin == null || target == null) return null;
            List<String> lines = new ArrayList<>();
            lines.add(clean(name(origin) + ARROW + name(target)));
            attributedReferences(lines);
            return lines;
        }

        List<String> mutual() {
            StableId left = subject("leftSlice");
            StableId right = subject("rightSlice");
            if (left == null || right == null) return null;
            List<String> directions = new ArrayList<>();
            Matcher matcher = Pattern.compile("slice:([^,\\]]+?)->slice:([^,\\]]+)")
                    .matcher(attributeOr("directions", ""));
            while (matcher.find()) directions.add(matcher.group(1) + ARROW + matcher.group(2));
            List<String> lines = new ArrayList<>();
            lines.add(clean(directions.isEmpty()
                    ? name(left) + ARROW + name(right) + ", " + name(right) + ARROW + name(left)
                    : String.join(", ", directions)));
            attributedReferences(lines);
            return lines;
        }

        List<String> diagramEdge() {
            StableId origin = subject("originComponent") != null ? subject("originComponent")
                    : subject("originType");
            StableId target = subject("targetComponent") != null ? subject("targetComponent")
                    : subject("targetType");
            if (origin == null || target == null) return null;
            List<String> lines = new ArrayList<>();
            lines.add(clean(name(origin) + ARROW + name(target) + " (not in the diagram)"));
            attributedReferences(lines);
            return lines;
        }

        List<String> diagramMissing() {
            StableId origin = subject("originComponent");
            StableId target = subject("targetComponent");
            if (origin == null || target == null) return null;
            return List.of(clean(name(origin) + ARROW + name(target)
                    + " (declared in the diagram, no dependency found)"));
        }

        List<String> naming() {
            StableId subject = subject("subject");
            String actual = attribute("actual");
            String expression = attribute("expression");
            if (subject == null || actual == null || expression == null) return null;
            String pattern = "REGEX".equals(attribute("syntax")) || "TRUSTED_REGEX".equals(attribute("syntax"))
                    ? "/" + expression + "/" : "'" + expression + "'";
            String target = words(attributeOr("target", "name"));
            String outcome = "naming.must-match".equals(violation.code())
                    ? "does not match " + pattern
                    : "matches " + pattern + ", which it must not";
            return List.of(declared(subject, clean(name(subject) + ": " + target + " '" + actual + "' " + outcome)));
        }

        List<String> annotation() {
            StableId subject = subject("subject");
            String annotation = attribute("annotationType");
            if (subject == null || annotation == null) return null;
            String parameter = attributeOr("parameterIndex", "<none>");
            String who = name(subject) + ("<none>".equals(parameter) ? "" : " parameter " + parameter);
            if ("annotation.required".equals(violation.code())) {
                return List.of(declared(subject, clean(who + " is not annotated with @" + annotation)));
            }
            String path = attributeOr("annotationPath", "");
            String via = path.contains("->") ? " (via " + path.replace(" -> ", ARROW) + ")" : "";
            return List.of(declared(subject, clean(who + " is annotated with @" + annotation + via)));
        }

        List<String> hierarchy() {
            StableId subject = subject("subject");
            String relation = attribute("relation");
            if (subject == null || relation == null) return null;
            if ("hierarchy.required".equals(violation.code())) {
                String required = attribute("requiredTargetSelector");
                if (required == null) return null;
                String phrase = switch (relation) {
                    case "EXTENDS" -> "does not extend";
                    case "IMPLEMENTS" -> "does not implement";
                    case "ASSIGNABLE_TO" -> "is not assignable to";
                    case "PERMITS" -> "does not permit";
                    default -> "has no " + words(relation) + " relationship to";
                };
                return List.of(declared(subject, clean(name(subject) + " " + phrase + " "
                        + selection("types", required))));
            }
            StableId target = subject("target");
            if (target == null) return null;
            String phrase = switch (relation) {
                case "EXTENDS" -> "extends";
                case "IMPLEMENTS" -> "implements";
                case "ASSIGNABLE_TO" -> "is assignable to";
                case "PERMITS" -> "permits";
                default -> words(relation);
            };
            String path = attributeOr("path", "");
            String via = path.chars().filter(character -> character == '>').count() > 1
                    ? " (via " + path.replace(" -> ", ARROW) + ")" : "";
            return List.of(declared(subject, clean(name(subject) + " " + phrase + " " + name(target) + via)));
        }

        List<String> memberAccess() {
            if (violation.code().endsWith(".required") || violation.code().endsWith(".any-required")) {
                String required = attribute("requiredTargetSelector");
                if (required == null) return null;
                String kinds = String.join(" or ", list(attributeOr("accessKinds", "ACCESS")).stream()
                        .map(ViolationText::kindPhrase).toList());
                if (violation.code().endsWith(".any-required")) {
                    return missingAny("no selected caller has a " + kinds + " to", "members");
                }
                StableId caller = subject("caller");
                if (caller == null) return null;
                return List.of(declared(caller, clean(name(caller) + " has no " + kinds + " to "
                        + selection("members", required))));
            }
            String owner = attribute("targetOwner");
            String target = attribute("targetName");
            if (owner == null || target == null) return null;
            String display = descriptorName(owner) + "#"
                    + member(target, attributeOr("targetDescriptor", ""));
            String kind = attribute("accessKind");
            List<String> lines = new ArrayList<>();
            references(lines, evidence -> new Reference(display, kind));
            if (lines.isEmpty()) lines.add(clean(display) + reference(kind == null ? null : kindPhrase(kind)));
            return lines;
        }

        List<String> module() {
            StableId module = subject("module");
            if (module == null) return null;
            String[] parts = violation.code().split("\\.");
            String family = parts.length > 1 ? parts[1] : "directive";
            String outcome = parts.length > 2 ? parts[2] : "";
            String declaration = attribute("declaration");
            String text = switch (outcome) {
                case "forbidden" -> declaration == null ? null
                        : "module " + name(module) + " declares forbidden '" + family + " " + declaration + "'";
                case "outside-only" -> declaration == null ? null
                        : "module " + name(module) + " declares '" + family + " " + declaration
                                + "', outside the allowed set";
                case "required" -> "module " + name(module) + " has no required '" + family + "' declaration";
                default -> null;
            };
            return text == null ? null : List.of(declared(module, clean(text)));
        }

        List<String> publicInterface() {
            String target = attribute("target");
            if (target == null) return null;
            int paren = target.indexOf('(');
            String display = paren < 0 ? target : target.substring(0, paren) + "()";
            List<String> lines = new ArrayList<>();
            references(lines, evidence -> new Reference(display, "access"));
            if (lines.isEmpty()) lines.add(clean(display));
            return lines;
        }

        List<String> reachability() {
            List<StableId> subjects = violation.subjects().stream()
                    .filter(subject -> subject.role().equals("unreachableSubject"))
                    .map(ViolationSubject::id).toList();
            if (subjects.isEmpty()) return null;
            boolean truncated = "true".equals(attribute("subjectsTruncated"));
            String names = String.join(", ", subjects.stream().map(ViolationText::name).toList())
                    + (truncated ? " and others (" + attributeOr("regionSize", "more") + " in total)" : "");
            boolean one = subjects.size() == 1 && !truncated;
            return List.of(declared(subjects.getFirst(), clean(names + (one ? " is" : " are")
                    + " not reachable from the configured entry points")));
        }

        List<String> coverage() {
            StableId subject = subject("subject");
            if (subject == null) return null;
            String text = "coverage.unassigned".equals(violation.code())
                    ? name(subject) + " belongs to no policy"
                    : name(subject) + " belongs to " + attributeOr("assignmentCount", "several")
                            + " policies: " + attributeOr("assignments", "");
            return List.of(declared(subject, clean(text)));
        }

        List<String> metric() {
            StableId subject = subject("subject");
            String metric = attribute("metric");
            String actual = attribute("actual");
            if (subject == null || metric == null || actual == null) return null;
            return List.of(clean(name(subject)) + GAP + clean(words(metric) + " = " + actual
                    + " (must be " + words(attributeOr("comparison", "")) + " "
                    + attributeOr("limit", "") + " " + words(attributeOr("unit", "")) + ")")
                    .replace("  ", " ").replace(" )", ")"));
        }

        List<String> fallback() {
            StringBuilder first = new StringBuilder(violation.code());
            for (ViolationSubject subject : violation.subjects()) {
                first.append(' ').append(subject.role()).append('=').append(subject.id().stableKey());
            }
            violation.attributes().forEach((key, value) -> first.append(' ').append(key).append('=').append(value));
            List<String> lines = new ArrayList<>();
            lines.add(clean(first.toString()));
            references(lines, evidence -> new Reference(null, null));
            return lines;
        }

        /**
         * A line for a declaration-level fact: the file that declares the subject first, else the
         * first evidence file, else the text alone.
         */
        private String declared(StableId subject, String text) {
            if (violation.evidence().isEmpty()) return text;
            String entry = subjectEntry(subject);
            DependencyEvidence evidence = violation.evidence().stream()
                    .filter(value -> declares(value, entry))
                    .findFirst()
                    .orElse(violation.evidence().getFirst());
            return location(evidence) + GAP + text;
        }

        private void attributedReferences(List<String> lines) {
            List<Reference> known = evidenceTargets();
            if (known != null) {
                referencesAt(lines, known::get);
                return;
            }
            List<String[]> edges = typeEdges(attributeOr("underlyingTypeEdges", ""));
            Set<String> origins = new LinkedHashSet<>();
            edges.forEach(edge -> origins.add(edge[0]));
            references(lines, evidence -> {
                String origin = ownerType(evidence, origins);
                Set<String> targets = new LinkedHashSet<>();
                Set<String> kinds = new LinkedHashSet<>();
                for (String[] edge : edges) {
                    if (edge[0].equals(origin)) {
                        targets.add(edge[1]);
                        kinds.add(edge[2]);
                    }
                }
                return new Reference(targets.size() == 1 ? targets.iterator().next() : null,
                        kinds.size() == 1 ? kinds.iterator().next() : null);
            });
        }

        /**
         * The target and kind of each piece of evidence from the {@code evidenceTargets} attribute,
         * in evidence order, or null when it is absent or does not fit the evidence. A reference
         * that reaches several types lists them all; its kind is shown when they share one.
         */
        private List<Reference> evidenceTargets() {
            String value = attribute("evidenceTargets");
            if (value == null || !value.startsWith("[") || !value.endsWith("]")) return null;
            String content = value.substring(1, value.length() - 1);
            List<String> entries = content.isEmpty() ? List.of() : List.of(content.split(", ", -1));
            if (entries.size() != violation.evidence().size()) return null;
            List<Reference> references = new ArrayList<>();
            for (String entry : entries) {
                Set<String> targets = new LinkedHashSet<>();
                Set<String> kinds = new LinkedHashSet<>();
                for (String item : entry.isEmpty() ? new String[0] : entry.split(";")) {
                    int colon = item.lastIndexOf(':');
                    if (!item.startsWith("type:") || colon <= "type:".length()) return null;
                    targets.add(item.substring("type:".length(), colon));
                    kinds.add(item.substring(colon + 1));
                }
                references.add(new Reference(targets.isEmpty() ? null : String.join(", ", targets),
                        kinds.size() == 1 ? kinds.iterator().next() : null));
            }
            return references;
        }

        private void references(List<String> lines, java.util.function.Function<DependencyEvidence, Reference> mapping) {
            referencesAt(lines, index -> mapping.apply(violation.evidence().get(index)));
        }

        /** One line per piece of evidence, up to the limit; the mapping takes the evidence index. */
        private void referencesAt(List<String> lines, java.util.function.IntFunction<Reference> mapping) {
            int count = Math.min(violation.evidence().size(), maxEvidence);
            for (int index = 0; index < count; index++) {
                DependencyEvidence evidence = violation.evidence().get(index);
                Reference reference = mapping.apply(index);
                StringBuilder line = new StringBuilder(location(evidence));
                if (reference.target() != null) line.append(clean(ARROW + reference.target()));
                line.append(reference(what(reference.kind(), evidence)));
                lines.add(line.toString());
            }
            int omitted = violation.evidence().size() - count;
            if (omitted > 0) lines.add("... " + omitted + " more evidence");
        }

        private String location(DependencyEvidence evidence) {
            String path = ConsoleText.style(clean(sourcePath(evidence)), "34", color);
            if (evidence.lineNumber().isPresent() && evidence.lineNumber().getAsInt() > 0) {
                path += ConsoleText.style(":" + evidence.lineNumber().getAsInt(), "90", color);
            }
            return path;
        }

        private String reference(String what) {
            return what == null || what.isEmpty() ? "" : GAP + ConsoleText.style(clean(what), "2", color);
        }

        private StableId subject(String role) {
            return violation.subjects().stream()
                    .filter(subject -> subject.role().equals(role))
                    .map(ViolationSubject::id)
                    .findFirst()
                    .orElse(null);
        }

        private String attribute(String key) {
            return violation.attributes().get(key);
        }

        private String attributeOr(String key, String fallback) {
            return violation.attributes().getOrDefault(key, fallback);
        }
    }

    private record Reference(String target, String kind) {}

    /** "method call in m()", "in m()", "field f", "method call", or null. */
    private static String what(String kind, DependencyEvidence evidence) {
        String phrase = kind == null ? null : kindPhrase(kind);
        String member = evidence.ownerMember().map(ViolationText::memberPhrase).orElse(null);
        boolean field = evidence.ownerMember().filter(owner -> !owner.descriptor().startsWith("(")).isPresent();
        if (field && "FIELD_TYPE".equals(kind)) return member;
        if (phrase != null && member != null) return phrase + " in " + member;
        if (phrase != null) return phrase;
        return member == null ? null : "in " + member;
    }

    static String kindPhrase(String kind) {
        return switch (kind) {
            case "METHOD_PARAMETER_TYPE" -> "parameter type";
            case "METHOD_RETURN_TYPE" -> "return type";
            case "GENERIC_SIGNATURE" -> "generic signature";
            case "FIELD_READ" -> "field read";
            case "FIELD_WRITE" -> "field write";
            default -> words(kind);
        };
    }

    private static String memberPhrase(MemberId member) {
        String name = member.name();
        if (name.equals("<clinit>")) return "static initializer";
        if (name.equals("<init>")) {
            String owner = member.owner().binaryName();
            String simple = owner.substring(owner.lastIndexOf('.') + 1);
            int dollar = simple.lastIndexOf('$');
            if (dollar >= 0 && dollar + 1 < simple.length()
                    && !Character.isDigit(simple.charAt(dollar + 1))) {
                simple = simple.substring(dollar + 1);
            }
            return simple + "()";
        }
        Matcher lambda = LAMBDA.matcher(name);
        if (lambda.matches()) {
            String enclosing = lambda.group(1);
            return enclosing.startsWith("static$") || enclosing.equals("new")
                    ? "lambda" : "lambda in " + enclosing + "()";
        }
        return member.descriptor().startsWith("(") ? name + "()" : "field " + name;
    }

    /** Class-file entry that declares a subject, a package directory ending in '/', or null. */
    private static String subjectEntry(StableId subject) {
        if (subject instanceof TypeId type) return type.binaryName().replace('.', '/') + ".class";
        if (subject instanceof MemberId member) return subjectEntry(member.owner());
        if (subject instanceof PackageId value) {
            return value.isUnnamed() ? "" : value.qualifiedName().replace('.', '/') + "/";
        }
        return null;
    }

    private static boolean declares(DependencyEvidence evidence, String entry) {
        if (entry == null) return false;
        if (entry.isEmpty() || entry.endsWith("/")) {
            return entryDirectory(evidence).equals(entry.isEmpty() ? "" : entry.substring(0, entry.length() - 1));
        }
        return entry(evidence).equals(entry);
    }

    /** Items of a list attribute such as {@code [METHOD_CALL, FIELD_READ]}. */
    private static List<String> list(String value) {
        String content = value.startsWith("[") && value.endsWith("]")
                ? value.substring(1, value.length() - 1) : value;
        return java.util.Arrays.stream(content.split(","))
                .map(String::strip).filter(item -> !item.isEmpty()).toList();
    }

    /** Stable keys from a list attribute such as {@code [type:a.A, type:b.B, type:a.A]}. */
    private static List<String> keys(String value) {
        if (value == null || !value.startsWith("[") || !value.endsWith("]")) return List.of();
        String content = value.substring(1, value.length() - 1).strip();
        if (content.isEmpty()) return List.of();
        List<String> keys = new ArrayList<>();
        for (String part : content.split(", ")) {
            if (!part.contains(":")) return List.of();
            keys.add(part.strip());
        }
        return keys;
    }

    /** Origin key ({@code type:..} or {@code package:..}) of one piece of cycle evidence. */
    private static String originKey(DependencyEvidence evidence, Set<String> candidates, boolean packages) {
        String type = evidence.ownerMember().map(member -> member.owner().binaryName()).orElse(null);
        if (type == null) {
            for (String candidate : candidates) {
                String name = candidate.substring(candidate.indexOf(':') + 1);
                if (packages ? entryDirectory(evidence).equals(name.replace('.', '/'))
                        : entry(evidence).equals(name.replace('.', '/') + ".class")) {
                    return candidate;
                }
            }
            return null;
        }
        if (!packages) return "type:" + type;
        int dot = type.lastIndexOf('.');
        return "package:" + (dot < 0 ? "" : type.substring(0, dot));
    }

    /** Origin type of evidence among the given binary names, or null when unknown. */
    private static String ownerType(DependencyEvidence evidence, Set<String> candidates) {
        if (evidence.ownerMember().isPresent()) return evidence.ownerMember().orElseThrow().owner().binaryName();
        for (String candidate : candidates) {
            if (entry(evidence).equals(candidate.replace('.', '/') + ".class")) return candidate;
        }
        return null;
    }

    private static String entry(DependencyEvidence evidence) {
        String path = evidence.location().resourcePath();
        Matcher location = LOCATION.matcher(path);
        String entry = location.matches() ? location.group(1) : path;
        Matcher versioned = VERSIONED.matcher(entry);
        return versioned.matches() ? versioned.group(1) : entry;
    }

    private static String entryDirectory(DependencyEvidence evidence) {
        String entry = entry(evidence);
        int slash = entry.lastIndexOf('/');
        return slash < 0 ? "" : entry.substring(0, slash);
    }

    /** Origin, target, and kind triples from an {@code underlyingTypeEdges} attribute. */
    private static List<String[]> typeEdges(String value) {
        List<String[]> edges = new ArrayList<>();
        for (Pattern pattern : List.of(TYPE_EDGE, RECORD_TYPE_EDGE)) {
            Matcher matcher = pattern.matcher(value);
            while (matcher.find()) {
                edges.add(new String[] {matcher.group(1), matcher.group(2), matcher.group(3)});
            }
        }
        return edges;
    }
}
