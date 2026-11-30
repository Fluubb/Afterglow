package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShadowSettingsTest {
    static ShadowSettings parse(List<String> warnings, String... sources) throws PackException {
        return ShadowSettings.parse(List.of(sources), warnings);
    }

    @Test
    void defaultsWhenThePackSetsNothing() throws Exception {
        List<String> warnings = new ArrayList<>();
        ShadowSettings s = parse(warnings, "void main() {}\n");
        assertEquals(ShadowSettings.DEFAULT, s);
        assertEquals(1024, s.resolution());
        assertEquals(160f, s.distance());
        assertEquals(0f, s.sunPathRotation());
        assertEquals(2f, s.intervalSize());
        assertEquals(-1f, s.distanceRenderMul());
        assertFalse(s.hardwareFiltering());
        assertEquals(BufferFormat.RGBA8_UNORM, s.color0Format());
        assertEquals(160f, s.renderDistance());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void readsEveryConstant() throws Exception {
        ShadowSettings s = parse(new ArrayList<>(), """
            const int shadowMapResolution = 2048;
            const float shadowDistance = 192.0;
            const float sunPathRotation = -40.0;
            const float shadowIntervalSize = 4.0;
            const float shadowDistanceRenderMul = 0.5;
            const bool shadowHardwareFiltering = true;
            const int shadowcolor0Format = RGBA16F;
            const int shadowcolor1Format = RGB8;
            """);
        assertEquals(new ShadowSettings(2048, 192f, -40f, 4f, 0.5f, true, BufferFormat.RGBA16_FLOAT, BufferFormat.RGBA8_UNORM), s);
        assertEquals(96f, s.renderDistance());
    }

    @Test
    void commentsAndSuffixesDoNotGetInTheWay() throws Exception {
        ShadowSettings s = parse(new ArrayList<>(),
            "const float shadowDistance = 192.0f; //[64.0 80.0 192.0]\nconst int shadowMapResolution = 4096 ; // [1024 4096]\n");
        assertEquals(192f, s.distance());
        assertEquals(4096, s.resolution());
    }

    @Test
    void aValueThatIsNotALiteralWarnsAndKeepsTheDefault() throws Exception {
        List<String> warnings = new ArrayList<>();
        ShadowSettings s = parse(warnings, "const float shadowDistance = BASE * 2.0;\n");
        assertEquals(160f, s.distance());
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("shadowDistance") && warnings.get(0).contains("BASE * 2.0"), warnings.get(0));
    }

    @Test
    void theFirstSourceWinsAndADifferentLaterValueWarns() throws Exception {
        List<String> warnings = new ArrayList<>();
        ShadowSettings s = parse(warnings, "const float shadowDistance = 96.0;\n",
            "const float shadowDistance = 96.0;\n", "const float shadowDistance = 128.0;\n");
        assertEquals(96f, s.distance());
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("shadowDistance") && warnings.get(0).contains("128"), warnings.get(0));
    }

    @Test
    void aResolutionAboveTheLargestMapIsDrawnAtTheLargest() throws Exception {
        List<String> warnings = new ArrayList<>();
        assertEquals(8192, parse(warnings, "const int shadowMapResolution = 12288;\n").resolution());
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("12288") && warnings.get(0).contains("8192"), warnings.get(0));
    }

    @Test
    void aBadResolutionIsAPackError() {
        for (String value : List.of("0", "-1024", "1024.5")) {
            PackException e = assertThrows(PackException.class,
                () -> parse(new ArrayList<>(), "const int shadowMapResolution = " + value + ";\n"));
            assertTrue(e.getMessage().contains("shadowMapResolution") && e.getMessage().contains(value), e.getMessage());
        }
    }

    @Test
    void anUnknownShadowColourFormatIsAPackError() {
        PackException e = assertThrows(PackException.class,
            () -> parse(new ArrayList<>(), "const int shadowcolor0Format = RGBA7;\n"));
        assertTrue(e.getMessage().contains("RGBA7"), e.getMessage());
    }

    @Test
    void commentedOutConstantsAreNotRead() throws Exception {
        List<String> warnings = new ArrayList<>();
        ShadowSettings s = parse(warnings, """
            // const int shadowMapResolution = 3000;
            const int shadowMapResolution = 2048;
            /* const float shadowDistance = 64.0; */
            const float shadowDistance = 192.0;
            /*
            const float sunPathRotation = 77.0;
            */
            """);
        assertEquals(2048, s.resolution());
        assertEquals(192f, s.distance());
        assertEquals(0f, s.sunPathRotation());
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void bufferFormatsAreReadFromBlockCommentsWherePacksDeclareThem() throws Exception {
        ShadowSettings s = parse(new ArrayList<>(), """
            /*
            const int shadowcolor0Format = RGBA16F;
            */
            // const int shadowcolor1Format = RGBA16F;
            """);
        assertEquals(BufferFormat.RGBA16_FLOAT, s.color0Format());
        assertEquals(BufferFormat.RGBA8_UNORM, s.color1Format());
    }

    @Test
    void aCommentInsideTheDeclarationDoesNotGetInTheWay() throws Exception {
        List<String> warnings = new ArrayList<>();
        ShadowSettings s = parse(warnings, "const float sunPathRotation = -40.0 /* tilt */;");
        assertEquals(-40f, s.sunPathRotation());
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void aResolutionNeedNotBeAPowerOfTwo() throws Exception {
        List<String> warnings = new ArrayList<>();
        assertEquals(1536, parse(warnings, "const int shadowMapResolution = 1536;").resolution());
        assertEquals(3072, parse(warnings, "const int shadowMapResolution = 3072;").resolution());
        assertEquals(8192, parse(warnings, "const int shadowMapResolution = 8192;").resolution());
        assertTrue(warnings.isEmpty(), warnings.toString());
    }
}
