package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The work a pack asks Afterglow to do natively, from afterglow.pass.* lines of shaders.properties (after its
 * conditionals): afterglow.pass.taau=true, afterglow.pass.taau.scale (a number or an option macro: 0.5 0.67 0.75 1.0),
 * afterglow.pass.taau.sharpness (0 to 1); and afterglow.blockVolume = CELLS SECTIONS, two of the pack's images the
 * mod fills with the blocks around the camera from the level itself (see BlockVolume). Other loaders ignore these keys.
 */
public record NativePasses(boolean taau, double scale, double sharpness, Optional<BlockVolumeRequest> blockVolume,
                           List<String> warnings) {
    public static final NativePasses NONE = new NativePasses(false, 1.0, 0.25, Optional.empty(), List.of());
    private static final Set<Double> SCALES = Set.of(0.5, 0.67, 0.75, 1.0);
    private static final String BLOCK_VOLUME = "afterglow.blockVolume";

    /**
     * The images the mod fills: cellsImage one r16ui texel per block, sectionsImage one r32ui texel per 16x16x16
     * section, the stamp of the section that texel holds now.
     */
    public record BlockVolumeRequest(String cellsImage, String sectionsImage) {}

    public static NativePasses parse(String properties, Map<String, String> macros) {
        boolean taau = false;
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
                default -> { }
            }
        }
        if (!taau) {
            return blockVolume.isEmpty() && warnings.isEmpty() ? NONE
                : new NativePasses(false, NONE.scale(), NONE.sharpness(), blockVolume, List.copyOf(warnings));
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
        return new NativePasses(true, scale, sharpness, blockVolume, List.copyOf(warnings));
    }

    /**
     * These passes with the block volume kept only if the pack declares both its images as the mod fills them: the
     * cells a 3D r16ui image with every size a multiple of 16, the sections a 3D r32ui image of the cells' size over
     * 16, neither cleared each frame. Without any of the pack's images here the request goes quietly: the images are
     * warned about on their own.
     */
    public NativePasses checkedAgainst(ImageDirectives images) {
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
        return new NativePasses(taau, scale, sharpness, Optional.empty(), List.copyOf(more));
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
