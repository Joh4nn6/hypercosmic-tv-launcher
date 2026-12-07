package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executors;

/**
 * Fetches weather for the city selected in Launcher settings. Location stays on-device; only its
 * coordinates are sent to the forecast provider. Network work runs off the UI thread.
 */
public class PuertoMonttWeather {

    private static final String PREFS_NAME = "tv_home_prefs";
    private static final String KEY_CACHED_WEATHER = "cached_weather";
    private static final String KEY_DAILY_JSON = "cached_daily_weather_json";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static java.util.concurrent.ExecutorService executor;
    private static Runnable activeFetchRunnable;
    private static java.lang.ref.WeakReference<TextView> viewRef;
    private static int retryStep = 0;
    private static volatile int fetchGeneration = 0;

    public static void start(Activity activity, TextView weatherTextView) {
        if (weatherTextView == null || activity == null) return;
        stop();
        final int generation = fetchGeneration;
        Context appCtx = activity.getApplicationContext();
        SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        WeatherLocation.City city = WeatherLocation.get(appCtx);
        if (city == null) {
            weatherTextView.setText(R.string.weather_not_configured);
            return;
        }
        String cached = prefs.getString(KEY_CACHED_WEATHER, null);
        weatherTextView.setText(cached == null ? appCtx.getString(R.string.weather_loading) : cached);
        viewRef = new java.lang.ref.WeakReference<>(weatherTextView);
        retryStep = 0;

        synchronized (LOCK) {
            if (executor == null || executor.isShutdown()) {
                executor = Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "tv-weather");
                    t.setPriority(Thread.MIN_PRIORITY);
                    t.setDaemon(true);
                    return t;
                });
            }
        }

        activeFetchRunnable = new Runnable() {
            @Override
            public void run() {
                final Runnable self = this;
                final java.util.concurrent.ExecutorService exec;
                synchronized (LOCK) {
                    exec = executor;
                }
                if (exec == null || exec.isShutdown() || generation != fetchGeneration) return;
                try {
                    exec.execute(() -> {
                    boolean success = false;
                    HttpURLConnection conn = null;
                    try {
                        String timezone = URLEncoder.encode(city.timezone, StandardCharsets.UTF_8.name());
                        String apiUrl = "https://api.open-meteo.com/v1/forecast?latitude=" + city.latitude
                                + "&longitude=" + city.longitude
                                + "&current=temperature_2m,weather_code"
                                + "&daily=weather_code,temperature_2m_max,temperature_2m_min"
                                + "&forecast_days=7&timezone=" + timezone;
                        URL url = new URL(apiUrl);
                        conn = (HttpURLConnection) url.openConnection();
                        conn.setRequestMethod("GET");
                        conn.setRequestProperty("User-Agent", "CleanYourTV Android TV weather");
                        conn.setConnectTimeout(8000);
                        conn.setReadTimeout(8000);

                        int code = conn.getResponseCode();
                        if (code == 200) {
                            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                            StringBuilder sb = new StringBuilder();
                            String line;
                            while ((line = reader.readLine()) != null) sb.append(line);
                            reader.close();

                            JSONObject json = new JSONObject(sb.toString());
                            JSONObject current = json.getJSONObject("current");
                            double temp = current.getDouble("temperature_2m");
                            int weatherCode = current.getInt("weather_code");

                            String condition = conditionText(appCtx, weatherCode);

                            if (generation != fetchGeneration) return;
                            JSONObject daily = json.optJSONObject("daily");
                            if (daily != null) {
                                prefs.edit().putString(KEY_DAILY_JSON, daily.toString()).apply();
                            }
                            String result = appCtx.getString(R.string.weather_current_format,
                                    city.label(), Math.round(temp), condition);

                            prefs.edit().putString(KEY_CACHED_WEATHER, result).apply();
                            success = true;
                            retryStep = 0;
                            MAIN.post(() -> {
                                if (generation != fetchGeneration || activeFetchRunnable != self) return;
                                TextView tv = viewRef != null ? viewRef.get() : null;
                                if (tv != null) tv.setText(result);
                            });
                        }
                    } catch (Exception ignored) {
                    } finally {
                        if (conn != null) conn.disconnect();
                    }

                    long delayMs = 60 * 60 * 1000L;
                    if (!success && retryStep < 3) {
                        delayMs = (retryStep == 0) ? 6000L : (retryStep == 1 ? 15000L : 45000L);
                        retryStep++;
                    }
                    final long nextDelay = delayMs;
                    MAIN.post(() -> {
                        if (generation == fetchGeneration && activeFetchRunnable == self) {
                            MAIN.postDelayed(self, nextDelay);
                        }
                    });
                    });
                } catch (java.util.concurrent.RejectedExecutionException ignored) {}
            }
        };

        MAIN.post(activeFetchRunnable);
    }

    public static void stop() {
        fetchGeneration++;
        if (activeFetchRunnable != null) {
            MAIN.removeCallbacks(activeFetchRunnable);
            activeFetchRunnable = null;
        }
        viewRef = null;
        synchronized (LOCK) {
            if (executor != null && !executor.isShutdown()) {
                executor.shutdownNow();
                executor = null;
            }
        }
    }

    public static int conditionResource(int weatherCode) {
        switch (WeatherCode.conditionKey(weatherCode)) {
            case "clear": return R.string.weather_clear;
            case "mostly_clear": return R.string.weather_mostly_clear;
            case "partly_cloudy": return R.string.weather_partly_cloudy;
            case "overcast": return R.string.weather_overcast;
            case "fog": return R.string.weather_fog;
            case "drizzle": return R.string.weather_drizzle;
            case "freezing_drizzle": return R.string.weather_freezing_drizzle;
            case "rain": return R.string.weather_rain;
            case "freezing_rain": return R.string.weather_freezing_rain;
            case "snow": return R.string.weather_snow;
            case "showers": return R.string.weather_showers;
            case "snow_showers": return R.string.weather_snow_showers;
            case "thunderstorm": return R.string.weather_thunderstorm;
            default: return R.string.weather_unknown;
        }
    }

    private static String conditionText(Context context, int weatherCode) {
        return context.getString(conditionResource(weatherCode));
    }

    public static String parseEmoji(int weatherCode) {
        if (weatherCode == 0) return "☀️";
        if (weatherCode == 1 || weatherCode == 2) return "⛅";
        if (weatherCode == 3) return "☁️";
        if (weatherCode >= 45 && weatherCode <= 48) return "🌫️";
        if (weatherCode >= 51 && weatherCode <= 67) return "🌧️";
        if (weatherCode >= 71 && weatherCode <= 77) return "❄️";
        if ((weatherCode >= 80 && weatherCode <= 82) || (weatherCode >= 85 && weatherCode <= 86)) return "🌦️";
        if (weatherCode >= 95 && weatherCode <= 99) return "⚡";
        return "☀️";
    }

    /**
     * Shows a luxurious 7-day extended forecast dialog on the TV when clicking the weather widget.
     */
    public static void showWeeklyForecast(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        SharedPreferences prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String dailyRaw = prefs.getString(KEY_DAILY_JSON, null);

        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        float density = activity.getResources().getDisplayMetrics().density;
        int dp8 = Math.round(8 * density);
        int dp12 = Math.round(12 * density);
        int dp16 = Math.round(16 * density);
        int dp24 = Math.round(24 * density);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp24, dp20(density), dp24, dp20(density));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(240, 12, 18, 30)); // Deep dark glass
        bg.setCornerRadius(18 * density);
        bg.setStroke(Math.round(1.5f * density), Color.argb(60, 255, 255, 255));
        root.setBackground(bg);

        // Header Title
        TextView title = new TextView(activity);
        title.setText(activity.getString(R.string.weather_forecast_title));
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(UiFont.get(activity, R.string.font_medium));
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        title.setPadding(0, 0, 0, dp16);
        root.addView(title);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout listLayout = new LinearLayout(activity);
        listLayout.setOrientation(LinearLayout.VERTICAL);

        try {
            if (dailyRaw != null) {
                JSONObject daily = new JSONObject(dailyRaw);
                JSONArray timeArr = daily.getJSONArray("time");
                JSONArray codeArr = daily.getJSONArray("weather_code");
                JSONArray maxArr = daily.getJSONArray("temperature_2m_max");
                JSONArray minArr = daily.getJSONArray("temperature_2m_min");

                SimpleDateFormat inFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
                Locale locale = activity.getResources().getConfiguration().getLocales().get(0);
                SimpleDateFormat outFmt = new SimpleDateFormat("EEEE d MMMM", locale);

                int count = Math.min(7, timeArr.length());
                for (int i = 0; i < count; i++) {
                    String dateStr = timeArr.getString(i);
                    int wCode = codeArr.getInt(i);
                    double maxT = maxArr.getDouble(i);
                    double minT = minArr.getDouble(i);

                    String dayLabel;
                    if (i == 0) {
                        dayLabel = activity.getString(R.string.weather_today);
                    } else if (i == 1) {
                        dayLabel = activity.getString(R.string.weather_tomorrow);
                    } else {
                        try {
                            Date d = inFmt.parse(dateStr);
                            dayLabel = outFmt.format(d);
                            dayLabel = dayLabel.substring(0, 1).toUpperCase(locale) + dayLabel.substring(1);
                        } catch (Exception e) {
                            dayLabel = dateStr;
                        }
                    }

                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp12, dp8, dp12, dp8);

                    GradientDrawable rowBg = new GradientDrawable();
                    rowBg.setColor(Color.argb(i == 0 ? 35 : 15, 255, 255, 255));
                    rowBg.setCornerRadius(8 * density);
                    row.setBackground(rowBg);

                    // Day Name
                    TextView tvDay = new TextView(activity);
                    LinearLayout.LayoutParams dayLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2.5f);
                    tvDay.setLayoutParams(dayLp);
                    tvDay.setText(dayLabel);
                    tvDay.setTextColor(Color.WHITE);
                    tvDay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                    tvDay.setTypeface(UiFont.get(activity, i == 0 ? R.string.font_medium : R.string.font_regular));
                    row.addView(tvDay);

                    // Emoji + Condition
                    TextView tvCond = new TextView(activity);
                    LinearLayout.LayoutParams condLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3.2f);
                    tvCond.setLayoutParams(condLp);
                    tvCond.setText(activity.getString(R.string.weather_condition_format,
                            parseEmoji(wCode), conditionText(activity, wCode)));
                    tvCond.setTextColor(Color.argb(220, 255, 255, 255));
                    tvCond.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                    row.addView(tvCond);

                    // High / Low temps
                    TextView tvTemps = new TextView(activity);
                    LinearLayout.LayoutParams tempLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2.3f);
                    tvTemps.setLayoutParams(tempLp);
                    tvTemps.setGravity(Gravity.END);
                    tvTemps.setText(activity.getString(R.string.weather_min_max,
                            Math.round(minT), Math.round(maxT)));
                    tvTemps.setTextColor(Color.argb(240, 0, 229, 255)); // Cyan accent
                    tvTemps.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                    tvTemps.setTypeface(UiFont.get(activity, R.string.font_medium));
                    row.addView(tvTemps);

                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.topMargin = dp8;
                    listLayout.addView(row, rlp);
                }
            } else {
                TextView noData = new TextView(activity);
                noData.setText(R.string.weather_forecast_unavailable);
                noData.setTextColor(Color.argb(180, 255, 255, 255));
                noData.setGravity(Gravity.CENTER);
                noData.setPadding(0, dp16, 0, dp16);
                listLayout.addView(noData);
            }
        } catch (Exception ignored) {
        }

        scroll.addView(listLayout);
        root.addView(scroll);

        TextView source = new TextView(activity);
        source.setText(R.string.weather_source);
        source.setTextColor(Color.argb(150, 255, 255, 255));
        source.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        source.setPadding(0, dp12, 0, 0);
        root.addView(source);

        // Close instruction / button
        TextView hint = new TextView(activity);
        hint.setText(R.string.weather_close_hint);
        hint.setTextColor(Color.argb(130, 255, 255, 255));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        hint.setGravity(Gravity.CENTER_HORIZONTAL);
        hint.setPadding(0, dp16, 0, 0);
        hint.setFocusable(true);
        hint.setClickable(true);
        hint.setOnClickListener(v -> dialog.dismiss());
        root.addView(hint);

        root.setAlpha(0f);
        root.setScaleX(0.95f);
        root.setScaleY(0.95f);
        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(Math.round(520 * density), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();
        hint.requestFocus();
    }

    private static int dp20(float density) {
        return Math.round(20 * density);
    }
}
