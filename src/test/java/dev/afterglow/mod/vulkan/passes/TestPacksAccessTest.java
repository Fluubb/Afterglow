package dev.afterglow.mod.vulkan.passes;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler;
import dev.afterglow.core.TestPacks;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The mod's tests compile the built-in pack through core's shared test helpers, as core's own tests do. */
class TestPacksAccessTest {
    @Test
    void theModsTestsCompileTheBuiltinPack() throws Exception {
        PackCompiler.CompiledPack pack = TestPacks.compile(TestPacks.builtinRoot(), "minecraft:overworld", Map.of());
        assertFalse(pack.programs().isEmpty(), "the built-in pack has full-screen programs");
    }
}
