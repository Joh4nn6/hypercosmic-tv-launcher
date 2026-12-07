package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SpaceSceneGeometryTest {
    @Test public void planetShrinkKeepsMaskConcentricAtFullHd() {
        assertEquals(965.76f, SpaceSceneGeometry.centerX(1920), 0.01f);
        assertEquals(540f, SpaceSceneGeometry.centerY(1080), 0.01f);
        assertEquals(448.8804f, SpaceSceneGeometry.radius(1080), 0.01f);
    }

    @Test public void lowRamMaskScalesProportionallyWithTheRenderBuffer() {
        float fullHdRadius = SpaceSceneGeometry.radius(1080);
        float hdRadius = SpaceSceneGeometry.radius(720);
        assertTrue(hdRadius < fullHdRadius);
        assertEquals(fullHdRadius * (2f / 3f), hdRadius, 0.01f);
    }
}
