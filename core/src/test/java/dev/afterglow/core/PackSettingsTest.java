package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackSettingsTest {
    @Test
    void nothingDeclaredHidesNothing() {
        PackSettings s = PackSettings.parse("texture.noise=tex/noise.png\nblend.gbuffers_water=off\n");
        assertEquals(new PackSettings(false, false, false, false, false, false, List.of()), s);
        assertTrue(s.entityShadows(false) && s.entityShadows(true));
        assertEquals(s, PackSettings.NONE);
    }

    @Test
    void theThreeSettings() {
        PackSettings s = PackSettings.parse("clouds=off\r\nsun = false\n  moon=false  \n");
        assertTrue(s.cloudsOff() && s.sunOff() && s.moonOff());
        assertTrue(s.warnings().isEmpty());
        PackSettings on = PackSettings.parse("clouds=default\nsun=true\nmoon=true\n");
        assertFalse(on.cloudsOff() || on.sunOff() || on.moonOff());
        assertTrue(on.warnings().isEmpty());
    }

    @Test
    void entityShadowSettings() {
        PackSettings none = PackSettings.parse("shadowEntities = false\nshadowBlockEntities=false\n");
        assertTrue(none.entityShadowsOff() && none.blockEntityShadowsOff());
        assertFalse(none.entityShadows(false) || none.entityShadows(true));
        PackSettings player = PackSettings.parse("shadowEntities=false\nshadowPlayer=true\n");
        assertFalse(player.entityShadows(false));
        assertTrue(player.entityShadows(true));
        assertFalse(player.blockEntityShadowsOff());
        assertTrue(player.warnings().isEmpty());
    }

    @Test
    void aCloudStyleIsIgnoredWithAWarning() {
        PackSettings s = PackSettings.parse("clouds=fancy\n");
        assertFalse(s.cloudsOff());
        assertEquals(List.of("shaders.properties:1: clouds=fancy is not supported; the game's cloud setting stays"), s.warnings());
        assertEquals(1, PackSettings.parse("clouds=fast\n").warnings().size());
    }

    @Test
    void anUnknownValueIsIgnoredWithAWarning() {
        PackSettings s = PackSettings.parse("\nsun=maybe\nclouds=none\n");
        assertFalse(s.sunOff() || s.cloudsOff());
        assertEquals(List.of("shaders.properties:2: sun 'maybe' is not 'true' or 'false'; ignored",
            "shaders.properties:3: clouds 'none' is not 'off', 'fast', 'fancy' or 'default'; ignored"), s.warnings());
    }

    @Test
    void aLineBehindAConditionalCountsOnlyWhenLive(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/final.fsh"),
            "uniform sampler2D colortex0;\nvarying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(colortex0, texcoord); }\n");
        Files.writeString(tmp.resolve("shaders/shaders.properties"),
            "#ifdef NEVER_DEFINED\nclouds=off\n#endif\nmoon=false\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertFalse(pack.settings().cloudsOff());
            assertTrue(pack.settings().moonOff());
        }
    }
}
