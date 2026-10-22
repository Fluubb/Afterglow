package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NativePassesTest {
    @Test
    void nothingAskedIsNone() {
        assertEquals(NativePasses.NONE, NativePasses.parse("sun=true\n", Map.of()));
    }

    @Test
    void readsTaauScaleAndSharpness() {
        NativePasses p = NativePasses.parse("""
            afterglow.pass.taau=true
            afterglow.pass.taau.scale=0.67
            afterglow.pass.taau.sharpness=0.5
            """, Map.of());
        assertTrue(p.taau());
        assertEquals(0.67, p.scale());
        assertEquals(0.5, p.sharpness());
        assertEquals(List.of(), p.warnings());
    }

    @Test
    void scaleMayNameAnOptionMacro() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=RENDER_SCALE\n",
            Map.of("RENDER_SCALE", "0.5"));
        assertEquals(0.5, p.scale());
    }

    @Test
    void scaleWithoutTaauIsIgnored() {
        assertEquals(1.0, NativePasses.parse("afterglow.pass.taau.scale=0.5\n", Map.of()).scale());
    }

    @Test
    void unknownScaleIsAWarningAndFullSize() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=0.3\n", Map.of());
        assertEquals(1.0, p.scale());
        assertEquals(1, p.warnings().size());
    }

    @Test
    void macroThatIsNotANumberIsAWarning() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=STYLE\n",
            Map.of("STYLE", "fancy"));
        assertEquals(1.0, p.scale());
        assertEquals(1, p.warnings().size());
    }

    @Test
    void sharpnessIsClamped() {
        assertEquals(1.0, NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.sharpness=3\n", Map.of()).sharpness());
    }

    @Test
    void readsABlockVolumeRequest() {
        NativePasses p = NativePasses.parse("afterglow.blockVolume = blocks_img sections_img\n", Map.of());
        assertEquals(java.util.Optional.of(new NativePasses.BlockVolumeRequest("blocks_img", "sections_img")),
            p.blockVolume());
        assertFalse(p.taau(), "a block volume alone asks for no TAAU");
        assertEquals(List.of(), p.warnings());
    }

    @Test
    void aBlockVolumeNeedsTwoNames() {
        NativePasses p = NativePasses.parse("afterglow.blockVolume = blocks_img\n", Map.of());
        assertTrue(p.blockVolume().isEmpty());
        assertEquals(1, p.warnings().size());
        assertTrue(p.warnings().get(0).contains("afterglow.blockVolume"), p.warnings().get(0));
    }

    private static final String SECTIONS =
        "image.sections_img = sections_sampler red_integer r32ui unsigned_int false false 8 4 8\n";

    private static NativePasses checked(String images) throws PackException {
        return NativePasses.parse("afterglow.blockVolume = blocks_img sections_img\n", Map.of())
            .checkedAgainst(ImageDirectives.parse(images));
    }

    private static String blocks(String format, boolean clear, String sizes) {
        return "image.blocks_img = blocks_sampler red_integer " + format + " unsigned_short " + clear + " false "
            + sizes + "\n";
    }

    @Test
    void aBlockVolumeMustMatchItsImages() throws PackException {
        NativePasses good = checked(blocks("r16ui", false, "128 64 128") + SECTIONS);
        assertTrue(good.blockVolume().isPresent());
        assertEquals(List.of(), good.warnings());

        NativePasses odd = checked(blocks("r16ui", false, "120 64 128") + SECTIONS);
        assertTrue(odd.blockVolume().isEmpty());
        assertTrue(odd.warnings().stream().anyMatch(w -> w.contains("multiple of 16")), odd.warnings().toString());

        NativePasses wrongSections = checked(blocks("r16ui", false, "128 64 128")
            + "image.sections_img = sections_sampler red_integer r32ui unsigned_int false false 8 8 8\n");
        assertTrue(wrongSections.blockVolume().isEmpty());
        assertEquals(1, wrongSections.warnings().size());

        NativePasses wrongFormat = checked(blocks("r8ui", false, "128 64 128") + SECTIONS);
        assertTrue(wrongFormat.blockVolume().isEmpty());
        assertEquals(1, wrongFormat.warnings().size());

        NativePasses cleared = checked(blocks("r16ui", true, "128 64 128") + SECTIONS);
        assertTrue(cleared.blockVolume().isEmpty(), "a volume cleared every frame would lose what was filled");

        NativePasses missing = checked(SECTIONS);
        assertTrue(missing.blockVolume().isEmpty());
        assertEquals(1, missing.warnings().size());
    }

    @Test
    void aBlockVolumeWithoutThePacksImagesIsDroppedQuietly() {
        NativePasses p = NativePasses.parse("afterglow.blockVolume = blocks_img sections_img\n", Map.of())
            .checkedAgainst(ImageDirectives.NONE);
        assertTrue(p.blockVolume().isEmpty());
        assertEquals(List.of(), p.warnings(), "the images are warned about on their own");
    }
}
