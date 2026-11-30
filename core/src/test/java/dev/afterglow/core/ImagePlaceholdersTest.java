package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 3D samplers a pack declares but does not make here read as zero, as unbound ones do on Iris. */
class ImagePlaceholdersTest {
    static final ImageDirectives OWN = new ImageDirectives(List.of(new ImageDirectives.Image(0, "made", "madeSampler",
        ImageFormat.RGBA8, true, false, 2, 4, 4, 1, 1f, 1f)), List.of());

    @Test
    void anUnmadeSampledSamplerGetsAPlaceholder() {
        List<String> warnings = new ArrayList<>();
        ImageDirectives d = OWN.withPlaceholders(List.of("""
            #define TEX texClouds
            uniform sampler3D floodfillSampler, floodfillSamplerCopy;
            uniform usampler3D voxelSampler;
            uniform sampler3D TEX;
            uniform sampler2D madeSampler;
            uniform sampler3D colortex6;
            void main() {
                vec4 a = texture3D(floodfillSampler, vec3(0.5)) + texture( floodfillSamplerCopy , vec3(0.5));
                uvec4 b = texture(voxelSampler, vec3(0.5));
                vec4 c = textureLod(TEX, vec3(0.5), 0.0);
            }
            """), warnings);
        List<String> names = d.images().stream().map(i -> i.sampler()).toList();
        assertEquals(List.of("madeSampler", "floodfillSampler", "floodfillSamplerCopy", "voxelSampler", "texClouds"), names);
        assertEquals(3, d.images().get(1).dimensions());
        assertTrue(d.images().get(1).clear());
        assertEquals(ImageFormat.R32UI, d.images().get(3).format());
        assertEquals(4, warnings.size(), warnings.toString());
    }

    @Test
    void nothingThatCouldBeReadOrWrittenOutOfBoundsGetsOne() {
        // No robust image access: imageLoad/imageStore, texelFetch or a function given the sampler could leave its texel.
        List<String> warnings = new ArrayList<>();
        ImageDirectives d = OWN.withPlaceholders(List.of("""
            layout(r16ui) uniform readonly uimage2D imgLocalBlockMask;
            uniform sampler3D fetched;
            uniform sampler3D passed;
            vec4 get(sampler3D s) { return texture(s, vec3(0.0)); }
            void main() {
                uint m = imageLoad(imgLocalBlockMask, ivec2(0)).r;
                vec4 a = texelFetch(fetched, ivec3(0), 0) + get(passed);
            }
            """), warnings);
        assertSame(OWN, d);
        assertEquals(List.of(), warnings);
    }
}
