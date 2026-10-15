package dev.afterglow.mod;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.afterglow.core.RenderStage;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.SharedConstants;

/** The macros a pack may test to learn about the game, the operating system and the graphics card. */
final class StandardMacros {
    private StandardMacros() {}

    static Map<String, String> build(AfterglowConfig config, boolean customImages) {
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_VERSION", String.valueOf(versionNumber(SharedConstants.getCurrentVersion().name())));
        macros.put("MC_GL_VERSION", "450");
        macros.put("MC_GLSL_VERSION", "450");
        macros.put("MC_RENDER_QUALITY", "1.0");
        macros.put("MC_SHADOW_QUALITY", "1.0");

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        macros.put(os.contains("win") ? "MC_OS_WINDOWS" : os.contains("mac") ? "MC_OS_MAC"
            : os.contains("nux") || os.contains("nix") ? "MC_OS_LINUX" : "MC_OS_OTHER", "");

        for (String macro : vendorMacros(RenderSystem.getDevice().getDeviceInfo().vendorName())) {
            macros.put(macro, "");
        }

        macros.putAll(RenderStage.macros());
        GameReadings.biomeNumbers().forEach((name, number) -> macros.put("BIOME_" + name, String.valueOf(number)));

        if (customImages) {
            macros.put(dev.afterglow.core.IrisFeatures.CUSTOM_IMAGES, "");
        }

        config.undefines.forEach(macros::remove);
        macros.putAll(config.defines);
        return macros;
    }

    /** The vendor macros for a device's vendor name. "ATI" must be a word: "Intel Corporation" contains "ati". */
    static List<String> vendorMacros(String vendorName) {
        String vendor = vendorName.toLowerCase(Locale.ROOT);
        if (vendor.contains("nvidia")) {
            return List.of("MC_GL_VENDOR_NVIDIA");
        }
        if (vendor.contains("intel")) {
            return List.of("MC_GL_VENDOR_INTEL");
        }
        if (vendor.contains("amd") || vendor.contains("advanced micro devices") || vendor.matches(".*\\bati\\b.*")) {
            return List.of("MC_GL_VENDOR_AMD", "MC_GL_VENDOR_ATI");
        }
        return List.of("MC_GL_VENDOR_OTHER");
    }

    /** "26.3" -> 260300, "26.3.1" -> 260301, as OptiFine numbers versions; 0 if the name is not a version. */
    static int versionNumber(String name) {
        String[] parts = name.split("[^0-9]+");
        int[] n = new int[3];
        int count = 0;
        for (String part : parts) {
            if (!part.isEmpty() && count < 3) {
                try {
                    n[count++] = Integer.parseInt(part);
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return count == 0 ? 0 : n[0] * 10000 + n[1] * 100 + n[2];
    }
}
