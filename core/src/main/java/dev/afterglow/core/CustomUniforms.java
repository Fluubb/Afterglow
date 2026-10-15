package dev.afterglow.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The uniform.<type>.<name> and variable.<type>.<name> lines of shaders.properties: values a pack computes each
 * frame from the standard uniforms, in OptiFine's expression language. Each uniform has a slot in the pool of
 * vec4 members at the end of the uniform block. A name the standard block already provides keeps that value.
 * An instance belongs to one loaded pack: smooth() remembers its last value between frames.
 */
public final class CustomUniforms {
    /** How many custom uniforms a pack may have; each is one vec4 of the block. */
    public static final int SLOTS = 64;
    /** The pool's members are this name followed by the slot number. */
    public static final String MEMBER = "afterglowCustom";

    private static final Pattern LINE = Pattern.compile("^(uniform|variable)\\.(bool|int|float|vec2|vec3|vec4)\\.(\\w+)\\s*=\\s*(.*)$");
    private static final Pattern TOKEN = Pattern.compile(
        "\\s*((?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?|[A-Za-z_][\\w.]*|&&|\\|\\||[<>=!]=|[-+*/%!<>(),])");

    /** What an expression is evaluated against. */
    /** live holds the live options' values, in the order of liveNames. */
    private record Frame(FrameState state, double[][] values, double[] live) {}

    private interface Node {
        double eval(Frame frame);
    }

    /** slot is -1 for a variable. */
    private record Definition(String name, int slot, boolean whole, Node[] components) {}

    private static final class Unreadable extends Exception {
        Unreadable(String message) {
            super(message, null, false, false);
        }
    }

    private final List<Definition> definitions;
    private final Map<String, Integer> slots;
    private final List<String> warnings;
    private final double[][] values;
    private final List<String> live;
    /** The live options' values when the pack was loaded: what the one-argument evaluate uses. */
    private final double[] loadedLive;

    private CustomUniforms(List<Definition> definitions, Map<String, Integer> slots, List<String> warnings,
                           List<String> live, double[] loadedLive) {
        this.definitions = definitions;
        this.slots = slots;
        this.warnings = warnings;
        this.live = live;
        this.loadedLive = loadedLive;
        this.values = new double[definitions.size()][4];
    }

    public static CustomUniforms none() {
        return new CustomUniforms(List.of(), Map.of(), List.of(), List.of(), new double[0]);
    }

    /**
     * properties is the text of shaders.properties after its conditionals have been evaluated; macros are the
     * macros defined for the pack, which an expression may name (BIOME_DESERT, an option's value).
     */
    public static CustomUniforms parse(String properties, Map<String, String> macros) {
        return parse(properties, macros, List.of());
    }

    /**
     * As parse, with live options: an expression that names one of them reads its value when the pool is evaluated,
     * from the array given to evaluate, rather than the macro value it had at load.
     */
    public static CustomUniforms parse(String properties, Map<String, String> macros, List<String> live) {
        List<Definition> definitions = new ArrayList<>();
        Map<String, Integer> slots = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            int first = i;
            StringBuilder joined = new StringBuilder(lines[i].strip());
            while (joined.length() > 0 && joined.charAt(joined.length() - 1) == '\\' && i + 1 < lines.length) {
                joined.setLength(joined.length() - 1);
                joined.append(' ').append(lines[++i].strip());
            }
            Matcher m = LINE.matcher(joined);
            if (!m.matches()) {
                continue;
            }
            boolean uniform = m.group(1).equals("uniform");
            String type = m.group(2);
            String name = m.group(3);
            if (uniform && UniformLayout.STANDARD.has(name)) {
                continue;
            }
            String where = "shaders.properties:" + (first + 1) + ": " + m.group(1) + " " + name;
            if (uniform && slots.size() == SLOTS) {
                warnings.add(where + " is past the " + SLOTS + " custom uniforms Afterglow has room for; it is zero");
                continue;
            }
            try {
                Node[] components = new Parser(m.group(4), definitions, macros, live).parse(type);
                boolean whole = type.equals("int") || type.equals("bool");
                int slot = !uniform ? -1 : slots.containsKey(name) ? slots.get(name) : slots.size();
                if (uniform) {
                    slots.put(name, slot);
                }
                definitions.add(new Definition(name, slot, whole, components));
            } catch (Unreadable e) {
                warnings.add(where + " " + e.getMessage() + "; it is zero");
            }
        }
        double[] loadedLive = new double[live.size()];
        for (int i = 0; i < loadedLive.length; i++) {
            loadedLive[i] = LiveOptions.number(macros.getOrDefault(live.get(i), "0"));
        }
        return new CustomUniforms(List.copyOf(definitions), Map.copyOf(slots), List.copyOf(warnings), List.copyOf(live),
            loadedLive);
    }

    /** The slot of each custom uniform, by name. */
    public Map<String, Integer> slots() {
        return slots;
    }

    public List<String> warnings() {
        return warnings;
    }

    /** This frame's values of the pool: four floats for each slot. */
    /** The options read live, in the order evaluate's live array holds them. */
    public List<String> liveNames() {
        return live;
    }

    /** This frame's values of the pool, with the live options at the values they had when the pack was loaded. */
    public float[] evaluate(FrameState state) {
        return evaluate(state, loadedLive);
    }

    /** This frame's values of the pool, with the live options at the given values (in liveNames order). */
    public float[] evaluate(FrameState state, double[] live) {
        float[] pool = new float[SLOTS * 4];
        Frame frame = new Frame(state, values, live);
        for (int i = 0; i < definitions.size(); i++) {
            Definition definition = definitions.get(i);
            for (int c = 0; c < definition.components().length; c++) {
                double value = definition.components()[c].eval(frame);
                if (Double.isNaN(value) || Double.isInfinite(value)) {
                    value = 0;
                }
                values[i][c] = definition.whole() ? (double) (long) value : value;
                if (definition.slot() >= 0) {
                    pool[definition.slot() * 4 + c] = (float) values[i][c];
                }
            }
        }
        return pool;
    }

    /** Recursive descent over OptiFine's expression language. Booleans are 1 and 0. */
    private static final class Parser {
        private final List<String> tokens = new ArrayList<>();
        private final List<Definition> definitions;
        private final Map<String, String> macros;
        private final List<String> live;
        private int pos;
        private int depth;

        Parser(String text, List<Definition> definitions, Map<String, String> macros, List<String> live) throws Unreadable {
            this.definitions = definitions;
            this.macros = macros;
            this.live = live;
            Matcher m = TOKEN.matcher(text);
            int end = 0;
            while (m.lookingAt()) {
                tokens.add(m.group(1));
                end = m.end();
                m.region(end, text.length());
            }
            if (!text.substring(end).isBlank() || tokens.isEmpty()) {
                throw new Unreadable("has an expression Afterglow cannot read near '" + text.substring(end).strip() + "'");
            }
        }

        Node[] parse(String type) throws Unreadable {
            int size = type.startsWith("vec") ? type.charAt(3) - '0' : 1;
            Node[] components;
            if (size > 1) {
                if (!take(type) || !take("(")) {
                    throw new Unreadable("is a " + type + " whose expression is not " + type + "(...)");
                }
                List<Node> arguments = arguments();
                if (arguments.size() != size) {
                    throw new Unreadable("is a " + type + " given " + arguments.size() + " values");
                }
                components = arguments.toArray(Node[]::new);
            } else {
                components = new Node[] {or()};
            }
            if (pos != tokens.size()) {
                throw new Unreadable("has an expression Afterglow cannot read near '" + tokens.get(pos) + "'");
            }
            return components;
        }

        private boolean take(String token) {
            if (pos < tokens.size() && tokens.get(pos).equals(token)) {
                pos++;
                return true;
            }
            return false;
        }

        private Node or() throws Unreadable {
            Node left = and();
            while (take("||")) {
                Node a = left;
                Node b = and();
                left = f -> a.eval(f) != 0 || b.eval(f) != 0 ? 1 : 0;
            }
            return left;
        }

        private Node and() throws Unreadable {
            Node left = comparison();
            while (take("&&")) {
                Node a = left;
                Node b = comparison();
                left = f -> a.eval(f) != 0 && b.eval(f) != 0 ? 1 : 0;
            }
            return left;
        }

        private Node comparison() throws Unreadable {
            Node a = sum();
            if (take("<")) {
                Node b = sum();
                return f -> a.eval(f) < b.eval(f) ? 1 : 0;
            } else if (take("<=")) {
                Node b = sum();
                return f -> a.eval(f) <= b.eval(f) ? 1 : 0;
            } else if (take(">")) {
                Node b = sum();
                return f -> a.eval(f) > b.eval(f) ? 1 : 0;
            } else if (take(">=")) {
                Node b = sum();
                return f -> a.eval(f) >= b.eval(f) ? 1 : 0;
            } else if (take("==")) {
                Node b = sum();
                return f -> a.eval(f) == b.eval(f) ? 1 : 0;
            } else if (take("!=")) {
                Node b = sum();
                return f -> a.eval(f) != b.eval(f) ? 1 : 0;
            }
            return a;
        }

        private Node sum() throws Unreadable {
            Node left = product();
            while (true) {
                Node a = left;
                if (take("+")) {
                    Node b = product();
                    left = f -> a.eval(f) + b.eval(f);
                } else if (take("-")) {
                    Node b = product();
                    left = f -> a.eval(f) - b.eval(f);
                } else {
                    return left;
                }
            }
        }

        private Node product() throws Unreadable {
            Node left = unary();
            while (true) {
                Node a = left;
                if (take("*")) {
                    Node b = unary();
                    left = f -> a.eval(f) * b.eval(f);
                } else if (take("/")) {
                    Node b = unary();
                    left = f -> a.eval(f) / b.eval(f);
                } else if (take("%")) {
                    Node b = unary();
                    left = f -> a.eval(f) % b.eval(f);
                } else {
                    return left;
                }
            }
        }

        private Node unary() throws Unreadable {
            if (take("-")) {
                Node a = unary();
                return f -> -a.eval(f);
            }
            if (take("!")) {
                Node a = unary();
                return f -> a.eval(f) == 0 ? 1 : 0;
            }
            if (take("+")) {
                return unary();
            }
            return primary();
        }

        private Node primary() throws Unreadable {
            if (pos >= tokens.size()) {
                throw new Unreadable("has an expression that ends too soon");
            }
            String token = tokens.get(pos++);
            if (token.equals("(")) {
                Node inner = or();
                if (!take(")")) {
                    throw new Unreadable("has an expression with a parenthesis that is not closed");
                }
                return inner;
            }
            char c = token.charAt(0);
            if (Character.isDigit(c) || c == '.') {
                double value = Double.parseDouble(token);
                return f -> value;
            }
            if (!Character.isLetter(c) && c != '_') {
                throw new Unreadable("has an expression Afterglow cannot read near '" + token + "'");
            }
            if (take("(")) {
                return function(token, arguments());
            }
            return name(token);
        }

        /** After the opening parenthesis: the arguments, and the closing one. */
        private List<Node> arguments() throws Unreadable {
            List<Node> arguments = new ArrayList<>();
            if (take(")")) {
                return arguments;
            }
            do {
                arguments.add(or());
            } while (take(","));
            if (!take(")")) {
                throw new Unreadable("has an expression with a parenthesis that is not closed");
            }
            return arguments;
        }

        private Node name(String token) throws Unreadable {
            switch (token) {
                case "pi":
                    return f -> Math.PI;
                case "true":
                    return f -> 1;
                case "false":
                    return f -> 0;
                default:
            }
            int dot = token.indexOf('.');
            String base = dot < 0 ? token : token.substring(0, dot);
            String component = dot < 0 ? "" : token.substring(dot + 1);
            for (int i = definitions.size() - 1; i >= 0; i--) {
                Definition definition = definitions.get(i);
                if (definition.name().equals(base)) {
                    int c = component.isEmpty() ? 0 : "xyzw".indexOf(component) >= 0 ? "xyzw".indexOf(component) : "rgba".indexOf(component);
                    if (component.length() > 1 || c < 0 || c >= definition.components().length
                            || component.isEmpty() && definition.components().length > 1) {
                        throw new Unreadable("reads " + token + ", which is not a single value");
                    }
                    int index = i;
                    return f -> f.values()[index][c];
                }
            }
            ToDoubleFunction<FrameState> reader = UniformLayout.STANDARD.reader(base, component);
            if (reader != null) {
                return f -> reader.applyAsDouble(f.state());
            }
            int liveIndex = live.indexOf(token);
            if (liveIndex >= 0) {
                return f -> f.live()[liveIndex];
            }
            String macro = macros.get(token);
            if (macro != null && !macro.isBlank() && depth < 8) {
                depth++;
                try {
                    Node[] value = new Parser(macro, definitions, macros, live).withDepth(depth).parse("float");
                    return value[0];
                } finally {
                    depth--;
                }
            }
            throw new Unreadable("reads " + token + ", which Afterglow does not provide");
        }

        private Parser withDepth(int depth) {
            this.depth = depth;
            return this;
        }

        private Node function(String name, List<Node> args) throws Unreadable {
            int n = args.size();
            Node a = n > 0 ? args.get(0) : null;
            Node b = n > 1 ? args.get(1) : null;
            Node c = n > 2 ? args.get(2) : null;
            switch (name + "/" + n) {
                case "sin/1": return f -> Math.sin(a.eval(f));
                case "cos/1": return f -> Math.cos(a.eval(f));
                case "tan/1": return f -> Math.tan(a.eval(f));
                case "asin/1": return f -> Math.asin(a.eval(f));
                case "acos/1": return f -> Math.acos(a.eval(f));
                case "atan/1": return f -> Math.atan(a.eval(f));
                case "atan2/2": return f -> Math.atan2(a.eval(f), b.eval(f));
                case "torad/1": return f -> Math.toRadians(a.eval(f));
                case "todeg/1": return f -> Math.toDegrees(a.eval(f));
                case "abs/1": return f -> Math.abs(a.eval(f));
                case "floor/1": return f -> Math.floor(a.eval(f));
                case "ceil/1": return f -> Math.ceil(a.eval(f));
                case "round/1": return f -> Math.round(a.eval(f));
                case "exp/1": return f -> Math.exp(a.eval(f));
                case "log/1": return f -> Math.log(a.eval(f));
                case "sqrt/1": return f -> Math.sqrt(a.eval(f));
                case "signum/1": return f -> Math.signum(a.eval(f));
                case "frac/1": return f -> {
                    double v = a.eval(f);
                    return v - Math.floor(v);
                };
                case "pow/2": return f -> Math.pow(a.eval(f), b.eval(f));
                case "fmod/2": return f -> {
                    double x = a.eval(f);
                    double y = b.eval(f);
                    return x - y * Math.floor(x / y);
                };
                case "random/0": return f -> Math.random();
                case "clamp/3": return f -> Math.max(b.eval(f), Math.min(c.eval(f), a.eval(f)));
                case "between/3": return f -> {
                    double v = a.eval(f);
                    return v >= b.eval(f) && v <= c.eval(f) ? 1 : 0;
                };
                case "equals/3": return f -> Math.abs(a.eval(f) - b.eval(f)) <= c.eval(f) ? 1 : 0;
                default:
            }
            switch (name) {
                case "min":
                case "max":
                    if (n >= 2) {
                        boolean max = name.equals("max");
                        return f -> {
                            double value = a.eval(f);
                            for (int i = 1; i < n; i++) {
                                double other = args.get(i).eval(f);
                                value = max ? Math.max(value, other) : Math.min(value, other);
                            }
                            return value;
                        };
                    }
                    break;
                case "in":
                    if (n >= 2) {
                        return f -> {
                            double value = a.eval(f);
                            for (int i = 1; i < n; i++) {
                                if (args.get(i).eval(f) == value) {
                                    return 1;
                                }
                            }
                            return 0;
                        };
                    }
                    break;
                case "if":
                    // if(condition, value, [condition, value, ...] otherwise)
                    if (n >= 3 && n % 2 == 1) {
                        return f -> {
                            for (int i = 0; i + 1 < n; i += 2) {
                                if (args.get(i).eval(f) != 0) {
                                    return args.get(i + 1).eval(f);
                                }
                            }
                            return args.get(n - 1).eval(f);
                        };
                    }
                    break;
                case "smooth":
                    // smooth([id,] value, [fadeUpTime, [fadeDownTime]]): times in seconds, 1 when not given.
                    if (n >= 1 && n <= 4) {
                        Node value = n == 1 ? a : b;
                        Node up = n >= 3 ? c : f -> 1;
                        Node down = n == 4 ? args.get(3) : up;
                        double[] last = {Double.NaN};
                        return f -> {
                            double target = value.eval(f);
                            last[0] = Double.isNaN(last[0]) ? target : FrameStates.ease((float) last[0], (float) target,
                                f.state().frameTime(), (float) Math.max(up.eval(f), 1e-3), (float) Math.max(down.eval(f), 1e-3));
                            return last[0];
                        };
                    }
                    break;
                default:
                    throw new Unreadable("calls " + name + "(), which Afterglow does not know");
            }
            throw new Unreadable("calls " + name + "() with " + n + " values");
        }
    }
}
