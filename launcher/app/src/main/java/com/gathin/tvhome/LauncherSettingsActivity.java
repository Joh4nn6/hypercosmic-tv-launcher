package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.EditText;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Remote-friendly settings owned by the launcher; system settings stay one row away. */
public final class LauncherSettingsActivity extends Activity {
    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // locale
    }

    static final String EXTRA_REORDER = "com.gathin.tvhome.extra.REORDER_FROM_SETTINGS";
    private SharedPreferences choices;
    private final TextView[] columnChoices = new TextView[4];
    private final TextView[] rowChoices = new TextView[4];
    private static final int[] DOCK_OPACITIES = {100, 70, 50, 30};
    private final TextView[] dockChoices = new TextView[DOCK_OPACITIES.length];
    private TextView wallpaperChoice;
    private TextView weatherChoice;
    private TextView animationsChoice;
    private TextView advancedChoice;
    private TextView followThemeChoice;
    private TextView openOnStartChoice;
    private int columns;
    private int rowsBelowDock;
    private int dockOpacity;
    private boolean animations;
    private boolean advancedEffects;
    private Dialog activeDialog;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_launcher_settings);
        choices = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
        Config config = Config.load(this);
        View reorderChoice = findViewById(R.id.reorderChoice);
        reorderChoice.setVisibility(config.launcherSettingsButton ? View.VISIBLE : View.GONE);
        reorderChoice.setOnClickListener(v -> {
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_REORDER, true));
            finish();
        });
        columns = config.columns;
        rowsBelowDock = config.rowsBelowDock;
        dockOpacity = config.dockOpacity;
        animations = config.animations;
        advancedEffects = config.animations && config.advancedEffects;

        int[] ids = {R.id.columns4, R.id.columns5, R.id.columns6, R.id.columns7};
        for (int i = 0; i < ids.length; i++) {
            final int value = i + 4;
            columnChoices[i] = findViewById(ids[i]);
            columnChoices[i].setOnClickListener(v -> {
                if (columns == value) return;
                columns = value;
                choices.edit().putInt("columns", value).apply();
                changed();
                refresh();
            });
        }
        int[] rowIds = {R.id.rows0, R.id.rows1, R.id.rows2, R.id.rows3};
        for (int i = 0; i < rowIds.length; i++) {
            final int value = i;
            rowChoices[i] = findViewById(rowIds[i]);
            rowChoices[i].setOnClickListener(v -> {
                if (rowsBelowDock == value) return;
                rowsBelowDock = value;
                choices.edit().putInt(Config.ROWS_BELOW_DOCK_KEY, value).apply();
                changed();
                refresh();
            });
        }
        int[] dockIds = {R.id.dock100, R.id.dock70, R.id.dock50, R.id.dock30};
        for (int i = 0; i < dockIds.length; i++) {
            final int value = DOCK_OPACITIES[i];
            dockChoices[i] = findViewById(dockIds[i]);
            dockChoices[i].setOnClickListener(v -> {
                if (dockOpacity == value) return;
                dockOpacity = value;
                choices.edit().putInt(Config.DOCK_OPACITY_KEY, value).apply();
                changed();
                refresh();
            });
        }
        // Mirror text alignment without globally opting the launcher into RTL. Numeric rows
        // still need explicit ordering in Android's no-supportsRtl compatibility mode.
        if (getResources().getBoolean(R.bool.rtl_menu_bar))
            findViewById(android.R.id.content).setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        if (getResources().getBoolean(R.bool.rtl_app_grid)) {
            reverseRow(columnChoices);
            reverseRow(rowChoices);
            reverseRow(dockChoices);
        }
        wallpaperChoice = findViewById(R.id.wallpaperChoice);
        wallpaperChoice.setOnClickListener(v -> showWallpaperPicker());
        weatherChoice = findViewById(R.id.weatherChoice);
        weatherChoice.setOnClickListener(v -> showWeatherLocationPrompt());
        animationsChoice = findViewById(R.id.animationsChoice);
        animationsChoice.setOnClickListener(v -> {
            animations = !animations;
            if (!animations) advancedEffects = false;
            choices.edit().putBoolean("animations", animations)
                    .putBoolean("advanced_effects", advancedEffects).apply();
            changed();
            refresh();
        });
        advancedChoice = findViewById(R.id.advancedChoice);
        advancedChoice.setOnClickListener(v -> {
            if (advancedEffects) {
                setAdvanced(false);
            } else {
                showGlassConfirm(
                        getString(R.string.advanced_effects),
                        getString(R.string.advanced_effects_warning),
                        getString(R.string.enable),
                        () -> setAdvanced(true));
            }
        });
        openOnStartChoice = findViewById(R.id.openOnStartChoice);
        if (config.openOnStartChoice) {
            openOnStartChoice.setVisibility(View.VISIBLE);
            openOnStartChoice.setOnClickListener(v -> showOpenOnStartPicker());
        }
        followThemeChoice = findViewById(R.id.followThemeChoice);
        followThemeChoice.setOnClickListener(v -> {
            if (!hasOnTvChoices()) return;
            choices.edit().remove("columns").remove(Config.ROWS_BELOW_DOCK_KEY).remove("animations")
                    .remove("advanced_effects").remove(Config.WALLPAPER_CHOICE_KEY)
                    .remove(Config.DOCK_OPACITY_KEY).remove(OpenOnStart.KEY).apply();
            Config current = Config.load(this);
            columns = current.columns;
            rowsBelowDock = current.rowsBelowDock;
            dockOpacity = current.dockOpacity;
            animations = current.animations;
            advancedEffects = current.animations && current.advancedEffects;
            changed();
            refresh();
        });
        View defaultHomeChoice = findViewById(R.id.defaultHomeChoice);
        defaultHomeChoice.setOnClickListener(v -> {
            Toast.makeText(this, R.string.home_settings_help, Toast.LENGTH_LONG).show();
            open(new Intent(Settings.ACTION_HOME_SETTINGS));
        });
        View tvSettingsChoice = findViewById(R.id.tvSettingsChoice);
        tvSettingsChoice.setOnClickListener(v ->
                open(SystemSettings.intent(this, Settings.ACTION_SETTINGS)));

        attachHyperOsFocusMotion(reorderChoice, wallpaperChoice, weatherChoice, animationsChoice, advancedChoice,
                openOnStartChoice, followThemeChoice, defaultHomeChoice, tvSettingsChoice);
        attachHyperOsFocusMotion(columnChoices);
        attachHyperOsFocusMotion(rowChoices);
        attachHyperOsFocusMotion(dockChoices);

        refresh();
        if (config.launcherSettingsButton) reorderChoice.requestFocus();
        else columnChoices[Math.max(0, Math.min(columns - 4, 3))].requestFocus();
    }

    private void attachHyperOsFocusMotion(View... views) {
        if (views == null) return;
        final float density = getResources().getDisplayMetrics().density;
        for (View v : views) {
            if (v == null) continue;
            v.setOnFocusChangeListener((view, hasFocus) -> {
                view.animate().cancel();
                view.setTranslationZ(hasFocus ? 6f * density : 0f);
                view.animate()
                        .scaleX(hasFocus ? 1.022f : 1.0f)
                        .scaleY(hasFocus ? 1.022f : 1.0f)
                        .setDuration(hasFocus ? 140 : 120)
                        .setInterpolator(new DecelerateInterpolator(1.4f))
                        .start();
            });
        }
    }

    private void reverseRow(TextView[] views) {
        LinearLayout row = (LinearLayout) views[0].getParent();
        row.removeAllViews();
        for (int i = views.length - 1; i >= 0; i--) row.addView(views[i]);
    }

    private void showWallpaperPicker() {
        File dir = Config.dir(this);
        List<File> images = new java.util.ArrayList<>(WallpaperRotation.images(
                dir == null ? null : new File(dir, "wallpapers")));
        // A theme with a single wallpaper.jpg offers that picture too (Config maps the choice back to it).
        File single = dir == null ? null : new File(dir, Config.WALLPAPER_NAME);
        if (single != null && single.isFile()) images.add(0, single);
        String[] labels = new String[images.size() + 1];
        for (int i = 0; i < images.size(); i++) labels[i] = images.get(i).getName();
        labels[images.size()] = getString(R.string.wallpaper_none);
        String current = choices.getString(Config.WALLPAPER_CHOICE_KEY, null);
        int checked = "none".equals(current) ? images.size()
                : indexOf(images, current);
        showGlassPicker(
                getString(R.string.wallpaper_label),
                labels,
                checked,
                getString(R.string.wallpaper_theme_default),
                () -> {
                    choices.edit().remove(Config.WALLPAPER_CHOICE_KEY).apply();
                    changed();
                    refresh();
                },
                which -> {
                    if (which == images.size()) {
                        choices.edit().putString(Config.WALLPAPER_CHOICE_KEY, "none").apply();
                    } else {
                        choices.edit().putString(Config.WALLPAPER_CHOICE_KEY,
                                images.get(which).getName()).apply();
                    }
                    changed();
                    Toast.makeText(this, R.string.wallpaper_applied, Toast.LENGTH_SHORT).show();
                    refresh();
                });
    }

    private void showWeatherLocationPrompt() {
        if (isFinishing() || isDestroyed()) return;
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        float density = getResources().getDisplayMetrics().density;
        LinearLayout root = buildGlassDialogRoot(density);

        TextView title = new TextView(this);
        title.setText(R.string.weather_location_title);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(UiFont.get(this, R.string.font_medium));
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText(R.string.weather_location_hint);
        hint.setTextColor(0xCCB8C8DC);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(-1, -2);
        hintLp.topMargin = Math.round(10 * density);
        root.addView(hint, hintLp);

        EditText cityInput = new EditText(this);
        cityInput.setSingleLine(true);
        cityInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        cityInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        cityInput.setHint(R.string.weather_city_hint);
        cityInput.setTextColor(Color.WHITE);
        cityInput.setHintTextColor(0x99FFFFFF);
        cityInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        cityInput.setPadding(Math.round(14 * density), 0, Math.round(14 * density), 0);
        cityInput.setBackgroundResource(R.drawable.hyperos_row_bg);
        WeatherLocation.City current = WeatherLocation.get(this);
        if (current != null) cityInput.setText(current.name);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(-1, Math.round(54 * density));
        inputLp.topMargin = Math.round(16 * density);
        root.addView(cityInput, inputLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(-1, -2);
        actionLp.topMargin = Math.round(18 * density);
        root.addView(actions, actionLp);

        TextView cancel = buildGlassActionRow(getString(android.R.string.cancel), false, density,
                v -> dialog.dismiss());
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(-2, -2);
        cancelLp.setMarginEnd(Math.round(10 * density));
        actions.addView(cancel, cancelLp);

        final TextView[] searchAction = new TextView[1];
        searchAction[0] = buildGlassActionRow(getString(R.string.weather_search), true, density, v -> {
            String query = cityInput.getText().toString().trim();
            if (query.length() < 2) {
                cityInput.setError(getString(R.string.weather_city_too_short));
                cityInput.requestFocus();
                return;
            }
            searchAction[0].setEnabled(false);
            searchAction[0].setText(R.string.weather_searching);
            WeatherLocation.search(this, query, (cities, error) -> {
                if (isFinishing() || isDestroyed()) return;
                if (error != null || cities.isEmpty()) {
                    searchAction[0].setEnabled(true);
                    searchAction[0].setText(R.string.weather_search);
                    Toast.makeText(this, error == null ? R.string.weather_no_city_results
                            : R.string.weather_search_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                dialog.dismiss();
                String[] labels = new String[cities.size()];
                for (int i = 0; i < cities.size(); i++) labels[i] = cities.get(i).label();
                showGlassPicker(getString(R.string.weather_choose_city), labels, 0, null, null, which -> {
                    WeatherLocation.save(this, cities.get(which));
                    refresh();
                    Toast.makeText(this, R.string.weather_location_saved, Toast.LENGTH_SHORT).show();
                });
            });
        });
        actions.addView(searchAction[0], new LinearLayout.LayoutParams(-2, -2));
        cityInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchAction[0].performClick();
                return true;
            }
            return false;
        });

        presentGlassDialog(dialog, root, 520, density);
        cityInput.post(() -> {
            if (dialog.isShowing()) {
                cityInput.requestFocus();
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(cityInput, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    /** Off, then every app with a TV entry point by name. Saved at once; it is read on the next boot. */
    private void showOpenOnStartPicker() {
        PackageManager pm = getPackageManager();
        List<String[]> apps = new ArrayList<>();
        Intent tv = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for (ResolveInfo r : pm.queryIntentActivities(tv, 0)) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            boolean seen = false;
            for (String[] a : apps) seen |= a[1].equals(pkg);
            if (!seen) apps.add(new String[]{r.loadLabel(pm).toString(), pkg});
        }
        Collections.sort(apps, (a, b) -> a[0].compareToIgnoreCase(b[0]));
        String[] labels = new String[apps.size() + 1];
        labels[0] = getString(R.string.off);
        String current = choices.getString(OpenOnStart.KEY, "");
        int checked = 0;
        for (int i = 0; i < apps.size(); i++) {
            labels[i + 1] = apps.get(i)[0];
            if (apps.get(i)[1].equals(current)) checked = i + 1;
        }
        showGlassPicker(
                getString(R.string.open_on_start_label),
                labels,
                checked,
                null,
                null,
                which -> {
                    if (which == 0) choices.edit().remove(OpenOnStart.KEY).apply();
                    else {
                        OpenOnStart.skipThisBoot(this);
                        choices.edit().putString(OpenOnStart.KEY, apps.get(which - 1)[1]).apply();
                    }
                    refresh();
                });
    }

    private void showGlassConfirm(String title, String message, String confirmLabel, Runnable onConfirm) {
        if (isFinishing() || isDestroyed()) return;
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        float density = getResources().getDisplayMetrics().density;
        LinearLayout root = buildGlassDialogRoot(density);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tvTitle.setTypeface(UiFont.get(this, R.string.font_medium));
        root.addView(tvTitle);

        TextView tvMsg = new TextView(this);
        tvMsg.setText(message);
        tvMsg.setTextColor(0xCCB8C8DC);
        tvMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(-1, -2);
        msgLp.topMargin = Math.round(10 * density);
        root.addView(tvMsg, msgLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(-1, -2);
        actLp.topMargin = Math.round(18 * density);
        root.addView(actions, actLp);

        TextView cancelBtn = buildGlassActionRow(getString(android.R.string.cancel), false, density, v -> dialog.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(-2, -2);
        cLp.setMarginEnd(Math.round(10 * density));
        actions.addView(cancelBtn, cLp);

        TextView okBtn = buildGlassActionRow(confirmLabel, true, density, v -> {
            dialog.dismiss();
            onConfirm.run();
        });
        actions.addView(okBtn, new LinearLayout.LayoutParams(-2, -2));

        presentGlassDialog(dialog, root, 460, density);
        okBtn.requestFocus();
    }

    private void showGlassPicker(String title, String[] labels, int checkedIndex,
                                 String neutralLabel, Runnable onNeutral, java.util.function.IntConsumer onPick) {
        if (isFinishing() || isDestroyed()) return;
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        float density = getResources().getDisplayMetrics().density;
        LinearLayout root = buildGlassDialogRoot(density);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tvTitle.setTypeface(UiFont.get(this, R.string.font_medium));
        tvTitle.setPadding(0, 0, 0, Math.round(12 * density));
        root.addView(tvTitle);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        View focusTarget = null;
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean selected = (i == checkedIndex);
            TextView row = buildGlassActionRow(labels[i], selected, density, v -> {
                dialog.dismiss();
                onPick.accept(idx);
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) rlp.topMargin = Math.round(8 * density);
            list.addView(row, rlp);
            if (selected || focusTarget == null) focusTarget = row;
        }
        scroll.addView(list);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.weight = 1f;
        root.addView(scroll, sLp);

        if (neutralLabel != null && onNeutral != null) {
            TextView neutralBtn = buildGlassActionRow(neutralLabel, false, density, v -> {
                dialog.dismiss();
                onNeutral.run();
            });
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(-1, -2);
            nLp.topMargin = Math.round(12 * density);
            root.addView(neutralBtn, nLp);
        }

        presentGlassDialog(dialog, root, 440, density);
        if (focusTarget != null) focusTarget.requestFocus();
    }

    private LinearLayout buildGlassDialogRoot(float density) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(22 * density);
        root.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF20D1729, 0xF5070D18});
        bg.setCornerRadius(18f * density);
        bg.setStroke(Math.max(1, Math.round(1.5f * density)), 0x487CD8FF);
        root.setBackground(bg);
        return root;
    }

    private TextView buildGlassActionRow(String label, boolean selected, float density, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv.setTypeface(UiFont.get(this, selected ? R.string.font_medium : R.string.font_regular));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setFocusable(true);
        tv.setClickable(true);
        int pH = Math.round(16 * density);
        int pV = Math.round(11 * density);
        tv.setPadding(pH, pV, pH, pV);
        tv.setSelected(selected);
        tv.setBackgroundResource(R.drawable.hyperos_row_bg);
        tv.setOnFocusChangeListener((v, hasFocus) -> v.animate().scaleX(hasFocus ? 1.02f : 1f).scaleY(hasFocus ? 1.02f : 1f)
                .setDuration(120).start());
        tv.setOnClickListener(onClick);
        return tv;
    }

    private void presentGlassDialog(Dialog dialog, LinearLayout root, int widthDp, float density) {
        if (isFinishing() || isDestroyed()) return;
        if (activeDialog != null && activeDialog.isShowing()) activeDialog.dismiss();
        activeDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (activeDialog == d) activeDialog = null;
        });
        root.setAlpha(0f);
        root.setScaleX(0.95f);
        root.setScaleY(0.95f);
        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(Math.round(widthDp * density), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170)
                .setInterpolator(new DecelerateInterpolator(1.5f)).start();
    }

    /** The picked app's name, its package when it is gone, or Off. */
    private String openOnStartLabel() {
        String pkg = choices.getString(OpenOnStart.KEY, "");
        if (pkg.isEmpty()) return getString(R.string.off);
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private static int indexOf(List<File> images, String name) {
        if (name == null) return -1;
        for (int i = 0; i < images.size(); i++) {
            if (images.get(i).getName().equals(name)) return i;
        }
        return -1;
    }

    /**
     * A choice was saved. Home rebuilds when it next resumes because the change count moved, whether these
     * settings are left with Back or with the remote's Home button (which cancels the activity result).
     */
    private void changed() {
        setResult(RESULT_OK);
        choices.edit().putLong(Config.SETTINGS_REVISION_KEY,
                choices.getLong(Config.SETTINGS_REVISION_KEY, 0) + 1).apply();
    }

    private void setAdvanced(boolean enabled) {
        advancedEffects = enabled;
        choices.edit().putBoolean("advanced_effects", enabled).apply();
        changed();
        refresh();
    }

    private void refresh() {
        for (int i = 0; i < columnChoices.length; i++) {
            columnChoices[i].setSelected(columns == i + 4);
        }
        for (int i = 0; i < rowChoices.length; i++) {
            rowChoices[i].setSelected(rowsBelowDock == i);
        }
        for (int i = 0; i < dockChoices.length; i++) {
            dockChoices[i].setSelected(dockOpacity == DOCK_OPACITIES[i]);
        }
        animationsChoice.setText(getString(R.string.animations_state,
                getString(animations ? R.string.on : R.string.off)));
        advancedChoice.setText(getString(R.string.advanced_effects_state,
                getString(advancedEffects ? R.string.on : R.string.off)));
        advancedChoice.setEnabled(animations);
        advancedChoice.setAlpha(animations ? 1f : 0.5f);
        String wallpaperCurrent = choices.getString(Config.WALLPAPER_CHOICE_KEY, null);
        wallpaperChoice.setText(getString(R.string.wallpaper_state,
                "none".equals(wallpaperCurrent) ? getString(R.string.wallpaper_none)
                        : wallpaperCurrent != null ? wallpaperCurrent
                        : getString(R.string.wallpaper_theme_default)));
        WeatherLocation.City weatherCity = WeatherLocation.get(this);
        weatherChoice.setText(getString(R.string.weather_location_state,
                weatherCity == null ? getString(R.string.weather_not_set) : weatherCity.label()));
        openOnStartChoice.setText(getString(R.string.open_on_start_state, openOnStartLabel()));
        followThemeChoice.setSelected(!hasOnTvChoices());
    }

    private boolean hasOnTvChoices() {
        return choices.contains("columns") || choices.contains(Config.ROWS_BELOW_DOCK_KEY)
                || choices.contains("animations") || choices.contains("advanced_effects")
                || choices.contains(Config.WALLPAPER_CHOICE_KEY) || choices.contains(Config.DOCK_OPACITY_KEY)
                || choices.contains(OpenOnStart.KEY);
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        if (activeDialog != null && activeDialog.isShowing()) activeDialog.dismiss();
        activeDialog = null;
        super.onDestroy();
    }
}
