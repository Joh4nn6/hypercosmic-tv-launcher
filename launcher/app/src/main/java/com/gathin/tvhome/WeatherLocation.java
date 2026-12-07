package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Per-device weather location, selected by city so TVs do not need GPS or background location. */
final class WeatherLocation {
    private static final String PREFS = "tv_weather_prefs";
    private static final String CITY = "city";
    private static final String COUNTRY = "country";
    private static final String LATITUDE = "latitude";
    private static final String LONGITUDE = "longitude";
    private static final String TIMEZONE = "timezone";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService SEARCH = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "tv-weather-geocoding");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    static final class City {
        final String name;
        final String country;
        final String timezone;
        final double latitude;
        final double longitude;

        City(String name, String country, String timezone, double latitude, double longitude) {
            this.name = name;
            this.country = country;
            this.timezone = timezone;
            this.latitude = latitude;
            this.longitude = longitude;
        }

        String label() {
            return country.isEmpty() ? name : name + ", " + country;
        }
    }

    interface SearchCallback {
        void onComplete(List<City> cities, Exception error);
    }

    private WeatherLocation() {}

    static City get(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.contains(LATITUDE) || !prefs.contains(LONGITUDE)) return null;
        return new City(prefs.getString(CITY, ""), prefs.getString(COUNTRY, ""),
                prefs.getString(TIMEZONE, "auto"),
                Double.longBitsToDouble(prefs.getLong(LATITUDE, 0L)),
                Double.longBitsToDouble(prefs.getLong(LONGITUDE, 0L)));
    }

    static void save(Context context, City city) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putString(CITY, city.name).putString(COUNTRY, city.country)
                .putString(TIMEZONE, city.timezone)
                .putLong(LATITUDE, Double.doubleToRawLongBits(city.latitude))
                .putLong(LONGITUDE, Double.doubleToRawLongBits(city.longitude)).apply();
        context.getApplicationContext().getSharedPreferences("tv_home_prefs", Context.MODE_PRIVATE)
                .edit().remove("cached_weather").remove("cached_daily_weather_json").apply();
    }

    static void search(Context context, String query, SearchCallback callback) {
        final String language = context.getResources().getConfiguration().getLocales().get(0).getLanguage();
        SEARCH.execute(() -> {
            HttpURLConnection connection = null;
            List<City> cities = new ArrayList<>();
            Exception failure = null;
            try {
                String encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name());
                String lang = URLEncoder.encode(language, StandardCharsets.UTF_8.name());
                URL url = new URL("https://geocoding-api.open-meteo.com/v1/search?name=" + encoded
                        + "&count=8&language=" + lang + "&format=json");
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                connection.setRequestProperty("User-Agent", "CleanYourTV weather feature");
                if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                    throw new IllegalStateException("Geocoding service returned HTTP " + connection.getResponseCode());
                }
                StringBuilder jsonText = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        connection.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) jsonText.append(line);
                }
                JSONArray results = new JSONObject(jsonText.toString()).optJSONArray("results");
                if (results != null) {
                    for (int i = 0; i < results.length(); i++) {
                        JSONObject result = results.optJSONObject(i);
                        if (result == null || !result.has("latitude") || !result.has("longitude")) continue;
                        cities.add(new City(result.optString("name", query.trim()),
                                result.optString("country", ""), result.optString("timezone", "auto"),
                                result.getDouble("latitude"), result.getDouble("longitude")));
                    }
                }
            } catch (Exception e) {
                failure = e;
            } finally {
                if (connection != null) connection.disconnect();
            }
            final List<City> result = cities;
            final Exception error = failure;
            MAIN.post(() -> callback.onComplete(result, error));
        });
    }
}
