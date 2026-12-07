package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

public class SpaceEventMathTest {

    @Test
    public void starFieldSpeedIsRaisedBySeventyFivePercent() {
        assertEquals(1.75f, SpaceEventMath.STAR_SPEED_MULTIPLIER, 0.0001f);
    }

    @Test
    public void meteorIntervalsArePositiveAndVaryFromOneEventToTheNext() {
        Random random = new Random(42L);
        long first = SpaceEventMath.sampleMeteorWaitMs(random, false);
        long second = SpaceEventMath.sampleMeteorWaitMs(random, false);
        assertTrue(first > 0L);
        assertTrue(second > 0L);
        assertTrue(first != second);
    }

    @Test
    public void onlyRareStarsTwinkleAndTheirBrightnessChangeStaysSmall() {
        Random random = new Random(731L);
        int twinkling = 0;
        for (int i = 0; i < 10000; i++) {
            float amount = SpaceEventMath.sampleStarTwinkleAmount(random);
            if (amount > 0f) {
                twinkling++;
                assertTrue(amount >= SpaceEventMath.STAR_TWINKLE_MIN_AMOUNT);
                assertTrue(amount <= SpaceEventMath.STAR_TWINKLE_MAX_AMOUNT);
            }
        }
        assertTrue(twinkling > 300 && twinkling < 500);
        float minimum = SpaceEventMath.starTwinkleMultiplier(
                SpaceEventMath.STAR_TWINKLE_MAX_AMOUNT, (float) -Math.PI / 2f);
        float maximum = SpaceEventMath.starTwinkleMultiplier(
                SpaceEventMath.STAR_TWINKLE_MAX_AMOUNT, (float) Math.PI / 2f);
        assertEquals(1f - SpaceEventMath.STAR_TWINKLE_MAX_AMOUNT, minimum, 0.0001f);
        assertEquals(1f, maximum, 0.0001f);
    }

    @Test
    public void crossingPairHeadsReachTheSamePointAtTheChosenProgress() {
        float targetX = 1700f;
        float targetY = 230f;
        float length = 275f;
        float angle = 0.58f;
        float progress = 0.55f;
        float travel = length * 2.3f * progress;
        float[] starts = SpaceEventMath.crossingPairStartPositions(
                targetX, targetY, length, angle, progress);

        float head1X = starts[0] + (float) Math.cos(angle) * travel;
        float head1Y = starts[1] + (float) Math.sin(angle) * travel;
        float head2X = starts[2] + (float) Math.cos(angle) * travel;
        float head2Y = starts[3] - (float) Math.sin(angle) * travel;

        assertEquals(targetX, head1X, 0.01f);
        assertEquals(targetY, head1Y, 0.01f);
        assertEquals(targetX, head2X, 0.01f);
        assertEquals(targetY, head2Y, 0.01f);
    }

    @Test
    public void alignedStarVyPreservesGalaxyBandDistanceOverTimeAndWrap() {
        int w = 1920;
        int h = 1080;
        float x = 1500f;
        float bandOffset = 42.5f;
        float y = SpaceEventMath.galaxyBandCenterY(x, w, h) + bandOffset;
        float vx = -3.8f;
        float vy = SpaceEventMath.alignedStarVy(vx);

        float nextX = x + vx * 60f;
        float nextY = y + vy * 60f;
        assertEquals(bandOffset, nextY - SpaceEventMath.galaxyBandCenterY(nextX, w, h), 0.001f);

        float span = w + 40f;
        float wrapX = nextX + span;
        float wrapY = SpaceEventMath.galaxyBandCenterY(wrapX, w, h)
                + (nextY - SpaceEventMath.galaxyBandCenterY(nextX, w, h));
        assertEquals(bandOffset, wrapY - SpaceEventMath.galaxyBandCenterY(wrapX, w, h), 0.001f);
    }
}
