package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.Instant;

public class SpaceAstronomyTest {

    @Test
    public void seasonalSolarDeclinationMatchesSolstices() {
        long decSolstice = Instant.parse("2025-12-21T15:00:00Z").toEpochMilli();
        long junSolstice = Instant.parse("2025-06-21T03:00:00Z").toEpochMilli();

        SpaceAstronomy.State dec = SpaceAstronomy.atUtcMillis(decSolstice, -41.47, -72.94);
        SpaceAstronomy.State jun = SpaceAstronomy.atUtcMillis(junSolstice, -41.47, -72.94);

        assertTrue("Dec solar declination should be south (~ -23.4): " + dec.subsolarLatDeg,
                dec.subsolarLatDeg < -23.0 && dec.subsolarLatDeg > -23.6);
        assertTrue("Jun solar declination should be north (~ +23.4): " + jun.subsolarLatDeg,
                jun.subsolarLatDeg > 23.0 && jun.subsolarLatDeg < 23.6);
    }

    @Test
    public void puertoMonttDayAndNightMatchRealLocalSolarTime() {
        long chileNoonUtc = Instant.parse("2025-12-06T16:50:00Z").toEpochMilli();
        long chileMidnightUtc = Instant.parse("2025-12-07T03:30:00Z").toEpochMilli();

        SpaceAstronomy.State noon = SpaceAstronomy.atUtcMillis(chileNoonUtc, -41.4693, -72.9424);
        SpaceAstronomy.State midnight = SpaceAstronomy.atUtcMillis(chileMidnightUtc, -41.4693, -72.9424);

        assertTrue("Noon sun should be high over Puerto Montt: " + noon.observerSunAltitudeDeg,
                noon.observerSunAltitudeDeg > 65.0);
        assertTrue("Noon subsolar longitude should be near Chile: " + noon.subsolarLonDeg,
                Math.abs(noon.subsolarLonDeg - (-72.9424)) < 6.0);
        assertTrue("Midnight sun must be below horizon in Puerto Montt: " + midnight.observerSunAltitudeDeg,
                midnight.observerSunAltitudeDeg < -20.0);
    }

    @Test
    public void totalLunarEclipseAndNewMoonMatchAstronomicalDates() {
        long eclipsePeak = Instant.parse("2025-03-14T06:58:00Z").toEpochMilli();
        SpaceAstronomy.State eclipse = SpaceAstronomy.atUtcMillis(eclipsePeak, -41.4693, -72.9424);
        assertTrue("Full moon near eclipse peak must be near 100% illuminated: " + eclipse.lunarIllumination,
                eclipse.lunarIllumination > 0.99f);
        assertTrue("Real total lunar eclipse must trigger umbra coverage: " + eclipse.eclipseUmbraCoverage,
                eclipse.eclipseUmbraCoverage > 0.80f);

        long newMoon = Instant.parse("2025-03-29T10:58:00Z").toEpochMilli();
        SpaceAstronomy.State nm = SpaceAstronomy.atUtcMillis(newMoon, -41.4693, -72.9424);
        assertTrue("New Moon must have minimal illumination: " + nm.lunarIllumination,
                nm.lunarIllumination < 0.03f);
        assertEquals(0f, nm.eclipseUmbraCoverage, 0.001f);
    }

    @Test
    public void moonBasisIsOrthonormalAndHemisphereFlipsParallax() {
        long ts = Instant.parse("2025-12-06T22:00:00Z").toEpochMilli();
        SpaceAstronomy.State south = SpaceAstronomy.atUtcMillis(ts, -41.4693, -72.9424);
        SpaceAstronomy.State north = SpaceAstronomy.atUtcMillis(ts, 41.4693, -72.9424);

        float det = south.moonBasisXX * south.moonBasisYY - south.moonBasisXY * south.moonBasisYX;
        assertEquals(1f, det, 1e-4f);

        float upDot = south.moonBasisXY * north.moonBasisXY + south.moonBasisYY * north.moonBasisYY;
        assertTrue("Southern vs Northern hemisphere must tilt the Moon noticeably differently: " + upDot,
                upDot < 0.4f);
    }
}
