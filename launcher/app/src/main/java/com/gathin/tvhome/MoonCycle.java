package com.gathin.tvhome;

/** UTC-based mean lunar ephemeris for the decorative Moon: true new-moon epochs, phase, and orbit angle. */
final class MoonCycle {
    static final double SYNODIC_DAYS = 29.530588853;
    static final double SIDEREAL_DAYS = 27.321661;
    private static final double UNIX_EPOCH_JULIAN_DAY = 2440587.5;
    private static final double TWO_PI = Math.PI * 2.0;
    private static final double DEGREES_TO_RADIANS = Math.PI / 180.0;

    static final class State {
        final double phase;           // 0 new, 0.25 first quarter, 0.5 full, 0.75 last quarter
        final double illumination;    // Geometric visible fraction, from 0 to 1
        final double orbitalAngle;    // Ecliptic-plane angle; advances at the sidereal rate

        State(double phase, double illumination, double orbitalAngle) {
            this.phase = phase;
            this.illumination = illumination;
            this.orbitalAngle = orbitalAngle;
        }
    }

    private MoonCycle() { }

    static State atUtcMillis(long epochMillis) {
        return atJulianDay(epochMillis / 86400000.0 + UNIX_EPOCH_JULIAN_DAY);
    }

    static State atJulianDay(double jd) {
        int k = (int) Math.floor((jd - 2415021.076998695) / SYNODIC_DAYS);
        double previousNewMoon = Lunar.newMoonJulianDate(k);
        while (previousNewMoon > jd) previousNewMoon = Lunar.newMoonJulianDate(--k);
        double nextNewMoon = Lunar.newMoonJulianDate(k + 1);
        while (nextNewMoon <= jd) {
            k++;
            previousNewMoon = nextNewMoon;
            nextNewMoon = Lunar.newMoonJulianDate(k + 1);
        }

        double phase = clamp01((jd - previousNewMoon) / (nextNewMoon - previousNewMoon));
        double phaseAngle = phase * TWO_PI;
        double illumination = (1.0 - Math.cos(phaseAngle)) * 0.5;
        // The Moon's ecliptic longitude is Sun longitude plus its elongation. This keeps the
        // illuminated side aligned with the Sun while naturally giving a 27.32-day orbit.
        double orbitalAngle = wrapRadians(solarLongitude(jd) + phaseAngle);
        return new State(phase, illumination, orbitalAngle);
    }

    static double solarLongitude(double jd) {
        double t = (jd - 2451545.0) / 36525.0;
        double t2 = t * t;
        double m = 357.52910 + 35999.05030 * t - 0.0001559 * t2 - 0.00000048 * t * t2;
        double l0 = 280.46645 + 36000.76983 * t + 0.0003032 * t2;
        double center = (1.914600 - 0.004817 * t - 0.000014 * t2) * Math.sin(m * DEGREES_TO_RADIANS)
                + (0.019993 - 0.000101 * t) * Math.sin(2.0 * m * DEGREES_TO_RADIANS)
                + 0.000290 * Math.sin(3.0 * m * DEGREES_TO_RADIANS);
        return wrapRadians((l0 + center) * DEGREES_TO_RADIANS);
    }

    static double wrapRadians(double radians) {
        double result = radians % TWO_PI;
        return result < 0.0 ? result + TWO_PI : result;
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
