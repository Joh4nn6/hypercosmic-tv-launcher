package com.gathin.tvhome;

/** Pure WMO weather-code classification, kept independent of Android for JVM tests. */
final class WeatherCode {
    private WeatherCode() {}

    static String conditionKey(int code) {
        if (code == 0) return "clear";
        if (code == 1) return "mostly_clear";
        if (code == 2) return "partly_cloudy";
        if (code == 3) return "overcast";
        if (code >= 45 && code <= 48) return "fog";
        if (code >= 51 && code <= 55) return "drizzle";
        if (code >= 56 && code <= 57) return "freezing_drizzle";
        if (code >= 61 && code <= 65) return "rain";
        if (code >= 66 && code <= 67) return "freezing_rain";
        if (code >= 71 && code <= 77) return "snow";
        if (code >= 80 && code <= 82) return "showers";
        if (code >= 85 && code <= 86) return "snow_showers";
        if (code >= 95 && code <= 99) return "thunderstorm";
        return "unknown";
    }
}
