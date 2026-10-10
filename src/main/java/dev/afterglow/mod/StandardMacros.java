package dev.afterglow.mod;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.SharedConstants;

/** The macros a pack may test to learn about the game, the operating system and the graphics card. */
final class StandardMacros {
    private StandardMacros() {}

    static Map<String, String> build(AfterglowConfig config) {
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_VERSION", String.valueOf(versionNumber(SharedConstants.getCurrentVersion().name())));
        macros.put("MC_GL_VERSION", "450");
        macros.put("MC_GLSL_VERSION", "450");
        macros.put("MC_RENDER_QUALITY", "1.0");
        macros.put("MC_SHADOW_QUALITY", "1.0");

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        macros.put(os.contains("win") ? "MC_OS_WINDOWS" : os.contains("mac") ? "MC_OS_MAC"
            : os.contains("nux") || os.contains("nix") ? "MC_OS_LINUX" : "MC_OS_OTHER", "");

        String vendor = RenderSystem.getDevice().getDeviceInfo().vendorName().toLowerCase(Locale.ROOT);
        if (vendor.contains("nvidia")) {
            macros.put("MC_GL_VENDOR_NVIDIA", "");
        } else if (vendor.contains("amd") || vendor.contains("ati")) {
            macros.put("MC_GL_VENDOR_AMD", "");
            macros.put("MC_GL_VENDOR_ATI", "");
        } else if (vendor.contains("intel")) {
            macros.put("MC_GL_VENDOR_INTEL", "");
        } else {
            macros.put("MC_GL_VENDOR_OTHER", "");
        }

        config.undefines.forEach(macros::remove);
        macros.putAll(config.defines);
        return macros;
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
