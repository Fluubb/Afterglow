package dev.afterglow.core;

import java.nio.ByteBuffer;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Afterglow's temporal anti-aliasing and upscaling, as two full-screen fragment stages drawn at the window's size.
 * The resolve finds each output pixel's point in this frame's jittered picture, reprojects it by camera motion into
 * last frame's result, clips that history to the colour range around the point (in YCoCg), and blends, each side weighted down by its
 * brightness so HDR highlights stay steady; the result's
 * alpha holds the point's view depth, which the next frame compares to catch disocclusion. The sharpen is a
 * contrast-adaptive sharpen after AMD FidelityFX CAS (MIT licence), done on colour mapped by c / (1 + c) so it works
 * on HDR values. Both read TaauConfig, which writeConfig fills.
 */
public final class TaauShader {
    public static final String CONFIG_BLOCK = "TaauConfig";
    public static final int CONFIG_SIZE = 192;

    private TaauShader() {}

    private static final String CONFIG = """
        layout(std140) uniform TaauConfig {
            mat4 Reproject;
            mat4 ProjectionInverse;
            vec4 Jitter;
            vec4 RenderSize;
            vec4 OutputSize;
            vec4 Params;
        };
        """;

    public static final String RESOLVE_FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        uniform sampler2D CurrentSampler;
        uniform sampler2D DepthSampler;
        uniform sampler2D HandDepthSampler;
        uniform sampler2D HistorySampler;
        """ + CONFIG + """
        layout(location = 0) in vec2 texCoord;
        layout(location = 0) out vec4 fragColor;

        vec3 toYCoCg(vec3 c) {
            return vec3(0.25 * c.r + 0.5 * c.g + 0.25 * c.b, 0.5 * c.r - 0.5 * c.b, -0.25 * c.r + 0.5 * c.g - 0.25 * c.b);
        }

        vec3 fromYCoCg(vec3 c) {
            return vec3(c.x + c.y - c.z, c.x + c.z, c.x - c.y - c.z);
        }

        void main() {
            // This output pixel's point in the jittered picture.
            vec2 uv = texCoord + Jitter.xy;
            float depth = texture(DepthSampler, uv).r;
            // The hand is drawn without jitter and has no history: it is taken as drawn.
            bool hand = abs(texture(HandDepthSampler, texCoord).r - texture(DepthSampler, texCoord).r) > 0.000001;
            if (hand) {
                fragColor = vec4(texture(CurrentSampler, texCoord).rgb, 0.0);
                return;
            }
            vec3 current = texture(CurrentSampler, uv).rgb;
            vec4 ndc = vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
            vec4 view = ProjectionInverse * ndc;
            float viewDepth = -view.z / view.w;

            vec4 previous = Reproject * ndc;
            float weight = Params.x;
            vec2 historyUv = vec2(-1.0);
            if (previous.w > 0.0) {
                historyUv = previous.xy / previous.w * 0.5 + 0.5;
            }
            if (any(lessThan(historyUv, vec2(0.0))) || any(greaterThan(historyUv, vec2(1.0)))) {
                weight = 0.0;
            }
            vec4 history = texture(HistorySampler, clamp(historyUv, 0.0, 1.0));
            // previous is reprojected from NDC, which is divided by this view depth: its w is last depth over this one.
            float previousDepth = previous.w * viewDepth;
            // How much the depth changes over one pixel here. On ground or water seen at a grazing angle near the
            // horizon each pixel row is far nearer than the one above it, so the jitter alone moves the depth by more
            // than the fixed tolerance below: without this, the history there was thrown away every frame and the far
            // edge of water flickered.
            float slope = 0.0;
            for (int i = 0; i < 4; i++) {
                vec2 offset = vec2(i == 0 ? 1.0 : i == 1 ? -1.0 : 0.0, i == 2 ? 1.0 : i == 3 ? -1.0 : 0.0);
                vec2 nuv = uv + offset * RenderSize.zw;
                vec4 nview = ProjectionInverse * vec4(nuv * 2.0 - 1.0, texture(DepthSampler, nuv).r * 2.0 - 1.0, 1.0);
                slope = max(slope, abs(-nview.z / nview.w - viewDepth));
            }
            // The depth of the four texels around the history position, unfiltered: a filtered read would blend
            // foreground and sky at every edge once the camera moves. The history is kept if any of them matches.
            ivec2 size = ivec2(OutputSize.xy);
            ivec2 base = clamp(ivec2(floor(historyUv * OutputSize.xy - 0.5)), ivec2(0), size - 2);
            bool matched = false;
            float tolerance = 0.05 * previousDepth + 0.1 + min(slope, 0.5 * viewDepth) * previous.w;
            for (int i = 0; i < 4; i++) {
                float last = texelFetch(HistorySampler, base + ivec2(i & 1, i >> 1), 0).a;
                matched = matched || abs(last - previousDepth) <= tolerance;
            }
            // Where the picture has not moved nothing can have come into view, and the test means nothing: at the far
            // edge of land against the sky the jitter alone flips a pixel between land and the sky's endless depth.
            // The colour clipping below still keeps things that move (a mob, a door) from leaving ghosts.
            float motion = length((historyUv - texCoord) * OutputSize.xy);
            if (!matched && motion > 0.05) {
                weight = 0.0;
            }

            vec3 m1 = vec3(0.0);
            vec3 m2 = vec3(0.0);
            for (int y = -1; y <= 1; y++) {
                for (int x = -1; x <= 1; x++) {
                    vec3 c = toYCoCg(texture(CurrentSampler, uv + vec2(x, y) * RenderSize.zw).rgb);
                    m1 += c;
                    m2 += c * c;
                }
            }
            vec3 mean = m1 / 9.0;
            // Variance clipping: towards the mean until the history is inside mean +- sigma times gamma. Where the
            // picture is still, the box is wider: a feature about a pixel thin (the far edge of water, a distant
            // fence) falls in or out of the jittered neighbourhood from frame to frame, and a tight box would throw
            // its history away each time and leave it blinking. Where the picture moves, the box is tight so
            // nothing trails.
            float gamma = mix(1.0, 1.75, 1.0 - smoothstep(0.05, 0.5, motion));
            vec3 sigma = sqrt(max(m2 / 9.0 - mean * mean, vec3(0.0))) * gamma;
            vec3 h = toYCoCg(max(history.rgb, vec3(0.0)));
            vec3 d = h - mean;
            vec3 t = abs(d) / max(sigma, vec3(0.00001));
            float m = max(t.x, max(t.y, t.z));
            if (m > 1.0) {
                h = mean + d / m;
            }
            // Blended with weights of 1 / (1 + brightness) (Karis): a very bright pixel, such as a glowing block's
            // texel, does not swamp the blend, so it neither flickers nor rings while the camera moves.
            vec3 c = toYCoCg(current);
            float wc = (1.0 - weight) / (1.0 + c.x);
            float wh = weight / (1.0 + max(h.x, 0.0));
            vec3 resolved = (c * wc + h * wh) / max(wc + wh, 0.00001);
            fragColor = vec4(max(fromYCoCg(resolved), vec3(0.0)), viewDepth);
        }
        """;

    public static final String SHARPEN_FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        uniform sampler2D ResolvedSampler;
        """ + CONFIG + """
        layout(location = 0) in vec2 texCoord;
        layout(location = 0) out vec4 fragColor;

        vec3 tap(vec2 offset) {
            vec3 c = max(texture(ResolvedSampler, texCoord + offset * OutputSize.zw).rgb, vec3(0.0));
            return c / (1.0 + c);
        }

        void main() {
            vec3 c = tap(vec2(0.0));
            vec3 n = tap(vec2(0.0, -1.0));
            vec3 s = tap(vec2(0.0, 1.0));
            vec3 e = tap(vec2(1.0, 0.0));
            vec3 w = tap(vec2(-1.0, 0.0));
            vec3 mn = min(c, min(min(n, s), min(e, w)));
            vec3 mx = max(c, max(max(n, s), max(e, w)));
            vec3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, vec3(0.0001)), 0.0, 1.0));
            vec3 k = -amp / mix(8.0, 5.0, Params.y);
            vec3 t = clamp((c + (n + s + e + w) * k) / (1.0 + 4.0 * k), 0.0, 0.999);
            fragColor = vec4(t / (1.0 - t), 1.0);
        }
        """;

    /**
     * From this frame's jittered legacy NDC (x, y, depth * 2 - 1, 1) to the previous frame's unjittered clip space:
     * previous projection * previous view * (camera moved) * this view's inverse * this projection's inverse.
     */
    public static Matrix4f reprojection(FrameState current, FrameState previous) {
        float dx = current.cameraPosition().x() - previous.cameraPosition().x();
        float dy = current.cameraPosition().y() - previous.cameraPosition().y();
        float dz = current.cameraPosition().z() - previous.cameraPosition().z();
        return new Matrix4f(previous.afterglowUnjitteredProjection())
            .mul(previous.gbufferModelView())
            .translate(dx, dy, dz)
            .mul(current.gbufferModelViewInverse())
            .mul(current.gbufferProjectionInverse());
    }

    /** Fills TaauConfig with absolute puts. historyWeight is 0 when the history resets. */
    public static void writeConfig(ByteBuffer buffer, Matrix4fc reprojection, FrameState current, int outputWidth,
                                   int outputHeight, float historyWeight, float sharpness) {
        float[] m = new float[16];
        reprojection.get(m);
        for (int i = 0; i < 16; i++) {
            buffer.putFloat(i * 4, m[i]);
        }
        current.gbufferProjectionInverse().get(m);
        for (int i = 0; i < 16; i++) {
            buffer.putFloat(64 + i * 4, m[i]);
        }
        float w = current.viewWidth();
        float h = current.viewHeight();
        // The picture moves by half the NDC offset in UV, which is the offset in pixels over the size.
        buffer.putFloat(128, current.afterglowJitter().x() / w).putFloat(132, current.afterglowJitter().y() / h)
            .putFloat(136, 0f).putFloat(140, 0f);
        buffer.putFloat(144, w).putFloat(148, h).putFloat(152, 1f / w).putFloat(156, 1f / h);
        buffer.putFloat(160, outputWidth).putFloat(164, outputHeight).putFloat(168, 1f / outputWidth).putFloat(172, 1f / outputHeight);
        buffer.putFloat(176, historyWeight).putFloat(180, sharpness).putFloat(184, 0f).putFloat(188, 0f);
    }
}
