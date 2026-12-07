package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Custom glassmorphism floating context menu displayed when holding OK on any app
 * in the dock or in the application library.
 */
public class GlassContextMenu {

    private static final String PREFS_NAME = "tv_home_prefs";
    private static final String KEY_DOCK_PACKAGES = "dock_apps_custom";
    private static final String PREFS_COLOR = "color_shortcuts";
    private static java.lang.ref.WeakReference<Dialog> activeDialogRef;

    static void dismissActive() {
        Dialog d = activeDialogRef != null ? activeDialogRef.get() : null;
        activeDialogRef = null;
        if (d != null && d.isShowing()) {
            try { d.dismiss(); } catch (Exception ignored) {}
        }
    }

    private static void trackDialog(Dialog dialog) {
        dismissActive();
        activeDialogRef = new java.lang.ref.WeakReference<>(dialog);
        dialog.setOnDismissListener(d -> {
            if (activeDialogRef != null && activeDialogRef.get() == d) activeDialogRef = null;
        });
    }

    public static boolean hasCustomDock(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_DOCK_PACKAGES, null);
        return raw != null && !raw.trim().isEmpty();
    }

    public static List<String> getCustomDock(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_DOCK_PACKAGES, null);
        if (raw == null || raw.trim().isEmpty()) {
            List<String> defaults = Config.load(context).dockApps;
            if (defaults != null && !defaults.isEmpty()) {
                return new ArrayList<>(defaults);
            }
            return new ArrayList<>(Arrays.asList(
                    "com.netflix.ninja",
                    "com.google.android.youtube.tv",
                    "com.cbs.ca",
                    "com.wbd.stream",
                    "com.crunchyroll.crunchyroid",
                    "com.android.mgstv"
            ));
        }
        String[] parts = raw.split(",");
        List<String> list = new ArrayList<>();
        for (String p : parts) {
            String clean = p.trim();
            if (!clean.isEmpty() && !list.contains(clean)) list.add(clean);
        }
        return list;
    }

    public static void setInDock(Context context, String pkg, boolean add) {
        if (pkg == null || pkg.isEmpty()) return;
        List<String> curDock = getCustomDock(context);
        if (add) {
            if (!curDock.contains(pkg)) curDock.add(pkg);
        } else {
            curDock.remove(pkg);
        }
        saveCustomDock(context, curDock);
        LibraryApps.save(context, pkg, add);
    }

    public static void saveCustomDock(Context context, List<String> list) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(list.get(i));
        }
        prefs.edit().putString(KEY_DOCK_PACKAGES, sb.toString()).apply();
    }

    public static boolean handleColorKeyEvent(Context context, KeyEvent event, boolean showUnassignedToast) {
        if (context == null || event == null) return false;
        String slot = colorSlotForEvent(event);
        if (slot == null) return false;
        int action = event.getAction();
        if (action == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0 && !event.isCanceled()) {
                launchColorSlot(context, slot, showUnassignedToast);
            }
            return true;
        }
        return action == KeyEvent.ACTION_UP;
    }

    public static boolean launchColorShortcut(Context context, int keyCode, boolean showUnassignedToast) {
        String slot = colorSlotForCodes(keyCode, 0);
        if (slot == null) return false;
        return launchColorSlot(context, slot, showUnassignedToast);
    }

    private static String colorSlotForEvent(KeyEvent event) {
        return colorSlotForCodes(event.getKeyCode(), event.getScanCode());
    }

    static String colorSlotForCodes(int keyCode, int scanCode) {
        // Linux evdev KEY_RED=398, KEY_GREEN=399, KEY_YELLOW=400, KEY_BLUE=401
        if (keyCode == KeyEvent.KEYCODE_PROG_RED || keyCode == 183
                || keyCode == KeyEvent.KEYCODE_F1 || keyCode == 131 || scanCode == 398) {
            return "red";
        } else if (keyCode == KeyEvent.KEYCODE_PROG_GREEN || keyCode == 184
                || keyCode == KeyEvent.KEYCODE_F2 || keyCode == 132 || scanCode == 399) {
            return "green";
        } else if (keyCode == KeyEvent.KEYCODE_PROG_YELLOW || keyCode == 185
                || keyCode == KeyEvent.KEYCODE_F3 || keyCode == 133 || scanCode == 400) {
            return "yellow";
        } else if (keyCode == KeyEvent.KEYCODE_PROG_BLUE || keyCode == 186
                || keyCode == KeyEvent.KEYCODE_F4 || keyCode == 134 || scanCode == 401) {
            return "blue";
        }
        return null;
    }

    private static String labelForColor(String colorKey) {
        if ("red".equals(colorKey)) return "Botón Rojo";
        if ("green".equals(colorKey)) return "Botón Verde";
        if ("yellow".equals(colorKey)) return "Botón Amarillo";
        if ("blue".equals(colorKey)) return "Botón Azul";
        return "Botón de Color";
    }

    private static String defaultPkgForColor(Context context, String colorKey) {
        if ("red".equals(colorKey)) return "com.google.android.youtube.tv";
        if ("green".equals(colorKey)) {
            PackageManager pm = context.getPackageManager();
            if (hasLaunchIntent(pm, "com.android.mgstv")) return "com.android.mgstv";
            if (hasLaunchIntent(pm, "com.xuper.netxxus")) return "com.xuper.netxxus";
            return "com.android.mgstv";
        }
        if ("yellow".equals(colorKey)) return "com.wbd.stream";
        if ("blue".equals(colorKey)) return "com.disney.disneyplus";
        return "";
    }

    private static boolean hasLaunchIntent(PackageManager pm, String pkg) {
        if (pm == null || pkg == null || pkg.isEmpty()) return false;
        return pm.getLeanbackLaunchIntentForPackage(pkg) != null
                || pm.getLaunchIntentForPackage(pkg) != null;
    }

    private static String resolveColorPkg(Context context, String colorKey) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_COLOR, Context.MODE_PRIVATE);
        String targetPkg = prefs.getString(colorKey, null);
        if (targetPkg == null || targetPkg.trim().isEmpty()) {
            return defaultPkgForColor(context, colorKey);
        }
        targetPkg = targetPkg.trim();
        // Self-heal legacy broken Xuper package to real installed Xuper TV (com.android.mgstv)
        if ("com.xuper.netxxus".equals(targetPkg)) {
            PackageManager pm = context.getPackageManager();
            if (!hasLaunchIntent(pm, targetPkg) && hasLaunchIntent(pm, "com.android.mgstv")) {
                return "com.android.mgstv";
            }
        }
        return targetPkg;
    }

    private static boolean launchColorSlot(Context context, String colorKey, boolean showUnassignedToast) {
        String colorName = labelForColor(colorKey);
        String targetPkg = resolveColorPkg(context, colorKey);
        if (targetPkg == null || targetPkg.isEmpty()) {
            if (showUnassignedToast) {
                Toast.makeText(context, colorName + " no tiene app asignada (Mantén OK sobre una app)", Toast.LENGTH_SHORT).show();
            }
            return showUnassignedToast;
        }
        PackageManager pm = context.getPackageManager();
        Intent launchIntent = pm.getLeanbackLaunchIntentForPackage(targetPkg);
        if (launchIntent == null) launchIntent = pm.getLaunchIntentForPackage(targetPkg);
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try {
                context.startActivity(launchIntent);
                return true;
            } catch (Exception ignored) {
                if (showUnassignedToast) Toast.makeText(context, "Error al iniciar aplicación asignada", Toast.LENGTH_SHORT).show();
            }
        } else if (showUnassignedToast) {
            Toast.makeText(context, "La app asignada a " + colorName + " no está instalada", Toast.LENGTH_SHORT).show();
        }
        return showUnassignedToast;
    }

    private static boolean isContextDead(Context context) {
        if (context == null) return true;
        if (context instanceof Activity) {
            Activity act = (Activity) context;
            return act.isFinishing() || act.isDestroyed();
        }
        return false;
    }

    public static void show(Context context, String pkg, String label, Drawable icon, Runnable onDockChanged) {
        if (isContextDead(context)) return;
        final Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        trackDialog(dialog);

        float density = context.getResources().getDisplayMetrics().density;
        int dp8 = Math.round(8 * density);
        int dp12 = Math.round(12 * density);
        int dp16 = Math.round(16 * density);
        int dp24 = Math.round(24 * density);

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp24, dp24, dp24, dp24);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(235, 14, 20, 32)); // Deep glass dark
        bg.setCornerRadius(18 * density);
        bg.setStroke(Math.round(1.5f * density), Color.argb(60, 255, 255, 255));
        layout.setBackground(bg);

        // Header: App icon + Label
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, dp16);

        ImageView ivIcon = new ImageView(context);
        ivIcon.setLayoutParams(new LinearLayout.LayoutParams(Math.round(48 * density), Math.round(48 * density)));
        if (icon != null) ivIcon.setImageDrawable(icon);
        header.addView(ivIcon);

        TextView tvTitle = new TextView(context);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.leftMargin = dp16;
        tvTitle.setLayoutParams(titleLp);
        tvTitle.setText(label != null ? label : pkg);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tvTitle.setTypeface(UiFont.get(context, R.string.font_medium));
        header.addView(tvTitle);

        layout.addView(header);

        // Divider
        View divider = new View(context);
        divider.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(1 * density)));
        divider.setBackgroundColor(Color.argb(35, 255, 255, 255));
        layout.addView(divider);

        List<String> dock = getCustomDock(context);
        final int dockIdx = dock.indexOf(pkg);
        final boolean isInDock = dockIdx >= 0;

        // Option 1: Add or Remove from Dock
        String opt1Text = isInDock ? "Quitar de la barra de inicio" : "Añadir a la barra de inicio";
        layout.addView(createMenuItem(context, opt1Text, density, v -> {
            dialog.dismiss();
            setInDock(context, pkg, !isInDock);
            Toast.makeText(context, isInDock ? "Eliminada de la barra de inicio" : "Añadida a la barra de inicio", Toast.LENGTH_SHORT).show();
            if (onDockChanged != null) onDockChanged.run();
        }));

        // Quick dock reorder (Left / Right) when docked with multiple apps
        if (isInDock && dock.size() > 1) {
            if (dockIdx > 0) {
                layout.addView(createMenuItem(context, "Mover a la izquierda", density, v -> {
                    dialog.dismiss();
                    List<String> cur = getCustomDock(context);
                    int i = cur.indexOf(pkg);
                    if (i > 0) {
                        java.util.Collections.swap(cur, i, i - 1);
                        saveCustomDock(context, cur);
                        if (onDockChanged != null) onDockChanged.run();
                    }
                }));
            }
            if (dockIdx < dock.size() - 1) {
                layout.addView(createMenuItem(context, "Mover a la derecha", density, v -> {
                    dialog.dismiss();
                    List<String> cur = getCustomDock(context);
                    int i = cur.indexOf(pkg);
                    if (i >= 0 && i < cur.size() - 1) {
                        java.util.Collections.swap(cur, i, i + 1);
                        saveCustomDock(context, cur);
                        if (onDockChanged != null) onDockChanged.run();
                    }
                }));
            }
        }

        // Option 2: Assign to Color Remote Button
        layout.addView(createMenuItem(context, "Asignar a Botón de Color Rápido", density, v -> {
            dialog.dismiss();
            showColorPicker(context, pkg, label);
        }));

        // Option 3: Open App Settings
        layout.addView(createMenuItem(context, "Abrir configuración de la aplicación", density, v -> {
            dialog.dismiss();
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(i);
            } catch (ActivityNotFoundException ex) {
                Toast.makeText(context, "No se pudo abrir la configuración", Toast.LENGTH_SHORT).show();
            }
        }));

        layout.setAlpha(0f);
        layout.setScaleX(0.95f);
        layout.setScaleY(0.95f);
        dialog.setContentView(layout);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(Math.round(420 * density), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
        layout.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();

        // Focus first item
        if (layout.getChildCount() > 2) {
            layout.getChildAt(2).requestFocus();
        }
    }

    private static void showColorPicker(Context context, String pkg, String label) {
        if (isContextDead(context)) return;
        final Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        trackDialog(dialog);

        float density = context.getResources().getDisplayMetrics().density;
        int dp16 = Math.round(16 * density);
        int dp24 = Math.round(24 * density);

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp24, dp24, dp24, dp24);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(240, 14, 20, 32));
        bg.setCornerRadius(18 * density);
        bg.setStroke(Math.round(1.5f * density), Color.argb(60, 255, 255, 255));
        layout.setBackground(bg);

        TextView tvTitle = new TextView(context);
        tvTitle.setText("Asignar botón de color a " + label);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tvTitle.setTypeface(UiFont.get(context, R.string.font_medium));
        tvTitle.setPadding(0, 0, 0, dp16);
        layout.addView(tvTitle);

        SharedPreferences prefs = context.getSharedPreferences(PREFS_COLOR, Context.MODE_PRIVATE);

        // 4 Color options
        String[] colors = {"red", "green", "yellow", "blue"};
        String[] names = {"Botón Rojo", "Botón Verde", "Botón Amarillo", "Botón Azul"};
        int[] colorDots = {0xFFFF3B30, 0xFF34C759, 0xFFFFCC00, 0xFF007AFF};

        for (int i = 0; i < 4; i++) {
            final String cKey = colors[i];
            final String cName = names[i];
            int dotColor = colorDots[i];
            String current = resolveColorPkg(context, cKey);
            boolean isCur = pkg.equals(current);

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setFocusable(true);
            row.setClickable(true);
            row.setPadding(Math.round(14 * density), Math.round(12 * density), Math.round(14 * density), Math.round(12 * density));

            GradientDrawable itemBg = new GradientDrawable();
            itemBg.setCornerRadius(10 * density);
            itemBg.setColor(Color.argb(20, 255, 255, 255));
            row.setBackground(itemBg);

            row.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) {
                    itemBg.setColor(Color.argb(80, 0, 229, 255));
                    v.setScaleX(1.03f);
                    v.setScaleY(1.03f);
                } else {
                    itemBg.setColor(Color.argb(20, 255, 255, 255));
                    v.setScaleX(1.0f);
                    v.setScaleY(1.0f);
                }
            });

            // Colored circle
            View dot = new View(context);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(Math.round(14 * density), Math.round(14 * density));
            dotLp.rightMargin = Math.round(12 * density);
            dot.setLayoutParams(dotLp);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(dotColor);
            dot.setBackground(dotBg);
            row.addView(dot);

            TextView text = new TextView(context);
            text.setText(cName + (isCur ? " (Asignado actualmente)" : ""));
            text.setTextColor(Color.WHITE);
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            row.addView(text);

            row.setOnClickListener(v -> {
                prefs.edit().putString(cKey, pkg).apply();
                Toast.makeText(context, label + " asignado a " + cName, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            });

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = Math.round(8 * density);
            row.setLayoutParams(rowLp);

            layout.addView(row);
        }

        dialog.setContentView(layout);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(Math.round(400 * density), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();

        if (layout.getChildCount() > 1) {
            layout.getChildAt(1).requestFocus();
        }
    }

    private static View createMenuItem(Context context, String text, float density, View.OnClickListener onClick) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTypeface(UiFont.get(context, R.string.font_regular));
        tv.setFocusable(true);
        tv.setClickable(true);
        tv.setPadding(Math.round(16 * density), Math.round(12 * density), Math.round(16 * density), Math.round(12 * density));

        GradientDrawable itemBg = new GradientDrawable();
        itemBg.setCornerRadius(10 * density);
        itemBg.setColor(Color.argb(20, 255, 255, 255));
        tv.setBackground(itemBg);

        tv.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                itemBg.setColor(Color.argb(70, 0, 229, 255));
                v.setScaleX(1.02f);
                v.setScaleY(1.02f);
            } else {
                itemBg.setColor(Color.argb(20, 255, 255, 255));
                v.setScaleX(1.0f);
                v.setScaleY(1.0f);
            }
        });

        tv.setOnClickListener(onClick);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(10 * density);
        tv.setLayoutParams(lp);

        return tv;
    }
}
