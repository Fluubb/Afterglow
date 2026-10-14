package dev.afterglow.mod;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.core.PackException;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The game's pipelines as they must be to draw into the level colour texture (see LevelColor): the same in every
 * way, with the colour target that was the main target's format in the level texture's. Built on first use.
 */
public final class FormatVariants {
    private static final Map<RenderPipeline, CompiledRenderPipeline> byOriginal = new IdentityHashMap<>();
    private static final Object NONE = new Object();
    private static final Map<RenderPipeline, Object> failed = new IdentityHashMap<>();
    private static GpuFormat builtFor;

    private FormatVariants() {}

    /** The copy for the current level format, or null to keep the original (nothing to change, or it failed). */
    public static CompiledRenderPipeline get(RenderPipeline original) {
        GpuFormat level = LevelColor.levelFormat();
        GpuFormat main = LevelColor.mainFormat();
        if (level == null || level == main) {
            return null;
        }
        if (builtFor != level) {
            clear();
            builtFor = level;
        }
        CompiledRenderPipeline compiled = byOriginal.get(original);
        if (compiled != null || failed.containsKey(original)) {
            return compiled;
        }
        List<ColorTargetState> states = original.getColorTargetStates();
        ColorTargetState[] copied = new ColorTargetState[states.size()];
        boolean changed = false;
        for (int i = 0; i < copied.length; i++) {
            ColorTargetState state = states.get(i);
            if (state.format() == main) {
                copied[i] = new ColorTargetState(state.blendFunction(), level, state.writeMask());
                changed = true;
            } else {
                copied[i] = state;
            }
        }
        if (!changed) {
            failed.put(original, NONE);
            return null;
        }
        try {
            compiled = PipelineVariants.compile(new PipelineVariants.Variant(original, original.getShaders(),
                original.getBindGroupLayouts(), copied), PipelineVariants.vanillaSource(), "level colour for " + original.getLocation());
            byOriginal.put(original, compiled);
            return compiled;
        } catch (PackException | RuntimeException e) {
            failed.put(original, NONE);
            AfterglowMod.LOGGER.warn("{} could not be built for the {} level colour; it draws as the game builds it: {}",
                original.getLocation(), level, e.getMessage());
            return null;
        }
    }

    /** Releases every copy: on a pack change, and when the level format changes. */
    static void clear() {
        for (CompiledRenderPipeline compiled : byOriginal.values()) {
            if (!compiled.isClosed()) {
                compiled.close();
            }
        }
        byOriginal.clear();
        failed.clear();
        builtFor = null;
    }
}
