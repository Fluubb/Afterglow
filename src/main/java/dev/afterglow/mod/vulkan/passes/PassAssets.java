package dev.afterglow.mod.vulkan.passes;

import java.io.IOException;

/** Where the built passes are read from: index.json, and <pass>/<entry>[.<variant>].spv and .json. */
public interface PassAssets {
    /** The file at this path under the passes folder, or null when there is none. */
    byte[] read(String path) throws IOException;
}
