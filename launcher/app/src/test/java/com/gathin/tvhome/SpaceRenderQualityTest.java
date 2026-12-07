package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SpaceRenderQualityTest {
    @Test public void normalTvUsesFullHdBufferAndFullStarField() {
        SpaceRenderQuality.Profile quality = SpaceRenderQuality.forDisplay(3840, 2160, false);
        assertEquals(1920, quality.width);
        assertEquals(1080, quality.height);
        assertEquals(1850, quality.stars);
        assertEquals(16L, quality.frameBudgetMs);
    }

    @Test public void lowRamTvKeepsFullHdSurfaceWithLighterStarDensityAndBudget() {
        SpaceRenderQuality.Profile quality = SpaceRenderQuality.forDisplay(3840, 2160, true);
        assertEquals(1920, quality.width);
        assertEquals(1080, quality.height);
        assertEquals(1600, quality.stars);
        assertEquals(33L, quality.frameBudgetMs);
    }

    @Test public void smallerLandscapeScreenIsNeverRenderedAboveItsPixelWidth() {
        SpaceRenderQuality.Profile quality = SpaceRenderQuality.forDisplay(1280, 720, false);
        assertTrue(quality.width <= 1280);
        assertEquals(720, quality.height);
    }

    @Test public void adaptiveVsyncDivisorRunsFullRateWhenActiveAndThrottlesIdle() {
        assertEquals(2, SpaceRenderQuality.vsyncDivisor(false, false, false));
        assertEquals(1, SpaceRenderQuality.vsyncDivisor(false, false, true));
        assertEquals(3, SpaceRenderQuality.vsyncDivisor(false, true, false));
        assertEquals(3, SpaceRenderQuality.vsyncDivisor(true, true, false));
        assertEquals(2, SpaceRenderQuality.vsyncDivisor(true, false, false));
    }
}
