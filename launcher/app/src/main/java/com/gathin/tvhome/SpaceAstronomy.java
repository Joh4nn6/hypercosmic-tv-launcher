package com.gathin.tvhome;

/**
 * Real-time astronomical ephemeris for the Moon and Earth's shadow cone.
 * Computes solar ecliptic/equatorial position, Moon geocentric coordinates,
 * true lunar phase & Sun vector, observer parallactic tilt, optical lunar libration,
 * perigee/apogee scale, and real lunar eclipse umbral/penumbral geometry.
 */
final class SpaceAstronomy {

    static final double DEFAULT_LAT_DEG = 0.0;
    static final double DEFAULT_LON_DEG = 0.0;

    /** Estimates observer latitude/longitude from the TV's system timezone before a weather city is chosen. */
    static double defaultLongitudeForTimezone(java.util.TimeZone tz) {
        if (tz == null) return DEFAULT_LON_DEG;
        double hours = tz.getRawOffset() / 3600000.0;
        return Math.max(-180.0, Math.min(180.0, hours * 15.0));
    }

    static double defaultLatitudeForTimezone(java.util.TimeZone tz) {
        if (tz == null) return 25.0;
        String id = tz.getID();
        if (id != null && (id.startsWith("Australia/") || id.startsWith("Pacific/Auckland")
                || id.startsWith("America/Santiago") || id.startsWith("America/Argentina")
                || id.startsWith("America/Sao_Paulo") || id.startsWith("Africa/Johannesburg"))) {
            return -28.0;
        }
        return 28.0;
    }

    private static final double UNIX_EPOCH_JD = 2440587.5;
    private static final double J2000_JD = 2451545.0;
    private static final double MS_PER_DAY = 86400000.0;
    private static final double EARTH_RADII_PER_AU = 23454.791;
    private static final double MOON_RADIUS_IN_EARTH_RADII = 0.27248;
    private static final double SUN_RADIUS_IN_EARTH_RADII = 109.12;
    private static final double ATMOSPHERE_SHADOW_ENLARGEMENT = 1.02;

    static final class State {
        final long utcMillis;
        final double observerLatDeg;
        final double observerLonDeg;
        final double subsolarLatDeg;
        final double subsolarLonDeg;
        final double observerSunAltitudeDeg;

        final float lunarPhase;
        final float lunarIllumination;
        final float lunarDistanceRe;
        final float lunarApparentScale;
        final float moonAltitudeDeg;
        final float moonSunCelX;
        final float moonSunCelY;
        final float moonSunCelZ;
        // Maps screen (right, up) -> Moon celestial-north-up (celX, celY).
        final float moonBasisXX;
        final float moonBasisXY;
        final float moonBasisYX;
        final float moonBasisYY;
        final float moonLibrationLonRad;
        final float moonLibrationLatRad;

        // Real Earth shadow projection in Moon-radii units (active only near lunar eclipses).
        final float eclipseOffsetCelX;
        final float eclipseOffsetCelY;
        final float eclipseUmbraRadiusMoon;
        final float eclipsePenumbraRadiusMoon;
        final float eclipseUmbraCoverage;
        final float eclipsePenumbraCoverage;

        State(long utcMillis, double observerLatDeg, double observerLonDeg,
              double subsolarLatDeg, double subsolarLonDeg, double observerSunAltitudeDeg,
              float lunarPhase, float lunarIllumination, float lunarDistanceRe, float lunarApparentScale,
              float moonAltitudeDeg, float moonSunCelX, float moonSunCelY, float moonSunCelZ,
              float moonBasisXX, float moonBasisXY, float moonBasisYX, float moonBasisYY,
              float moonLibrationLonRad, float moonLibrationLatRad,
              float eclipseOffsetCelX, float eclipseOffsetCelY,
              float eclipseUmbraRadiusMoon, float eclipsePenumbraRadiusMoon,
              float eclipseUmbraCoverage, float eclipsePenumbraCoverage) {
            this.utcMillis = utcMillis;
            this.observerLatDeg = observerLatDeg;
            this.observerLonDeg = observerLonDeg;
            this.subsolarLatDeg = subsolarLatDeg;
            this.subsolarLonDeg = subsolarLonDeg;
            this.observerSunAltitudeDeg = observerSunAltitudeDeg;
            this.lunarPhase = lunarPhase;
            this.lunarIllumination = lunarIllumination;
            this.lunarDistanceRe = lunarDistanceRe;
            this.lunarApparentScale = lunarApparentScale;
            this.moonAltitudeDeg = moonAltitudeDeg;
            this.moonSunCelX = moonSunCelX;
            this.moonSunCelY = moonSunCelY;
            this.moonSunCelZ = moonSunCelZ;
            this.moonBasisXX = moonBasisXX;
            this.moonBasisXY = moonBasisXY;
            this.moonBasisYX = moonBasisYX;
            this.moonBasisYY = moonBasisYY;
            this.moonLibrationLonRad = moonLibrationLonRad;
            this.moonLibrationLatRad = moonLibrationLatRad;
            this.eclipseOffsetCelX = eclipseOffsetCelX;
            this.eclipseOffsetCelY = eclipseOffsetCelY;
            this.eclipseUmbraRadiusMoon = eclipseUmbraRadiusMoon;
            this.eclipsePenumbraRadiusMoon = eclipsePenumbraRadiusMoon;
            this.eclipseUmbraCoverage = eclipseUmbraCoverage;
            this.eclipsePenumbraCoverage = eclipsePenumbraCoverage;
        }
    }

    private SpaceAstronomy() { }

    static State atUtcMillis(long utcMillis, double observerLatDeg, double observerLonDeg) {
        double safeLat = Double.isFinite(observerLatDeg)
                ? Math.max(-89.9, Math.min(89.9, observerLatDeg)) : DEFAULT_LAT_DEG;
        double safeLon = Double.isFinite(observerLonDeg) ? wrap180(observerLonDeg) : DEFAULT_LON_DEG;

        double jd = UNIX_EPOCH_JD + (utcMillis / MS_PER_DAY);
        double d = jd - J2000_JD;

        double epsDeg = 23.439291 - 0.0000003563 * d;
        double eps = Math.toRadians(epsDeg);

        // Sun orbital elements (Meeus / Schlyter low-precision solar coordinates).
        double sunMeanLonDeg = wrap360(280.46646 + 0.98564736 * d);
        double sunMeanAnomalyDeg = wrap360(357.52911 + 0.98560028 * d);
        double gs = Math.toRadians(sunMeanAnomalyDeg);
        double sunEclLonDeg = wrap360(sunMeanLonDeg + 1.914602 * Math.sin(gs) + 0.019993 * Math.sin(2.0 * gs));
        double lsRad = Math.toRadians(sunEclLonDeg);
        double sunDistAu = 1.00014 - 0.01671 * Math.cos(gs) - 0.00014 * Math.cos(2.0 * gs);

        double sinEps = Math.sin(eps);
        double cosEps = Math.cos(eps);
        double sunRaRad = Math.atan2(cosEps * Math.sin(lsRad), Math.cos(lsRad));
        double sunDecRad = Math.asin(clampUnit(sinEps * Math.sin(lsRad)));

        double gmstDeg = wrap360(280.46061837 + 360.98564736629 * d);
        double subsolarLonDeg = wrap180(Math.toDegrees(sunRaRad) - gmstDeg);
        double subsolarLatDeg = Math.toDegrees(sunDecRad);

        double obsLatRad = Math.toRadians(safeLat);
        double obsLonRad = Math.toRadians(safeLon);
        double sunEcefX = Math.cos(sunDecRad) * Math.cos(Math.toRadians(subsolarLonDeg));
        double sunEcefY = Math.cos(sunDecRad) * Math.sin(Math.toRadians(subsolarLonDeg));
        double sunEcefZ = Math.sin(sunDecRad);
        double obsEcefX = Math.cos(obsLatRad) * Math.cos(obsLonRad);
        double obsEcefY = Math.cos(obsLatRad) * Math.sin(obsLonRad);
        double obsEcefZ = Math.sin(obsLatRad);
        double obsSunAltDeg = Math.toDegrees(Math.asin(clampUnit(
                sunEcefX * obsEcefX + sunEcefY * obsEcefY + sunEcefZ * obsEcefZ)));

        // Moon geocentric ecliptic elements.
        double lmDeg = wrap360(218.31645 + 13.17639648 * d);
        double mmDeg = wrap360(134.96340 + 13.06499295 * d);
        double dElongDeg = wrap360(297.85019 + 12.19074912 * d);
        double fArgDeg = wrap360(93.27209 + 13.22935024 * d);

        double mm = Math.toRadians(mmDeg);
        double dEl = Math.toRadians(dElongDeg);
        double fArg = Math.toRadians(fArgDeg);

        double moonEclLonDeg = wrap360(lmDeg
                + 6.2888 * Math.sin(mm)
                + 1.2740 * Math.sin(2.0 * dEl - mm)
                + 0.6583 * Math.sin(2.0 * dEl)
                + 0.2136 * Math.sin(2.0 * mm)
                - 0.1851 * Math.sin(gs)
                - 0.1143 * Math.sin(2.0 * fArg));
        double moonEclLatDeg = 5.1281 * Math.sin(fArg)
                + 0.2806 * Math.sin(mm + fArg)
                + 0.2777 * Math.sin(mm - fArg)
                + 0.1732 * Math.sin(2.0 * dEl - fArg);
        double moonDistRe = 60.2685
                - 3.2772 * Math.cos(mm)
                - 0.5798 * Math.cos(2.0 * dEl - mm)
                - 0.4638 * Math.cos(2.0 * dEl)
                - 0.1733 * Math.cos(2.0 * mm);

        double lamM = Math.toRadians(moonEclLonDeg);
        double betM = Math.toRadians(moonEclLatDeg);
        double moonDecRad = Math.asin(clampUnit(
                Math.sin(betM) * cosEps + Math.cos(betM) * sinEps * Math.sin(lamM)));
        double moonRaRad = Math.atan2(
                Math.sin(lamM) * cosEps - Math.tan(betM) * sinEps,
                Math.cos(lamM));

        double[] sEq = {
                Math.cos(sunDecRad) * Math.cos(sunRaRad),
                Math.cos(sunDecRad) * Math.sin(sunRaRad),
                Math.sin(sunDecRad)
        };
        double[] mEq = {
                Math.cos(moonDecRad) * Math.cos(moonRaRad),
                Math.cos(moonDecRad) * Math.sin(moonRaRad),
                Math.sin(moonDecRad)
        };

        double sunDistRe = sunDistAu * EARTH_RADII_PER_AU;
        double[] sunFromMoonEq = normalize(new double[]{
                sEq[0] * sunDistRe - mEq[0] * moonDistRe,
                sEq[1] * sunDistRe - mEq[1] * moonDistRe,
                sEq[2] * sunDistRe - mEq[2] * moonDistRe
        });

        double[] mFwd = {-mEq[0], -mEq[1], -mEq[2]};
        double[] celestialPole = {0.0, 0.0, 1.0};
        double[] mRightCel = cross(celestialPole, mFwd);
        if (normSq(mRightCel) < 1e-8) {
            mRightCel = new double[]{0.0, -1.0, 0.0};
        } else {
            mRightCel = normalize(mRightCel);
        }
        double[] mUpCel = cross(mFwd, mRightCel);

        float moonSunCelX = (float) dot(sunFromMoonEq, mRightCel);
        float moonSunCelY = (float) dot(sunFromMoonEq, mUpCel);
        float moonSunCelZ = (float) dot(sunFromMoonEq, mFwd);

        double trueElongRad = Math.toRadians(wrap360(moonEclLonDeg - sunEclLonDeg));
        float lunarPhase = (float) (trueElongRad / (2.0 * Math.PI));
        float lunarIllumination = (float) (0.5 * (1.0 - dot(sunFromMoonEq, mEq)));

        double lstRad = Math.toRadians(gmstDeg + safeLon);
        double[] zenithEq = {
                Math.cos(obsLatRad) * Math.cos(lstRad),
                Math.cos(obsLatRad) * Math.sin(lstRad),
                Math.sin(obsLatRad)
        };
        float moonAltDeg = (float) Math.toDegrees(Math.asin(clampUnit(dot(zenithEq, mEq))));

        double projFwd = dot(zenithEq, mFwd);
        double[] zPerp = {
                zenithEq[0] - projFwd * mFwd[0],
                zenithEq[1] - projFwd * mFwd[1],
                zenithEq[2] - projFwd * mFwd[2]
        };
        double[] mUpObs;
        if (normSq(zPerp) < 1e-5) {
            double poleSign = safeLat >= 0.0 ? 1.0 : -1.0;
            mUpObs = new double[]{poleSign * mUpCel[0], poleSign * mUpCel[1], poleSign * mUpCel[2]};
        } else {
            mUpObs = normalize(zPerp);
        }
        double[] mRightObs = normalize(cross(mUpObs, mFwd));

        float moonBasisXX = (float) dot(mRightObs, mRightCel);
        float moonBasisXY = (float) dot(mUpObs, mRightCel);
        float moonBasisYX = (float) dot(mRightObs, mUpCel);
        float moonBasisYY = (float) dot(mUpObs, mUpCel);

        float libLonRad = (float) Math.toRadians(-(moonEclLonDeg - lmDeg));
        float libLatRad = (float) Math.toRadians(-moonEclLatDeg);
        float apparentScale = (float) (60.27 / Math.max(55.0, Math.min(66.0, moonDistRe)));

        double projShadowRe = -dot(mEq, sEq) * moonDistRe;
        float ecOffsetX = 0f;
        float ecOffsetY = 0f;
        float ecUmbraMoon = 0f;
        float ecPenumbraMoon = 0f;
        float umbraCov = 0f;
        float penumbraCov = 0f;

        if (projShadowRe > 0.0) {
            double umbraRe = ATMOSPHERE_SHADOW_ENLARGEMENT
                    - projShadowRe * ((SUN_RADIUS_IN_EARTH_RADII - 1.0) / sunDistRe);
            double penumbraRe = ATMOSPHERE_SHADOW_ENLARGEMENT
                    + projShadowRe * ((SUN_RADIUS_IN_EARTH_RADII + 1.0) / sunDistRe);

            double centerXRe = -projShadowRe * sEq[0] - moonDistRe * mEq[0];
            double centerYRe = -projShadowRe * sEq[1] - moonDistRe * mEq[1];
            double centerZRe = -projShadowRe * sEq[2] - moonDistRe * mEq[2];
            double[] shadowOffsetEq = {centerXRe, centerYRe, centerZRe};

            double axisDistRe = Math.sqrt(normSq(shadowOffsetEq));
            if (umbraRe > 0.0 && axisDistRe < penumbraRe + MOON_RADIUS_IN_EARTH_RADII) {
                ecOffsetX = (float) (dot(shadowOffsetEq, mRightCel) / MOON_RADIUS_IN_EARTH_RADII);
                ecOffsetY = (float) (dot(shadowOffsetEq, mUpCel) / MOON_RADIUS_IN_EARTH_RADII);
                ecUmbraMoon = (float) (umbraRe / MOON_RADIUS_IN_EARTH_RADII);
                ecPenumbraMoon = (float) (penumbraRe / MOON_RADIUS_IN_EARTH_RADII);
                umbraCov = (float) Math.max(0.0, Math.min(1.0,
                        (umbraRe + MOON_RADIUS_IN_EARTH_RADII - axisDistRe) / (2.0 * MOON_RADIUS_IN_EARTH_RADII)));
                penumbraCov = (float) Math.max(0.0, Math.min(1.0,
                        (penumbraRe + MOON_RADIUS_IN_EARTH_RADII - axisDistRe) / (2.0 * MOON_RADIUS_IN_EARTH_RADII)));
            }
        }

        return new State(
                utcMillis, safeLat, safeLon, subsolarLatDeg, subsolarLonDeg, obsSunAltDeg,
                lunarPhase, lunarIllumination, (float) moonDistRe, apparentScale,
                moonAltDeg, moonSunCelX, moonSunCelY, moonSunCelZ,
                moonBasisXX, moonBasisXY, moonBasisYX, moonBasisYY,
                libLonRad, libLatRad,
                ecOffsetX, ecOffsetY, ecUmbraMoon, ecPenumbraMoon, umbraCov, penumbraCov
        );
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]
        };
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double normSq(double[] v) {
        return v[0] * v[0] + v[1] * v[1] + v[2] * v[2];
    }

    private static double[] normalize(double[] v) {
        double len = Math.sqrt(normSq(v));
        if (len < 1e-12) return new double[]{0.0, 0.0, 1.0};
        return new double[]{v[0] / len, v[1] / len, v[2] / len};
    }

    private static double clampUnit(double v) {
        return Math.max(-1.0, Math.min(1.0, v));
    }

    private static double wrap360(double deg) {
        double m = deg % 360.0;
        return m < 0.0 ? m + 360.0 : m;
    }

    private static double wrap180(double deg) {
        double w = wrap360(deg);
        return w > 180.0 ? w - 360.0 : w;
    }
}
