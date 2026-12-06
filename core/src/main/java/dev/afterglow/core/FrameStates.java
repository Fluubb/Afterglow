package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector2fc;
import org.joml.Vector2i;
import org.joml.Vector3f;

public final class FrameStates {
    private FrameStates() {}

    public static FrameState compute(FrameInputs in, FrameState previous) {
        return compute(in, previous, new Vector2f());
    }

    /** jitterPixels is TAAU's offset this frame in render pixels (zero without TAAU); the projection includes it. */
    public static FrameState compute(FrameInputs in, FrameState previous, Vector2fc jitterPixels) {
        DepthConvention convention = DepthConvention.detect(in.vanillaProjection(), in.zZeroToOne());
        Matrix4f unjittered = convention.toLegacyProjection(in.vanillaProjection(), new Matrix4f());
        Vector2f ndc = Jitter.toNdc(jitterPixels, Math.max(1, in.width()), Math.max(1, in.height()), new Vector2f());
        Matrix4f projection = Jitter.apply(new Matrix4f(unjittered), ndc.x, ndc.y);
        // The game draws the level with projection * bob * rotation. Packs expect a plain projection, so the bob is
        // part of the view here, as in OptiFine and Iris: what a pack rebuilds from depth then matches what was drawn.
        Matrix4f viewBob = new Matrix4f(in.viewBob());
        Matrix4f modelView = viewBob.mul(in.viewRotation(), new Matrix4f());
        Vector3f camera = new Vector3f(in.cameraPosition());

        float angle = Celestial.celestialAngle(in.dayTime());
        float sunAngle = Celestial.sunAngle(angle);
        ShadowSettings shadow = in.shadow() == null ? ShadowSettings.DEFAULT : in.shadow();
        ShadowMatrices shadowMatrices = ShadowMatrices.compute(angle, shadow, camera);
        Vector3f sun = Celestial.sunDirection(modelView, angle, shadow.sunPathRotation(), new Vector3f());
        Vector3f moon = new Vector3f(sun).negate();
        Vector3f up = modelView.transformDirection(new Vector3f(0, 100, 0));
        float daylight = Math.clamp((float) Math.cos(angle * Math.PI * 2) * 2f + 0.5f, 0f, 1f);
        Vector3f fogColor = in.fogColor() != null ? new Vector3f(in.fogColor())
            : new Vector3f(0.75f, 0.85f, 1.0f).mul(daylight);

        // Eased values. The fade times are the ones Complementary gives OptiFine's smooth(id, value, up, down),
        // read as time constants in seconds; eyeBrightnessSmooth has no documented time and uses one second.
        float dt = in.frameTime();
        float sky = in.eyeSkyLight() / 240f;
        Vector2f smoothLight = previous == null ? new Vector2f(in.eyeBlockLight(), in.eyeSkyLight())
            : new Vector2f(ease(previous.eyeBrightnessSmoothExact().x(), in.eyeBlockLight(), dt, 1f, 1f),
                ease(previous.eyeBrightnessSmoothExact().y(), in.eyeSkyLight(), dt, 1f, 1f));
        float caveTarget = camera.y < 5f ? sky : 1f;
        float skyFull = in.eyeSkyLight() > 239 ? 1f : 0f;

        return new FrameState(
            in.width(), in.height(), (float) in.width() / in.height(),
            projection.m32() / (projection.m22() - 1f), in.far(),
            in.frameCounter(), in.frameTime(), in.frameTimeCounter(),
            (int) Math.floorMod(in.dayTime(), 24000L), (int) Math.floorDiv(in.dayTime(), 24000L),
            // wetness follows the rain with the half-lives Iris and OptiFine give it: 30 s to soak, 10 s to dry.
            in.rain(), previous == null ? in.rain() : ease(previous.wetness(), in.rain(), in.frameTime(), WET_TIME, DRY_TIME),
            in.eyeInWater(), camera.y, sunAngle,
            camera, previous == null ? camera : previous.cameraPosition(),
            sun, moon, sunAngle < 0.5f ? sun : moon, up,
            fogColor, new Vector3f(0.47f, 0.65f, 1.0f).mul(daylight),
            modelView, modelView.invert(new Matrix4f()),
            previous == null ? modelView : previous.gbufferModelView(),
            projection, projection.invert(new Matrix4f()),
            previous == null ? projection : previous.gbufferProjection(),
            in.fogStart(), in.fogEnd(), in.screenBrightness(), in.cloudHeight(),
            new Vector2i(in.eyeBlockLight(), in.eyeSkyLight()), smoothLight,
            previous == null ? in.rain() : ease(previous.rainFactor(), in.rain(), dt, 3f, 3f),
            previous == null ? sky : ease(previous.eyeBrightnessM(), sky, dt, 5f, 5f),
            previous == null ? skyFull : ease(previous.eyeBrightnessM2(), skyFull, dt, 2f, 2f),
            previous == null ? caveTarget : ease(previous.caveLight(), caveTarget, dt, 6f, 12f),
            previous == null ? dt : ease(previous.frameTimeSmooth(), dt, dt, 5f, 5f),
            shadowMatrices.modelView(), shadowMatrices.modelViewInverse(),
            shadowMatrices.projection(), shadowMatrices.projectionInverse(),
            convention.depthScale(), convention.depthOffset(), convention.clipScale(), convention.clipOffset(),
            viewBob, viewBob.invert(new Matrix4f()), new Vector2f(jitterPixels), unjittered,
            smoothWorldSeconds(previous == null ? null : previous.afterglowWorldSeconds(),
                previous == null ? in.dayTime() : previous.worldDay() * 24000L + previous.worldTime(), in.dayTime(), in.frameTime()),
            in.game());
    }

    /** Moves previous towards target with time constant up (when rising) or down (when falling); never past it. */
    static final float WET_TIME = 30f / (float) Math.log(2);
    static final float DRY_TIME = 10f / (float) Math.log(2);

    /** How long the game's clock repeats over, in ticks: a hundred days, so the seconds stay precise as a float. */
    static final long WORLD_SECONDS_PERIOD = 100L * 24000L;

    /**
     * The clouds' clock in seconds: the game's clock, smooth from frame to frame. It runs on with the frame time but stays
     * within a tick after the clock's own reading, so it never runs ahead while the clock stands still (the daylight
     * cycle off, the game paused). When the clock jumps (a time command, a night slept through) it does not follow: it
     * runs straight on and keeps the jump as a whole number of ticks behind or ahead of the clock from then on, so the
     * clouds neither leap downwind nor are all born again at once (they change with the new hour as their lives run
     * out). It repeats every hundred days. previousDayTime is the clock's reading that previous went with.
     */
    public static double smoothWorldSeconds(Double previous, long previousDayTime, long dayTime, float frameSeconds) {
        // Kept in double: late in the hundred days a float cannot add one frame of a fast screen.
        double period = WORLD_SECONDS_PERIOD / 20.0;
        double tick = Math.floorMod(dayTime, WORLD_SECONDS_PERIOD) / 20.0;
        if (previous == null) {
            return tick;
        }
        double previousTick = Math.floorMod(previousDayTime, WORLD_SECONDS_PERIOD) / 20.0;
        // What earlier jumps left between the clouds' clock and the game's, in whole ticks; the rest (under a tick) is
        // how far the clouds have run on within the current tick.
        double carried = Math.floor((previous - previousTick) * 20.0 + 1e-3) / 20.0;
        double base = tick + carried;
        double next = previous + frameSeconds;
        double off = next - base;
        off -= period * Math.rint(off / period);
        if (Math.abs(off) > 1.0) {
            // The clock jumped: run straight on.
            return wrap(next, period);
        }
        return wrap(base + Math.clamp(off, 0.0, TICK_LEAD), period);
    }

    /** How far within a tick the clouds' clock may run ahead of the game's: just short of a tick (0.05 s). */
    static final double TICK_LEAD = 0.0499;

    private static double wrap(double seconds, double period) {
        return seconds - period * Math.floor(seconds / period);
    }

    static float ease(float previous, float target, float dt, float up, float down) {
        float tau = target > previous ? up : down;
        return previous + (target - previous) * (1f - (float) Math.exp(-Math.max(dt, 0f) / tau));
    }
}
