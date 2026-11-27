package dev.afterglow.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The work a pack asks Afterglow to do natively, from afterglow.pass.* lines of shaders.properties (after its
 * conditionals): afterglow.pass.taau=true, afterglow.pass.taau.scale (a number or an option macro: 0.5 0.67 0.75 1.0),
 * afterglow.pass.taau.sharpness (0 to 1); and afterglow.blockVolume = CELLS SECTIONS, two of the pack's images the
 * mod fills with the blocks around the camera from the level itself (see BlockVolume). Other loaders ignore these keys.
 *
 * passes are the built-in compute passes the pack asks for (see PassCatalog), each writing one of the pack's images:
 * afterglow.pass.bloom=<on>, .levels (4 5 6), .output=<image>; afterglow.pass.exposure=<on>, .output=<image>;
 * afterglow.pass.cloudground=<on>, .output, .ground, .held, .view=<image>. <on> is true, or the name of an option: a
 * toggle that is on, or a value other than false and 0.
 */
public record NativePasses(boolean taau, double scale, double sharpness, Optional<BlockVolumeRequest> blockVolume,
                           List<String> warnings, List<PassRequest> passes) {
    public static final NativePasses NONE = new NativePasses(false, 1.0, 0.25, Optional.empty(), List.of(), List.of());
    private static final String PASS = "afterglow.pass.";
    private static final String OFF = "; the pass is off";
    private static final Set<Integer> BLOOM_LEVELS = Set.of(4, 5, 6);

    /**
     * A built-in pass the pack asks for: name is one of PassCatalog's, outputImage the pack image it writes,
     * constants the values its SPIR-V is specialised with, by the constant's name, inputs the other images it
     * reads by key, before the pack program it runs just before (null for a pass at a fixed stage).
     */
    public record PassRequest(String name, String outputImage, Map<String, Integer> constants,
                              Map<String, String> inputs, String before) {
        public PassRequest(String name, String outputImage, Map<String, Integer> constants) {
            this(name, outputImage, constants, Map.of());
        }

        public PassRequest(String name, String outputImage, Map<String, Integer> constants,
                           Map<String, String> inputs) {
            this(name, outputImage, constants, inputs, null);
        }
    }
    private static final Set<Double> SCALES = Set.of(0.5, 0.67, 0.75, 1.0);
    private static final String BLOCK_VOLUME = "afterglow.blockVolume";
    /** The cloud march's settings and the values each may take. */
    private static final Map<String, List<Integer>> CLOUD_MARCH_CONSTANTS = Map.of("resolution", List.of(1, 2, 3),
        "quality", List.of(1, 2, 3, 4), "distance", List.of(1000, 2000, 3000, 4000, 6000, 8000, 12000, 16000));
    private static final Map<String, Integer> CLOUD_MARCH_DEFAULTS = Map.of("RESOLUTION", 2, "QUALITY", 2,
        "DISTANCE", 12000, "HORIZON", 0);

    /**
     * The images the mod fills: cellsImage one r16ui texel per block, sectionsImage one r32ui texel per 16x16x16
     * section, the stamp of the section that texel holds now.
     */
    public record BlockVolumeRequest(String cellsImage, String sectionsImage) {}

    public static NativePasses parse(String properties, Map<String, String> macros) {
        return parse(properties, macros, "minecraft:overworld");
    }

    /** dimension is the one the pack is loaded for: the exposure pass meters the Nether and the End differently. */
    public static NativePasses parse(String properties, Map<String, String> macros, String dimension) {
        boolean taau = false;
        Map<String, Map<String, String>> asked = new LinkedHashMap<>();
        String scaleText = null;
        String sharpnessText = null;
        Optional<BlockVolumeRequest> blockVolume = Optional.empty();
        List<String> warnings = new ArrayList<>();
        for (String raw : properties.replace("\r\n", "\n").split("\n")) {
            String line = raw.strip();
            int eq = line.indexOf('=');
            if (eq <= 0 || !line.startsWith("afterglow.")) {
                continue;
            }
            String key = line.substring(0, eq).strip();
            String value = line.substring(eq + 1).strip();
            if (key.equals(BLOCK_VOLUME)) {
                String[] names = value.split("\\s+");
                if (names.length == 2) {
                    blockVolume = Optional.of(new BlockVolumeRequest(names[0], names[1]));
                } else {
                    warnings.add(BLOCK_VOLUME + " = " + value + " needs two image names, the cells and the sections; "
                        + "the mod fills no block volume");
                }
                continue;
            }
            switch (key) {
                case "afterglow.pass.taau" -> taau = value.equals("true");
                case "afterglow.pass.taau.scale" -> scaleText = value;
                case "afterglow.pass.taau.sharpness" -> sharpnessText = value;
                default -> {
                    if (key.startsWith(PASS) && !key.startsWith(PASS + "taau.")) {
                        String rest = key.substring(PASS.length());
                        int dot = rest.indexOf('.');
                        asked.computeIfAbsent(dot < 0 ? rest : rest.substring(0, dot), k -> new LinkedHashMap<>())
                            .put(dot < 0 ? "" : rest.substring(dot + 1), value);
                    }
                }
            }
        }
        List<PassRequest> passes = passes(asked, macros, dimension, warnings);
        if (!taau) {
            return blockVolume.isEmpty() && warnings.isEmpty() && passes.isEmpty() ? NONE
                : new NativePasses(false, NONE.scale(), NONE.sharpness(), blockVolume, List.copyOf(warnings), passes);
        }
        double scale = 1.0;
        if (scaleText != null) {
            Double read = number(scaleText, macros);
            if (read == null || !SCALES.contains(read)) {
                warnings.add("afterglow.pass.taau.scale " + scaleText + " is not one of 0.5 0.67 0.75 1.0; the level is drawn at full size");
            } else {
                scale = read;
            }
        }
        double sharpness = NONE.sharpness();
        if (sharpnessText != null) {
            Double read = number(sharpnessText, macros);
            if (read == null) {
                warnings.add("afterglow.pass.taau.sharpness " + sharpnessText + " is not a number; it is " + sharpness);
            } else {
                sharpness = Math.max(0.0, Math.min(1.0, read));
            }
        }
        return new NativePasses(true, scale, sharpness, blockVolume, List.copyOf(warnings), passes);
    }

    /** The requests among asked (pass name, then key after the name, "" for the switch itself) that can be kept. */
    private static List<PassRequest> passes(Map<String, Map<String, String>> asked, Map<String, String> macros,
                                            String dimension, List<String> warnings) {
        List<PassRequest> passes = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> e : asked.entrySet()) {
            String name = e.getKey();
            Map<String, String> keys = e.getValue();
            if (!PassCatalog.names().contains(name)) {
                warnings.add(PASS + name + " is not a pass Afterglow has (" + String.join(" ",
                    new java.util.TreeSet<>(PassCatalog.names())) + " taau); it is ignored");
                continue;
            }
            if (!on(keys.get(""), macros)) {
                continue;
            }
            if (name.equals(PassCatalog.CLOUD_MARCH) && (dimension.equals("minecraft:the_nether")
                    || dimension.equals("minecraft:the_end") || macros.containsKey("NETHER") || macros.containsKey("END"))) {
                // The overworld's clouds only, as the programs it replaced: quietly off elsewhere.
                continue;
            }
            Map<String, Integer> constants = new LinkedHashMap<>();
            Map<String, String> inputs = new LinkedHashMap<>();
            for (Map.Entry<String, String> k : keys.entrySet()) {
                String key = k.getKey();
                if (key.isEmpty() || key.equals("output") || (name.equals(PassCatalog.CLOUD_MARCH) && key.equals("before"))) {
                    continue;
                }
                if (PassCatalog.inputs(name).contains(key)) {
                    if (!k.getValue().isEmpty()) {
                        inputs.put(key, k.getValue());
                    }
                    continue;
                }
                if (name.equals(PassCatalog.BLOOM) && key.equals("levels")) {
                    Double read = number(k.getValue(), macros);
                    if (read == null || read != Math.rint(read) || !BLOOM_LEVELS.contains(read.intValue())) {
                        warnings.add(PASS + "bloom.levels " + k.getValue() + " is not one of 4 5 6; it is 6");
                    } else {
                        constants.put("LEVELS", read.intValue());
                    }
                } else if (name.equals(PassCatalog.CLOUD_MARCH) && key.equals("horizon")) {
                    // The far surface (the pack's HORIZON): true or an option, as a pass's own switch is.
                    constants.put("HORIZON", on(k.getValue(), macros) ? 1 : 0);
                } else if (name.equals(PassCatalog.CLOUD_MARCH) && CLOUD_MARCH_CONSTANTS.containsKey(key)) {
                    Double read = number(k.getValue(), macros);
                    List<Integer> allowed = CLOUD_MARCH_CONSTANTS.get(key);
                    String constant = key.equals("resolution") ? "RESOLUTION" : key.equals("quality") ? "QUALITY" : "DISTANCE";
                    if (read == null || read != Math.rint(read) || !allowed.contains(read.intValue())) {
                        warnings.add(PASS + name + "." + key + " " + k.getValue() + " is not one of "
                            + String.join(" ", allowed.stream().map(String::valueOf).toList()) + "; it is "
                            + CLOUD_MARCH_DEFAULTS.get(constant));
                    } else {
                        constants.put(constant, read.intValue());
                    }
                } else {
                    warnings.add(PASS + name + "." + key + " is not a setting of that pass; it is ignored");
                }
            }
            String output = keys.get("output");
            if (output == null || output.isEmpty()) {
                warnings.add(PASS + name + ".output is missing: it names the image the pass writes" + OFF);
                continue;
            }
            List<String> missing = PassCatalog.inputs(name).stream().filter(key -> !inputs.containsKey(key)).toList();
            if (!missing.isEmpty()) {
                warnings.add(PASS + name + "." + missing.get(0) + " is missing: it names an image the pass reads" + OFF);
                continue;
            }
            String before = keys.get("before");
            if (name.equals(PassCatalog.CLOUD_MARCH) && (before == null || before.isEmpty())) {
                warnings.add(PASS + name + ".before is missing: it names the program the pass runs before" + OFF);
                continue;
            }
            if (name.equals(PassCatalog.BLOOM)) {
                constants.putIfAbsent("LEVELS", 6);
            } else if (name.equals(PassCatalog.EXPOSURE)) {
                constants.put("DIMENSION", dimension.equals("minecraft:the_nether") || macros.containsKey("NETHER") ? 1
                    : dimension.equals("minecraft:the_end") || macros.containsKey("END") ? 2 : 0);
            }
            if (name.equals(PassCatalog.CLOUD_MARCH)) {
                CLOUD_MARCH_DEFAULTS.forEach(constants::putIfAbsent);
            }
            passes.add(new PassRequest(name, output, Map.copyOf(constants), Map.copyOf(inputs),
                name.equals(PassCatalog.CLOUD_MARCH) ? before : null));
        }
        return List.copyOf(passes);
    }

    /** Whether a pass's switch is on: true, or an option that is defined and neither false nor 0. */
    private static boolean on(String value, Map<String, String> macros) {
        if (value == null) {
            return false;
        }
        if (value.equals("true")) {
            return true;
        }
        String macro = macros.get(value);
        return macro != null && !macro.equals("false") && !macro.equals("0");
    }

    /**
     * These passes with the block volume kept only if the pack declares both its images as the mod fills them: the
     * cells a 3D r16ui image with every size a multiple of 16, the sections a 3D r32ui image of the cells' size over
     * 16, neither cleared each frame. Without any of the pack's images here the request goes quietly: the images are
     * warned about on their own.
     */
    /** These passes without the requests named in refused (the device could not make them); quietly. */
    public NativePasses withoutPasses(java.util.Set<String> refused) {
        if (refused.isEmpty() || passes.stream().noneMatch(p -> refused.contains(p.name()))) {
            return this;
        }
        return new NativePasses(taau, scale, sharpness, blockVolume, warnings,
            passes.stream().filter(p -> !refused.contains(p.name())).toList());
    }

    public NativePasses checkedAgainst(ImageDirectives images) {
        return checkedVolume(images).checkedPasses(images);
    }

    /**
     * These passes with each built-in pass kept only if the pack declares its output image in the shape the pass
     * writes (PassCatalog.outputProblem). Without any of the pack's images they all go quietly.
     */
    private NativePasses checkedPasses(ImageDirectives images) {
        if (passes.isEmpty()) {
            return this;
        }
        List<PassRequest> kept = new ArrayList<>();
        List<String> more = new ArrayList<>(warnings);
        for (PassRequest request : passes) {
            if (images.images().isEmpty()) {
                continue;
            }
            Optional<ImageDirectives.Image> image = images.images().stream()
                .filter(i -> i.name().equals(request.outputImage())).findFirst();
            String key = PASS + request.name() + ".output: ";
            if (image.isEmpty()) {
                more.add(key + "the pack declares no image." + request.outputImage() + OFF);
                continue;
            }
            String problem = PassCatalog.outputProblem(request.name(), image.get(), request.constants());
            if (problem != null) {
                more.add(key + "image." + request.outputImage() + " " + problem + OFF);
                continue;
            }
            String inputProblem = null;
            for (Map.Entry<String, String> input : request.inputs().entrySet()) {
                String inputKey = PASS + request.name() + "." + input.getKey() + ": ";
                Optional<ImageDirectives.Image> read = images.images().stream()
                    .filter(i -> i.name().equals(input.getValue())).findFirst();
                if (read.isEmpty()) {
                    inputProblem = inputKey + "the pack declares no image." + input.getValue() + OFF;
                } else {
                    String why = PassCatalog.inputProblem(request.name(), input.getKey(), read.get(),
                        request.constants());
                    if (why != null) {
                        inputProblem = inputKey + "image." + input.getValue() + " " + why + OFF;
                    }
                }
                if (inputProblem != null) {
                    break;
                }
            }
            if (inputProblem != null) {
                more.add(inputProblem);
                continue;
            }
            kept.add(request);
        }
        return new NativePasses(taau, scale, sharpness, blockVolume, List.copyOf(more), List.copyOf(kept));
    }

    private NativePasses checkedVolume(ImageDirectives images) {
        if (blockVolume.isEmpty()) {
            return this;
        }
        if (images.images().isEmpty()) {
            return without(null);
        }
        BlockVolumeRequest request = blockVolume.get();
        Optional<ImageDirectives.Image> cells = images.images().stream()
            .filter(i -> i.name().equals(request.cellsImage())).findFirst();
        Optional<ImageDirectives.Image> sections = images.images().stream()
            .filter(i -> i.name().equals(request.sectionsImage())).findFirst();
        String why = BLOCK_VOLUME + ": ";
        if (cells.isEmpty() || sections.isEmpty()) {
            return without(why + "the pack declares no image." + (cells.isEmpty() ? request.cellsImage()
                : request.sectionsImage()));
        }
        ImageDirectives.Image c = cells.get();
        ImageDirectives.Image s = sections.get();
        if (c.dimensions() != 3 || c.relative() || c.format() != ImageFormat.R16UI || c.clear()) {
            return without(why + "image." + c.name() + " must be a 3D r16ui image that is not cleared");
        }
        if (c.width() % 16 != 0 || c.height() % 16 != 0 || c.depth() % 16 != 0) {
            return without(why + "image." + c.name() + " must have every size a multiple of 16");
        }
        if (s.dimensions() != 3 || s.relative() || s.format() != ImageFormat.R32UI || s.clear()
                || s.width() != c.width() / 16 || s.height() != c.height() / 16 || s.depth() != c.depth() / 16) {
            return without(why + "image." + s.name() + " must be a 3D r32ui image, not cleared, of " + c.width() / 16
                + " " + c.height() / 16 + " " + c.depth() / 16);
        }
        return this;
    }

    private NativePasses without(String warning) {
        List<String> more = new ArrayList<>(warnings);
        if (warning != null) {
            more.add(warning + "; the mod fills no block volume");
        }
        return new NativePasses(taau, scale, sharpness, Optional.empty(), List.copyOf(more), passes);
    }

    private static Double number(String text, Map<String, String> macros) {
        String value = macros.getOrDefault(text, text);
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
