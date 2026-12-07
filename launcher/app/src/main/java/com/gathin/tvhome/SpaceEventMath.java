package com.gathin.tvhome;

import java.util.Random;

/** Small, deterministic math helpers for the space renderer's stochastic events. */
final class SpaceEventMath {

    static final float STAR_SPEED_MULTIPLIER = 1.75f;
    static final float GALAXY_BAND_SLOPE = 0.22f;
    static final float DOUBLE_METEOR_PROBABILITY = 0.12f;
    static final float STAR_TWINKLE_PROBABILITY = 0.04f;
    static final float STAR_TWINKLE_MIN_AMOUNT = 0.008f;
    static final float STAR_TWINKLE_MAX_AMOUNT = 0.024f;

    private SpaceEventMath() {
    }

    static float galaxyBandCenterY(float x, int width, int height) {
        return height * 0.47f + (x - width * 0.5f) * GALAXY_BAND_SLOPE;
    }

    /** Returns vertical velocity aligned strictly with the galaxy band slope so drift never shears the band. */
    static float alignedStarVy(float vx) {
        return vx * GALAXY_BAND_SLOPE;
    }

    static long sampleMeteorWaitMs(Random random, boolean idleMode) {
        double meanMs = idleMode ? 18000.0 : 30000.0;
        double u = Math.max(1.0e-9, 1.0 - random.nextDouble());
        return (long) (-meanMs * Math.log(u));
    }

    /** Most stars remain steady; a rare few vary by no more than 2.4% over a several-minute cycle. */
    static float sampleStarTwinkleAmount(Random random) {
        if (random.nextFloat() >= STAR_TWINKLE_PROBABILITY) return 0f;
        return STAR_TWINKLE_MIN_AMOUNT
                + random.nextFloat() * (STAR_TWINKLE_MAX_AMOUNT - STAR_TWINKLE_MIN_AMOUNT);
    }

    static float starTwinkleMultiplier(float amount, float phaseRadians) {
        return 1f - amount * 0.5f + amount * 0.5f * (float) Math.sin(phaseRadians);
    }

    /** Returns [startX1,startY1,startX2,startY2] for heads meeting at one point at progress. */
    static float[] crossingPairStartPositions(float collisionX, float collisionY,
                                               float length, float angle, float progress) {
        float travel = length * 2.3f * progress;
        float cos = (float) Math.cos(angle);
        float sin = (float) Math.sin(angle);
        return new float[] {
                collisionX - cos * travel,
                collisionY - sin * travel,
                collisionX - cos * travel,
                collisionY + sin * travel
        };
    }
}
