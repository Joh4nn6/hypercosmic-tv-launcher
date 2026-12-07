package com.gathin.tvhome;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MoonCycleTest {
    private static final double NEW_MOON_2000_JD = 2451550.25972;

    @Test public void phaseAndVisibleIlluminationFollowTheSynodicCycle() {
        MoonCycle.State newMoon = MoonCycle.atJulianDay(NEW_MOON_2000_JD);
        MoonCycle.State firstQuarter = MoonCycle.atJulianDay(NEW_MOON_2000_JD + MoonCycle.SYNODIC_DAYS / 4.0);
        MoonCycle.State fullMoon = MoonCycle.atJulianDay(NEW_MOON_2000_JD + MoonCycle.SYNODIC_DAYS / 2.0);
        MoonCycle.State lastQuarter = MoonCycle.atJulianDay(NEW_MOON_2000_JD + MoonCycle.SYNODIC_DAYS * 0.75);

        assertTrue("phase at conjunction should wrap to new moon", Math.min(newMoon.phase, 1.0 - newMoon.phase) < 0.002);
        assertEquals(0.0, newMoon.illumination, 0.002);
        assertEquals(0.25, firstQuarter.phase, 0.003);
        assertEquals(0.5, firstQuarter.illumination, 0.02);
        assertEquals(0.5, fullMoon.phase, 0.01);
        assertEquals(1.0, fullMoon.illumination, 0.002);
        assertEquals(0.75, lastQuarter.phase, 0.01);
        assertEquals(0.5, lastQuarter.illumination, 0.03);
    }

    @Test public void orbitalPositionReturnsAfterSiderealMonthWhilePhaseDoesNot() {
        double jd = NEW_MOON_2000_JD + 6.0;
        MoonCycle.State start = MoonCycle.atJulianDay(jd);
        MoonCycle.State afterSiderealMonth = MoonCycle.atJulianDay(jd + MoonCycle.SIDEREAL_DAYS);
        MoonCycle.State afterSynodicMonth = MoonCycle.atJulianDay(jd + MoonCycle.SYNODIC_DAYS);

        double orbitDelta = MoonCycle.wrapRadians(afterSiderealMonth.orbitalAngle - start.orbitalAngle);
        assertTrue("sidereal orbit should complete one revolution", orbitDelta < Math.toRadians(4)
                || orbitDelta > Math.toRadians(356));
        assertTrue("phase should drift relative to the stars", Math.abs(afterSiderealMonth.phase - start.phase) > 0.05);
        assertEquals(start.phase, afterSynodicMonth.phase, 0.01);
    }

    @Test public void julianDateUsesUtcWithoutTimezoneDependentPhase() {
        long epochMillis = 1700000000000L;
        double jd = epochMillis / 86400000.0 + 2440587.5;
        MoonCycle.State fromMillis = MoonCycle.atUtcMillis(epochMillis);
        MoonCycle.State fromJd = MoonCycle.atJulianDay(jd);
        assertEquals(fromJd.phase, fromMillis.phase, 0.000001);
        assertTrue(fromMillis.illumination >= 0.0 && fromMillis.illumination <= 1.0);
    }
}
