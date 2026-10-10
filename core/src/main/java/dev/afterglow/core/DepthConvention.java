package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Maps vanilla's clip-space z and stored depth to the convention legacy packs expect:
 * normalised z from -1 at the near plane to 1 at the far plane, stored depth from 0 to 1.
 * Legacy clip z is vanillaClipZ * clipScale + vanillaClipW * clipOffset.
 */
public record DepthConvention(float clipScale, float clipOffset, float depthScale, float depthOffset) {
    public static DepthConvention detect(Matrix4fc projection, boolean zZeroToOne) {
        boolean reversed = ndcZ(projection, 1f) > ndcZ(projection, 100f);
        float clipScale;
        float clipOffset;
        if (zZeroToOne) {
            clipScale = reversed ? -2f : 2f;
            clipOffset = reversed ? 1f : -1f;
        } else {
            clipScale = reversed ? -1f : 1f;
            clipOffset = 0f;
        }
        return new DepthConvention(clipScale, clipOffset, reversed ? -1f : 1f, reversed ? 1f : 0f);
    }

    private static float ndcZ(Matrix4fc p, float distance) {
        float z = p.m22() * -distance + p.m32();
        float w = p.m23() * -distance + p.m33();
        return z / w;
    }

    public Matrix4f toLegacyProjection(Matrix4fc vanillaProjection, Matrix4f dest) {
        return new Matrix4f().m22(clipScale).m32(clipOffset).mul(vanillaProjection, dest);
    }
}
