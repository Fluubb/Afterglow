package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class PassManifestTest {
    private static final String DOWNSAMPLE = """
        {"entry":"downsample","workgroup":[8,8,1],
         "bindings":[{"binding":0,"name":"frame","kind":"uniform_buffer"},
                     {"binding":1,"name":"source","kind":"sampled_texture"},
                     {"binding":2,"name":"target","kind":"storage_image"}],
         "constants":[{"id":0,"name":"LEVELS","default":6}],
         "pushConstantSize":16,
         "capabilities":["GroupNonUniformArithmetic"],
         "frame":[{"name":"viewSize","offset":0,"size":16}]}
        """;

    @Test
    void parsesEveryField() throws PackException {
        PassManifest m = PassManifest.parse(DOWNSAMPLE);
        assertEquals("downsample", m.entry());
        assertArrayEquals(new int[] {8, 8, 1}, m.workgroupSize());
        assertEquals(List.of(
            new PassManifest.Binding(0, "frame", PassManifest.Kind.UNIFORM_BUFFER),
            new PassManifest.Binding(1, "source", PassManifest.Kind.SAMPLED_TEXTURE),
            new PassManifest.Binding(2, "target", PassManifest.Kind.STORAGE_IMAGE)), m.bindings());
        assertEquals(List.of(new PassManifest.SpecConstant(0, "LEVELS", 6)), m.constants());
        assertEquals(16, m.pushConstantSize());
        assertEquals(List.of("GroupNonUniformArithmetic"), m.capabilities());
        assertEquals(List.of(new PassManifest.Member("viewSize", 0, 16)), m.frame());
        assertEquals(PassManifest.Kind.STORAGE_IMAGE, m.binding("target").orElseThrow().kind());
    }

    @Test
    void bindingZeroMustBeTheFrameBlock() {
        PackException e = assertThrows(PackException.class, () -> PassManifest.parse(DOWNSAMPLE
            .replace("{\"binding\":0,\"name\":\"frame\",\"kind\":\"uniform_buffer\"}",
                "{\"binding\":0,\"name\":\"frame\",\"kind\":\"sampled_texture\"}")));
        assertTrue(e.getMessage().contains("binding 0"), e.getMessage());
        assertTrue(e.getMessage().contains("frame"), e.getMessage());
    }

    @Test
    void unknownKindNamesTheBinding() {
        PackException e = assertThrows(PackException.class, () -> PassManifest.parse(DOWNSAMPLE
            .replace("\"name\":\"target\",\"kind\":\"storage_image\"", "\"name\":\"target\",\"kind\":\"acceleration_structure\"")));
        assertTrue(e.getMessage().contains("target"), e.getMessage());
        assertTrue(e.getMessage().contains("acceleration_structure"), e.getMessage());
    }

    @Test
    void duplicateBindingIsRejected() {
        PackException e = assertThrows(PackException.class, () -> PassManifest.parse(DOWNSAMPLE
            .replace("{\"binding\":2,", "{\"binding\":1,")));
        assertTrue(e.getMessage().contains("binding 1"), e.getMessage());
    }
}
