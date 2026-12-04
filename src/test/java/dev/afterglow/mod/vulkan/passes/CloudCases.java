package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.vulkan.VK10.*;

import dev.afterglow.core.CustomUniforms;
import dev.afterglow.core.FrameState;
import dev.afterglow.core.GameValues;
import dev.afterglow.core.ImageDirectives;
import dev.afterglow.core.PackCompiler;
import dev.afterglow.core.PackException;
import dev.afterglow.core.TestPacks;
import dev.afterglow.core.UniformLayout;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector2i;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * The cloud march's test cases: the options of each, a synthetic frame (camera, sun, matrices) frame after frame, a
 * synthetic depth buffer and ground map, and a Run that owns one side's images and steps it through frames. The same
 * case gives both sides (the pack's GLSL and the native pass) exactly the same input.
 */
final class CloudCases {
    private CloudCases() {}

    /** The render: odd sizes on purpose, small so llvmpipe stays quick. */
    static final int WIDTH = 67;
    static final int HEIGHT = 41;
    static final float FAR_PLANE = 512f;
    static final Vector3f START = new Vector3f(0.5f, 100f, 0.5f);

    /**
     * One case: Cloud Resolution, Cloud Quality, Mountain Clouds, thunder, the time of day (worldTime), Cumulus
     * Distance, Far Horizon, the clusters the keeper would have left in cloud_cluster_now_img, the camera's height at
     * the start, Wisps, and rain (rainStrength is the larger of rain and thunder, as a storm always rains).
     */
    record Case(String name, int resolution, int quality, float mountain, float thunder, int worldTime, int distance,
                boolean horizon, ClusterField clusters, float cameraY, float wisps, float rain,
                Map<String, String> more) {
        /** At the pack's default distance, with the far surface and a mixed sky of clusters, the camera at y 100. */
        Case(String name, int resolution, int quality, float mountain, float thunder, int worldTime) {
            this(name, resolution, quality, mountain, thunder, worldTime, 12000, true, ClusterField.MIXED, START.y,
                1f, 0f, Map.of());
        }

        /** As the short form, with its own Wisps and rain. */
        static Case wisps(String name, int resolution, int quality, float mountain, float thunder, float wisps,
                          float rain, ClusterField clusters) {
            return new Case(name, resolution, quality, mountain, thunder, 6000, 12000, true, clusters, START.y, wisps,
                rain, Map.of());
        }

        /** A Half or Full case at noon with no mountain cloud, with its own clusters, distance, horizon and height. */
        static Case at(String name, int resolution, int quality, ClusterField clusters, int distance, boolean horizon,
                       float cameraY) {
            return new Case(name, resolution, quality, 0f, 0f, 6000, distance, horizon, clusters, cameraY, 1f, 0f,
                Map.of());
        }

        /** A Half Medium case at noon with no mountain cloud, under a day's weather locked to type (Weather Variety Full). */
        static Case weather(String name, int type) {
            return new Case(name, 2, 2, 0f, 0f, 6000, 12000, true, ClusterField.MIXED, START.y, 1f, 0f,
                Map.of("WEATHER_LOCK", String.valueOf(type), "WEATHER_VARIETY", "2"));
        }

        Map<String, String> options() {
            Map<String, String> o = new LinkedHashMap<>();
            o.put("CLOUDS", "4");
            o.put("CLOUD_RESOLUTION", String.valueOf(resolution));
            o.put("CLOUD_QUALITY", String.valueOf(quality));
            o.put("MOUNTAIN_CLOUDS", mountain == 0f ? "0.0" : "1.0");
            o.put("CUMULUS_DISTANCE", String.valueOf(distance));
            o.put("FAR_HORIZON", String.valueOf(horizon));
            // Read live, as agWisps.x: the pack's custom uniform gives it to both sides' frame.
            o.put("WISPS", String.valueOf(wisps));
            // Not read by the clouds; off so the test makes none of their large images.
            o.put("COLORED_LIGHT", "0");
            o.put("REFLECTIONS", "0");
            // The cloud base through the day off (one height all day, as before it existed), so the cases keep their
            // meaning; the base-on cases turn it on in more.
            o.put("CLOUD_BASE_RISE", "0.0");
            o.putAll(more);
            return o;
        }

        int step() {
            return resolution == 1 ? 4 : resolution == 3 ? 1 : 2;
        }
    }

    /**
     * The clusters as the pack's keeper (shadowcomp3) leaves them in cloud_cluster_own_img (shadowcomp4 then lends the
     * giants' shares into cloud_cluster_now_img, which both sides read): rgba16f, 64 x 64, in the
     * window's order (texel = cell - clusterBase(), the camera's cell at 32, 32). Per texel r towers, g cover,
     * b size times towers, a the top's scale; an empty cell is (0, 0, 0, 1). Synthetic, and the same bytes on both
     * sides: the keeper itself is not under test here.
     */
    enum ClusterField {
        /** Empty cells, puffs and towers by a hash; towers over the camera's cell and the next one ahead (+x). */
        MIXED,
        /** As MIXED, with giants (size 20) three and five cells ahead, in view within 12000 blocks. */
        GIANTS,
        /** As GIANTS, with a giant over the camera's own cell. */
        GIANT_OVERHEAD,
        /** As GIANTS, with a giant two cells ahead (+x) as well. */
        GIANT_NEAR,
        /** One giant three cells ahead (+x), as GIANTS's first, and nothing else: for the anvil's place. */
        LONE_GIANT,
        /** As GIANTS, then wholly different (another salt) from frame 4 on: the keeper reseeding after a jump. */
        RESEEDED,
        /**
         * Not synthetic: the pack's own keeper (shadowcomp3) runs before each frame, seeding the sky by the rules of
         * the options (Cloud Coverage, Near and Far Clouds, Tower Amount, the weather) on the first. For pictures
         * (rendersViews), not for checks: both sides read what it leaves.
         */
        KEEPER;

        /** The frame from which the field is the reseeded one, or -1. */
        int reseedAt() {
            return this == RESEEDED ? 4 : -1;
        }

        ByteBuffer texels(int salt) {
            int n = 64;
            if (this == KEEPER) {
                ByteBuffer empty = ByteBuffer.allocate(n * n * 8).order(ByteOrder.nativeOrder());
                for (int i = 0; i < n * n; i++) {
                    empty.putShort((i * 4 + 3) * 2, Float.floatToFloat16(1f));
                }
                return empty;
            }
            ByteBuffer out = ByteBuffer.allocate(n * n * 8).order(ByteOrder.nativeOrder());
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < n; i++) {
                    float[] t = cell(i - n / 2, j - n / 2, salt);
                    for (int c = 0; c < 4; c++) {
                        out.putShort(((j * n + i) * 4 + c) * 2, Float.floatToFloat16(t[c]));
                    }
                }
            }
            return out;
        }

        /** LONE_GIANT's texels with a giant of this size (LONE_GIANT's is 20). */
        static ByteBuffer loneGiant(float size) {
            ByteBuffer out = LONE_GIANT.texels(0);
            int i = (64 / 2) * 64 + 64 / 2 + 3;
            out.putShort((i * 4 + 2) * 2, Float.floatToFloat16(size));
            return out;
        }

        /** The cell dx, dz cells from the camera's. */
        float[] cell(int dx, int dz, int salt) {
            float[] giant = {1f, 1f, 20f, 1f};
            if (this == LONE_GIANT) {
                return dx == 3 && dz == 0 ? giant : new float[] {0f, 0f, 0f, 1f};
            }
            if (this == GIANT_OVERHEAD && dx == 0 && dz == 0) {
                return giant;
            }
            if (this == GIANT_NEAR && dx == 2 && dz == 0) {
                return giant;
            }
            if (this != MIXED && salt == 0 && ((dx == 3 && dz == 0) || (dx == 5 && dz == 1))) {
                return giant;
            }
            if (this != MIXED && salt != 0 && ((dx == 4 && dz == -1) || (dx == 2 && dz == 0))) {
                return giant;
            }
            if (dz == 0 && (dx == 0 || dx == 1)) {
                return new float[] {1f, 0.9f, 1.5f, 0.95f};
            }
            float h = hash(dx, dz, salt);
            if (h < 0.35f) {
                return new float[] {0f, 0f, 0f, 1f};
            }
            if (h < 0.65f) {
                return new float[] {0f, 0.55f + 0.45f * hash(dz, dx, salt + 1), 0f, 1f};
            }
            return new float[] {1f, 0.85f, 1.5f, 0.9f};
        }

        static float hash(int x, int z, int salt) {
            int h = x * 374761393 + z * 668265263 + salt * 982451653;
            h = (h ^ (h >>> 13)) * 1274126177;
            return ((h ^ (h >>> 16)) & 0xffffff) / (float) 0x1000000;
        }
    }

    static final String[] RESOLUTION_NAMES = {"", "quarter", "half", "full"};
    static final String[] QUALITY_NAMES = {"", "low", "medium", "high", "ultra"};

    /**
     * Every case: each Cloud Resolution and Cloud Quality at noon with the mountain cloud, four more at Half Medium,
     * the giants' (one with Anvils 0, two for the anvils, one at Giant Form 0, one on a thin day), the wisps' (none, strong in thunder, strong in rain, strong
     * at Full Ultra and on the giants), and an overcast day.
     */
    static List<Case> all() {
        List<Case> cases = new ArrayList<>();
        for (int r = 1; r <= 3; r++) {
            for (int q = 1; q <= 4; q++) {
                cases.add(new Case(RESOLUTION_NAMES[r] + "-" + QUALITY_NAMES[q] + "-noon", r, q, 1f, 0f, 6000));
            }
        }
        cases.add(new Case("half-medium-noon-no-mountain", 2, 2, 0f, 0f, 6000));
        cases.add(new Case("half-medium-thunder", 2, 2, 0f, 0.8f, 6000));
        cases.add(new Case("half-medium-dawn-no-mountain", 2, 2, 0f, 0f, 23500));
        cases.add(new Case("half-medium-dawn", 2, 2, 1f, 0f, 23500));
        cases.add(Case.at("half-medium-noon-no-horizon", 2, 2, ClusterField.MIXED, 12000, false, START.y));
        cases.add(Case.at("half-high-giants", 2, 3, ClusterField.GIANTS, 12000, true, START.y));
        cases.add(Case.at("full-ultra-giants", 3, 4, ClusterField.GIANTS, 12000, true, START.y));
        // Anvils 0: the giants grow to their full size, as before the tropopause (every other case caps them).
        cases.add(new Case("half-high-giants-anvils0", 2, 3, 0f, 0f, 6000, 12000, true, ClusterField.GIANTS, START.y,
            1f, 0f, Map.of("ANVILS", "0.0")));
        // Giant Form 0: the giants as before the storm towers (every other case draws them as towers), and the towers
        // on a thin day (Weather Variety Full, Clear locked: the giants keep their cover).
        cases.add(new Case("half-high-giants-form0", 2, 3, 0f, 0f, 9000, 12000, true, ClusterField.GIANTS, START.y,
            1f, 0f, Map.of("GIANT_FORM", "0.0")));
        cases.add(new Case("half-high-giants-thin-day", 2, 3, 0f, 0f, 9000, 12000, true, ClusterField.GIANTS,
            START.y, 1f, 0f, Map.of("WEATHER_LOCK", "1", "WEATHER_VARIETY", "2")));
        // The giants' anvils in the afternoon, and thicker in a thunderstorm.
        cases.add(new Case("anvils-high", 2, 3, 0f, 0f, 9000, 12000, true, ClusterField.GIANTS, START.y, 1f, 0f,
            Map.of()));
        cases.add(new Case("anvils-thunder", 2, 3, 0f, 1f, 9000, 12000, true, ClusterField.GIANTS, START.y, 1f, 0f,
            Map.of()));
        cases.add(Case.at("full-ultra-16000", 3, 4, ClusterField.GIANTS, 16000, true, START.y));
        cases.add(Case.at("high-camera", 2, 3, ClusterField.GIANTS, 12000, true, 300f));
        cases.add(Case.at("inside-giant", 2, 3, ClusterField.GIANT_OVERHEAD, 12000, true, 900f));
        cases.add(Case.at("half-high-clusters-reseeded", 2, 3, ClusterField.RESEEDED, 12000, true, START.y));
        cases.add(Case.wisps("half-medium-noon-wisps0", 2, 2, 1f, 0f, 0f, 0f, ClusterField.MIXED));
        cases.add(Case.wisps("half-medium-thunder-wisps2", 2, 2, 0f, 0.8f, 2f, 0f, ClusterField.MIXED));
        cases.add(Case.wisps("half-medium-rain-wisps2", 2, 2, 0f, 0f, 2f, 1f, ClusterField.MIXED));
        cases.add(Case.wisps("full-ultra-noon-wisps2", 3, 4, 1f, 0f, 2f, 0f, ClusterField.MIXED));
        cases.add(Case.wisps("full-ultra-giants-wisps2", 3, 4, 0f, 0f, 2f, 0f, ClusterField.GIANTS));
        // The cloud base through the day (agCloudBase) on: at noon (+29.7 blocks) and in a storm (rain 0.8: +4.1).
        cases.add(new Case("half-medium-noon-base", 2, 2, 1f, 0f, 6000, 12000, true, ClusterField.MIXED, START.y, 1f,
            0f, Map.of("CLOUD_BASE_RISE", "1.0")));
        cases.add(new Case("half-medium-thunder-base", 2, 2, 0f, 0.8f, 6000, 12000, true, ClusterField.MIXED, START.y,
            1f, 0f, Map.of("CLOUD_BASE_RISE", "1.0")));
        // The day's weather on the sky's colour (agSkyWeather): overcast greys it and its haze turns it milky.
        cases.add(Case.weather("half-medium-overcast", 7));
        return cases;
    }

    static Case find(String name) {
        return all().stream().filter(c -> c.name().equals(name)).findFirst().orElseThrow();
    }

    /** How the camera moves over the frames of a run. */
    enum Path {
        /** Stays where it is. */
        STILL,
        /** 0.7 blocks a frame along +z. */
        MOVING,
        /** 40 blocks along +x in one frame, then still: the history starts again. */
        JUMP
    }

    /** Where the camera looks: along +x, 10 degrees up. */
    static final Matrix4f VIEW = new Matrix4f().lookAlong(new Vector3f(1f, (float) Math.tan(Math.toRadians(10)), 0f)
        .normalize(), new Vector3f(0f, 1f, 0f));
    static final Matrix4f PROJECTION = new Matrix4f().perspective((float) Math.toRadians(70), (float) WIDTH / HEIGHT,
        0.05f, FAR_PLANE);

    /**
     * The frame a run draws: its size, where the camera looks, and whether the synthetic land (hill, ground, near
     * block; depth(), made for SYNTHETIC's size and camera only) is in it or only sky. The cases use SYNTHETIC;
     * CloudMarchDeviceTest's views draw larger frames of sky to look at.
     */
    record View(int width, int height, Matrix4f view, Matrix4f projection, boolean land) {
        static final View SYNTHETIC = new View(WIDTH, HEIGHT, VIEW, PROJECTION, true);

        /** A frame of sky only, width x height, the camera looking along +x, pitch degrees up (70 degrees tall). */
        static View sky(int width, int height, float pitch) {
            return sky(width, height, pitch, 70f);
        }

        /** As sky, fov degrees tall. */
        static View sky(int width, int height, float pitch, float fov) {
            return new View(width, height, new Matrix4f().lookAlong(new Vector3f(1f,
                    (float) Math.tan(Math.toRadians(pitch)), 0f).normalize(), new Vector3f(0f, 1f, 0f)),
                new Matrix4f().perspective((float) Math.toRadians(fov), (float) width / height, 0.05f, FAR_PLANE),
                false);
        }
    }

    /** The frame state of a case's frame: the camera at camera, last frame's at previous. */
    static FrameState frame(Case c, int index, Vector3f camera, Vector3f previous) {
        return frame(c, View.SYNTHETIC, index, camera, previous);
    }

    /** As above, for a run drawing frame v. */
    static FrameState frame(Case c, View v, int index, Vector3f camera, Vector3f previous) {
        float sunAngle = (c.worldTime() / 24000f) % 1f;
        double theta = 2 * Math.PI * sunAngle;
        double tilt = Math.toRadians(-25);
        Vector3f sunWorld = new Vector3f((float) Math.cos(theta), (float) (Math.sin(theta) * Math.cos(tilt)),
            (float) (Math.sin(theta) * Math.sin(tilt))).mul(100f);
        Vector3f sun = v.view().transformDirection(new Vector3f(sunWorld));
        Vector3f moon = new Vector3f(sun).negate();
        Vector3f up = v.view().transformDirection(new Vector3f(0f, 100f, 0f));
        Vector3f shadowLight = sunWorld.y > 0 ? sun : moon;
        Matrix4f view = new Matrix4f(v.view());
        Matrix4f viewInverse = new Matrix4f(v.view()).invert();
        Matrix4f projection = new Matrix4f(v.projection());
        Matrix4f projectionInverse = new Matrix4f(v.projection()).invert();
        Matrix4f identity = new Matrix4f();
        float rain = Math.max(c.rain(), c.thunder());
        GameValues game = new GameValues(0f, 0f, 0f, 0, biome("MEADOW"), 0.5f, 1, 1024, 512, 0, 0, 0, 0, c.thunder());
        return new FrameState(v.width(), v.height(), (float) v.width() / v.height(), 0.05f, 256f, index, 0.05f,
            index * 0.05f,
            c.worldTime(), 3, rain, rain * 0.5f, 0, camera.y, sunAngle,
            new Vector3f(camera), new Vector3f(previous), sun, moon, shadowLight, up,
            new Vector3f(0.7f, 0.8f, 1f), new Vector3f(0.5f, 0.7f, 1f),
            view, viewInverse, new Matrix4f(view), projection, projectionInverse, new Matrix4f(projection),
            0f, 256f, 1f, 192f, new Vector2i(0, 240), new Vector2f(0f, 240f), rain, 1f, 1f, 0f, 0.05f,
            identity, identity, identity, identity, 1f, 0f, 1f, 0f, identity, identity, new Vector2f(),
            new Matrix4f(projection), 1000.0 + index * 0.05, game);
    }

    static int biome(String name) {
        return Integer.parseInt(TestPacks.builtinMacros().get("BIOME_" + name));
    }

    /** The view-space direction through the middle of render texel (x, y), as the pack's programs work it out. */
    static Vector3f viewDirection(int x, int y) {
        return viewDirection(View.SYNTHETIC, x, y);
    }

    /** As above, in frame v. */
    static Vector3f viewDirection(View v, int x, int y) {
        Vector4f ndc = new Vector4f((x + 0.5f) / v.width() * 2f - 1f, (y + 0.5f) / v.height() * 2f - 1f, 1f, 1f);
        new Matrix4f(v.projection()).invert().transform(ndc);
        return new Vector3f(ndc.x / ndc.w, ndc.y / ndc.w, ndc.z / ndc.w).normalize();
    }

    /** The first texel of the block of near land (4 x 4 render texels, so it covers a whole block at any resolution). */
    static final int NEAR_X = 8;
    static final int NEAR_Y = 20;

    /**
     * The depth buffer (r32f, as depthtex0 reads): sky above the horizon, ground below it (the camera 20 blocks above
     * it), a hill 120 blocks off over the left half whose edge crosses the middle, and a 4 x 4 block of land 3 blocks
     * off.
     */
    static ByteBuffer depth() {
        return depth(View.SYNTHETIC);
    }

    /** The depth buffer of frame v: as above with its land, else sky (1) everywhere. */
    static ByteBuffer depth(View v) {
        ByteBuffer out = ByteBuffer.allocate(v.width() * v.height() * 4).order(ByteOrder.nativeOrder());
        if (!v.land()) {
            for (int i = 0; i < v.width() * v.height(); i++) {
                out.putFloat(i * 4, 1f);
            }
            return out;
        }
        Matrix4f inverseView = new Matrix4f(VIEW).invert();
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                Vector3f dir = viewDirection(x, y);
                Vector3f world = inverseView.transformDirection(new Vector3f(dir));
                float distance = -1f;
                if (world.y < -0.02f) {
                    distance = Math.min(400f, 20f / -world.y);
                }
                if (x < WIDTH / 2 && world.y < 0.12f) {
                    distance = distance < 0f ? 120f : Math.min(distance, 120f);
                }
                if (x >= NEAR_X && x < NEAR_X + 4 && y >= NEAR_Y && y < NEAR_Y + 4) {
                    distance = 3f;
                }
                float depth = 1f;
                if (distance > 0f) {
                    Vector4f clip = new Vector4f(dir.x * distance, dir.y * distance, dir.z * distance, 1f);
                    PROJECTION.transform(clip);
                    depth = clip.z / clip.w * 0.5f + 0.5f;
                }
                out.putFloat((y * WIDTH + x) * 4, depth);
            }
        }
        return out;
    }

    /** The smooth ground map (r32f 128 x 128, height + 64): a mountain 32 blocks ahead of the start, 230 high. */
    static ByteBuffer smoothGround() {
        int n = 128;
        ByteBuffer out = ByteBuffer.allocate(n * n * 4).order(ByteOrder.nativeOrder());
        for (int z = 0; z < n; z++) {
            for (int x = 0; x < n; x++) {
                int dx = Math.floorMod(x - 8 + 64, n) - 64;
                int dz = Math.floorMod(z + 64, n) - 64;
                double bump = 90.0 * Math.exp(-(dx * dx + dz * dz) / 40.0);
                out.putFloat((z * n + x) * 4, (float) (64 + 70 + bump));
            }
        }
        return out;
    }

    /** The pack's noise texture as rgba8, row by row from the top, as the game uploads it. */
    static ByteBuffer noiseTexture(int[] size) throws Exception {
        BufferedImage image = ImageIO.read(TestPacks.builtinRoot().resolve("shaders/textures/cloud_noise.png").toFile());
        size[0] = image.getWidth();
        size[1] = image.getHeight();
        ByteBuffer out = ByteBuffer.allocate(size[0] * size[1] * 4);
        for (int y = 0; y < size[1]; y++) {
            for (int x = 0; x < size[0]; x++) {
                int argb = image.getRGB(x, y);
                out.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
            }
        }
        return out.flip();
    }

    /** The Vulkan format of a pack image, for the images this test makes. */
    static int format(ImageDirectives.Image image) {
        return switch (image.format()) {
            case RGBA8 -> VK_FORMAT_R8G8B8A8_UNORM;
            case RGBA16F -> VK_FORMAT_R16G16B16A16_SFLOAT;
            case RGBA32F -> VK_FORMAT_R32G32B32A32_SFLOAT;
            case R32F -> VK_FORMAT_R32_SFLOAT;
            case R32UI -> VK_FORMAT_R32_UINT;
            default -> throw new IllegalArgumentException(image.name() + " is " + image.format());
        };
    }

    /** One side's run of a case: its images, its frame state from frame to frame, and the camera's path. */
    static final class Run implements AutoCloseable {
        final VulkanHarness vulkan;
        final Case c;
        final PackCompiler.CompiledPack pack;
        final Map<String, PassImage> images = new LinkedHashMap<>();
        final PassImage depth;
        final PassImage noise;
        final PassBuffer uniforms;
        final List<PackComputeReference.Program> programs = new ArrayList<>();
        /** The pack's cluster keeper, run before deferred1 each frame with ClusterField.KEEPER. */
        PackComputeReference.Program keeper;
        /** The pack's shadowcomp4, which lends the giants' shares into the image the clouds read, after the keeper. */
        PackComputeReference.Program lender;
        /** The pack-look programs (src/passfixtures/cloudlook), made by look() only: the sky and clouds, the finish. */
        PackComputeReference.Program compose;
        PackComputeReference.Program finish;
        final long linear;
        int frameIndex;
        final Vector3f camera;
        /** The frame this run draws. */
        final View view;
        float[] custom = new float[CustomUniforms.SLOTS * 4];
        FrameState state;

        private Run(VulkanHarness vulkan, Case c, View view, Map<String, String> moreOptions) throws Exception {
            this(vulkan, c, view, moreOptions, false);
        }

        private Run(VulkanHarness vulkan, Case c, View view, Map<String, String> moreOptions, boolean look)
                throws Exception {
            this.vulkan = vulkan;
            this.c = c;
            this.view = view;
            this.camera = new Vector3f(START.x, c.cameraY(), START.z);
            Map<String, String> options = new LinkedHashMap<>(c.options());
            options.putAll(moreOptions);
            this.pack = look ? PackComputeReference.compileBuiltinWithLook(options)
                : PackComputeReference.compileBuiltinWithFixtures(options);
            PassDevice device = vulkan.passDevice(Set.of());
            for (ImageDirectives.Image image : pack.images().images()) {
                if (!image.name().startsWith("cloud_")) {
                    continue;
                }
                int[] size = image.size(view.width(), view.height());
                PassImage[] made = new PassImage[1];
                vulkan.run(commands -> made[0] = new PassImage(device, commands, image.name(), format(image), size[0],
                    size[1], size[2]));
                images.put(image.name(), made[0]);
            }
            PassImage[] made = new PassImage[2];
            int[] noiseSize = new int[2];
            ByteBuffer noiseBytes = noiseTexture(noiseSize);
            vulkan.run(commands -> {
                made[0] = new PassImage(device, commands, "depthtex0", VK_FORMAT_R32_SFLOAT, view.width(),
                    view.height());
                made[1] = new PassImage(device, commands, "noisetex", VK_FORMAT_R8G8B8A8_UNORM, noiseSize[0], noiseSize[1]);
            });
            depth = made[0];
            noise = made[1];
            vulkan.upload(depth, depth(view));
            vulkan.upload(noise, noiseBytes);
            if (images.containsKey("cloud_cluster_now_img")) {
                clusters(c.clusters().texels(0));
            }
            if (images.containsKey("cloud_smooth_img")) {
                vulkan.upload(images.get("cloud_smooth_img"), smoothGround());
            }
            if (images.containsKey("cloud_held_img")) {
                // The held map (rgba32f): its height in r, as the cloudground pass keeps it; the band reads only r.
                ByteBuffer smooth = smoothGround();
                ByteBuffer held = ByteBuffer.allocate(smooth.capacity() * 4).order(ByteOrder.nativeOrder());
                for (int i = 0; i < smooth.capacity() / 4; i++) {
                    held.putFloat(i * 16, smooth.getFloat(i * 4) - 64f);
                }
                vulkan.upload(images.get("cloud_held_img"), held);
            }
            uniforms = new PassBuffer(device, "uniforms", UniformLayout.STANDARD.size(), false, true);
            linear = vulkan.sampler(VK_FILTER_LINEAR, VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
            state = frame(c, view, 0, camera, camera);
        }

        /**
         * Puts the clusters as the keeper would leave them (rgba16f, 64 x 64) into the run's cluster image: the keeper's
         * own (lend() then makes the one the clouds read), or, in a pack without it, the one the clouds read.
         */
        void clusters(ByteBuffer texels) throws PackException {
            PassImage own = images.get("cloud_cluster_own_img");
            vulkan.upload(own != null ? own : images.get("cloud_cluster_now_img"), texels);
        }

        /**
         * Runs the pack's shadowcomp4 with these custom uniforms (Giant Form among them), so the image the clouds read
         * holds the giants' shares as that Giant Form lends them; leaves the run's uniforms written with them.
         */
        void lend(float[] customValues) throws PackException {
            if (lender == null) {
                return;
            }
            UniformLayout.STANDARD.write(state, uniforms.mapped());
            UniformLayout.STANDARD.writeViewSize(uniforms.mapped(), view.width(), view.height());
            UniformLayout.STANDARD.writeCustom(customValues, uniforms.mapped());
            uniforms.flush();
            vulkan.run(commands -> {
                lender.dispatch(commands, uniforms, textures(), images, linear, view.width(), view.height());
                SpirvPasses.barrier(commands);
            });
        }

        /** The pack's own programs: shadowcomp1 bakes the noise volume, then deferred1_a and deferred1_b each frame. */
        static Run reference(VulkanHarness vulkan, Case c) throws Exception {
            return reference(vulkan, c, View.SYNTHETIC, Map.of());
        }

        /** As above, drawing frame view, with moreOptions laid over the case's pack options. */
        static Run reference(VulkanHarness vulkan, Case c, View view, Map<String, String> moreOptions)
                throws Exception {
            return reference(new Run(vulkan, c, view, moreOptions));
        }

        /**
         * As reference, with the pack-look programs loaded too (compose, then finish), for pictures of the clouds over
         * the pack's own sky, finished as final does (CloudMarchDeviceTest.PackLook).
         */
        static Run look(VulkanHarness vulkan, Case c, View view, Map<String, String> moreOptions) throws Exception {
            Run run = reference(new Run(vulkan, c, view, moreOptions, true));
            try {
                for (PackCompiler.ComputeProgram p : run.pack.passComputePrograms().get("deferred2")) {
                    PackComputeReference.Program loaded = PackComputeReference.load(vulkan, p, run.pack.images());
                    if (p.name().equals("deferred2_a")) {
                        run.compose = loaded;
                    } else {
                        run.finish = loaded;
                    }
                }
                if (run.compose == null || run.finish == null) {
                    throw new IllegalStateException("the pack-look programs did not compile into the pack");
                }
            } catch (Exception | Error e) {
                run.close();
                throw e;
            }
            return run;
        }

        private static Run reference(Run run) throws Exception {
            Case c = run.c;
            VulkanHarness vulkan = run.vulkan;
            try {
                PackCompiler.ComputeProgram bake = run.pack.computePrograms().stream()
                    .filter(p -> p.name().equals("shadowcomp1")).findFirst().orElseThrow();
                try (PackComputeReference.Program program = PackComputeReference.load(vulkan, bake, run.pack.images())) {
                    run.writeUniforms();
                    vulkan.run(commands -> program.dispatch(commands, run.uniforms, run.textures(), run.images,
                        run.linear, run.view.width(), run.view.height()));
                }
                if (c.clusters() == ClusterField.KEEPER) {
                    PackCompiler.ComputeProgram keep = run.pack.computePrograms().stream()
                        .filter(p -> p.name().equals("shadowcomp3")).findFirst().orElseThrow();
                    run.keeper = PackComputeReference.load(vulkan, keep, run.pack.images());
                }
                PackCompiler.ComputeProgram lend = run.pack.computePrograms().stream()
                    .filter(p -> p.name().equals("shadowcomp4")).findFirst().orElse(null);
                if (lend != null) {
                    run.lender = PackComputeReference.load(vulkan, lend, run.pack.images());
                    run.custom = run.pack.customUniforms().evaluate(run.state);
                    run.lend(run.custom);
                }
                for (PackCompiler.ComputeProgram p : run.pack.passComputePrograms().get("deferred1")) {
                    run.programs.add(PackComputeReference.load(vulkan, p, run.pack.images()));
                }
            } catch (Exception | Error e) {
                run.close();
                throw e;
            }
            return run;
        }

        Map<String, Descriptor.Sampled> textures() {
            return Map.of("depthtex0", new Descriptor.Sampled(depth.view(),
                    vulkan.sampler(VK_FILTER_NEAREST, VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)),
                "noisetex", new Descriptor.Sampled(noise.view(), vulkan.repeatSampler()));
        }

        void writeUniforms() {
            ByteBuffer block = uniforms.mapped();
            UniformLayout.STANDARD.write(state, block);
            UniformLayout.STANDARD.writeViewSize(block, view.width(), view.height());
            UniformLayout.STANDARD.writeCustom(custom, block);
            uniforms.flush();
        }

        /** What a test does after each frame's programs, before the next frame: frame is the one just run. */
        interface AfterFrame {
            void after(int frame) throws Exception;
        }

        /** Runs n frames, the camera following path; the custom uniforms are the pack's, evaluated each frame. */
        void frames(int n, Path path) throws Exception {
            frames(n, path, frame -> {});
        }

        /** As above, calling after once each frame has run. */
        void frames(int n, Path path, AfterFrame after) throws Exception {
            for (int i = 0; i < n; i++) {
                Vector3f previous = new Vector3f(camera);
                if (path == Path.MOVING) {
                    camera.z += 0.7f;
                } else if (path == Path.JUMP && i == 0) {
                    camera.x += 40f;
                }
                if (frameIndex == c.clusters().reseedAt()) {
                    clusters(c.clusters().texels(1));
                }
                state = frame(c, view, frameIndex, camera, previous);
                custom = pack.customUniforms().evaluate(state);
                writeUniforms();
                vulkan.run(commands -> {
                    if (keeper != null) {
                        keeper.dispatch(commands, uniforms, textures(), images, linear, view.width(), view.height());
                        SpirvPasses.barrier(commands);
                    }
                    if (lender != null) {
                        lender.dispatch(commands, uniforms, textures(), images, linear, view.width(), view.height());
                        SpirvPasses.barrier(commands);
                    }
                    for (PackComputeReference.Program program : programs) {
                        program.dispatch(commands, uniforms, textures(), images, linear, view.width(), view.height());
                    }
                });
                after.after(frameIndex);
                frameIndex++;
            }
        }

        int lowWidth() {
            return images.get("cloud_raw_img").width();
        }

        /** The low-resolution texel the near land covers. */
        int[] nearBlockTexel() {
            return new int[] {NEAR_X / c.step(), NEAR_Y / c.step()};
        }

        float[] rgba(String name) throws PackException {
            return vulkan.read(images.get(name));
        }

        /** The image's bytes, texelBytes a texel. */
        ByteBuffer bytes(String name, int texelBytes) throws PackException {
            return vulkan.download(images.get(name), texelBytes);
        }

        float[] red(String name) throws PackException {
            ByteBuffer bytes = vulkan.download(images.get(name), 4);
            float[] out = new float[bytes.remaining() / 4];
            bytes.asFloatBuffer().get(out);
            return out;
        }

        @Override
        public void close() {
            programs.forEach(PackComputeReference.Program::close);
            if (compose != null) {
                compose.close();
            }
            if (finish != null) {
                finish.close();
            }
            if (keeper != null) {
                keeper.close();
            }
            if (lender != null) {
                lender.close();
            }
            images.values().forEach(PassImage::close);
            if (depth != null) {
                depth.close();
            }
            if (noise != null) {
                noise.close();
            }
            if (uniforms != null) {
                uniforms.close();
            }
        }
    }
}
