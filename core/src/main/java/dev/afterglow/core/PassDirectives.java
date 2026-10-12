package dev.afterglow.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record PassDirectives(int[] drawBuffers, Map<Integer, BufferFormat> formats) {
    private static final Pattern DRAWBUFFERS = Pattern.compile("/\\*\\s*DRAWBUFFERS:\\s*([0-9A-Za-z]+)\\s*\\*/");
    private static final Pattern RENDERTARGETS = Pattern.compile("/\\*\\s*RENDERTARGETS:\\s*([0-9,\\s]+?)\\s*\\*/");
    private static final Pattern FORMAT = Pattern.compile("const\\s+int\\s+(\\w+)Format\\s*=\\s*(\\w+)\\s*;");

    private static final Pattern MIPMAP = Pattern.compile("const\\s+bool\\s+(\\w+)MipmapEnabled\\s*=\\s*true\\s*;");

    /**
     * The colour buffers a program asks to read with mipmaps (const bool colortex0MipmapEnabled = true;), in rising
     * order. The smaller levels are made from the buffer just before that program runs.
     */
    public static int[] mipmapped(String source) {
        Set<Integer> buffers = new java.util.TreeSet<>();
        Matcher m = MIPMAP.matcher(source);
        while (m.find()) {
            int buffer = SamplerNames.resolve(m.group(1));
            if (buffer >= 0 && buffer < SamplerNames.COLOR_BUFFERS) {
                buffers.add(buffer);
            }
        }
        return buffers.stream().mapToInt(Integer::intValue).toArray();
    }

    public static PassDirectives parse(String source) throws PackException {
        int[] buffers = {0};

        String drawBuffers = last(DRAWBUFFERS, source);
        if (drawBuffers != null) {
            buffers = new int[drawBuffers.length()];
            for (int i = 0; i < buffers.length; i++) {
                buffers[i] = index(String.valueOf(drawBuffers.charAt(i)));
            }
        }
        String renderTargets = last(RENDERTARGETS, source);
        if (renderTargets != null) {
            String[] parts = renderTargets.split(",");
            buffers = new int[parts.length];
            for (int i = 0; i < parts.length; i++) {
                buffers[i] = index(parts[i].trim());
            }
        }
        Set<Integer> seen = new HashSet<>();
        for (int buffer : buffers) {
            if (!seen.add(buffer)) {
                throw new PackException("colour buffer " + buffer + " is listed twice in the draw buffers", null, 0);
            }
        }

        Map<Integer, BufferFormat> formats = new HashMap<>();
        Matcher m = FORMAT.matcher(source);
        while (m.find()) {
            int buffer = SamplerNames.resolve(m.group(1));
            if (buffer < 0) {
                continue;
            }
            Optional<BufferFormat> format = BufferFormat.byLegacyName(m.group(2));
            if (format.isEmpty()) {
                throw new PackException("unknown buffer format " + m.group(2) + " for " + m.group(1), null, 0);
            }
            formats.put(buffer, format.get());
        }
        return new PassDirectives(buffers, Map.copyOf(formats));
    }

    private static String last(Pattern pattern, String source) {
        Matcher m = pattern.matcher(source);
        String found = null;
        while (m.find()) {
            found = m.group(1);
        }
        return found;
    }

    private static int index(String text) throws PackException {
        try {
            int value = Integer.parseInt(text);
            if (value >= 0 && value < SamplerNames.COLOR_BUFFERS) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // reported below
        }
        throw new PackException("draw buffer '" + text + "' is not in the range 0 to " + (SamplerNames.COLOR_BUFFERS - 1), null, 0);
    }
}
