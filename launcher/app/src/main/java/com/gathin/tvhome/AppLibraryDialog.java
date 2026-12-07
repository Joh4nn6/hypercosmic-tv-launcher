package com.gathin.tvhome;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;

/** On-demand installed-app picker. Uses the launcher's glass resources; no backdrop capture or blur. */
final class AppLibraryDialog {
    /**
     * The catalogue, the labels and the icons load here, off the UI thread: each label and icon opens the app's
     * resources, and on a TCL G09 that froze Home for 60-140 ms (2 to 4 janky frames) every time the library opened.
     */
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "tv-library-scan");
        t.setDaemon(true);
        return t;
    });
    /** Labels kept between openings (LOADER thread only), until the app is updated. */
    private static final Map<String, Known> KNOWN = new HashMap<>();

    private static final class Known {
        final long updated;
        final String label;

        Known(long updated, String label) {
            this.updated = updated;
            this.label = label;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable dismissed;
    private final Runnable openLauncherSettings;
    private boolean closed;
    /** Only the latest load fills the catalogue, and it shows the popup if an opening is waiting. */
    private final LibraryLoads loads = new LibraryLoads();
    private final Activity activity;
    private final Predicate<String> onHome;
    private final Runnable changed;
    private final LinearLayout panel;
    private final boolean reducedMotion;
    private final boolean selectionMode;
    /** library_ok_opens without app_library_selection: OK opens every app, Add to Home is in the hold menu. */
    private final boolean okOpens;
    private final boolean animations;
    private final boolean rtl;
    private TextView instructions;
    private View btnLauncherSettings;
    private int totalApps;
    final PopupWindow popup;
    private final float density;
    private List<ResolveInfo> apps = new ArrayList<>();
    private String selectedPackage;
    private int selectedPosition;
    private int selectedOffset;
    private final Map<String, Long> installTimes = new HashMap<>();
    private final Map<String, String> labels = new HashMap<>();
    private long catalogTime;
    private PopupWindow actionPopup;
    private RecyclerView catalog;
    private FrameLayout shelf;
    private final int catalogWidth;
    private void stopHighlight() {
        if (catalog != null) catalog.stopScroll();
        catalog = null;
    }

    private GradientDrawable surface(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        bg.setStroke(dp(1), 0x18FFFFFF);
        return bg;
    }

    private void resize(int width, int height) {
        popup.setWidth(width);
        popup.setHeight(height);
        if (popup.isShowing()) popup.update(width, height);
    }

    /** library_excluded_apps (config.xml), never offered in the catalogue; empty by default, so existing
     *  setups are unaffected. See LibraryApps.excludedFromCatalog(). */
    private final Set<String> excludedApps;

    AppLibraryDialog(Activity activity, boolean animations, boolean reducedMotion, boolean selectionMode, boolean okOpens,
                     Predicate<String> onHome, Runnable changed, Runnable dismissed, Set<String> excludedApps) {
        this(activity, animations, reducedMotion, selectionMode, okOpens, onHome, changed, dismissed, excludedApps, null);
    }

    AppLibraryDialog(Activity activity, boolean animations, boolean reducedMotion, boolean selectionMode, boolean okOpens,
                     Predicate<String> onHome, Runnable changed, Runnable dismissed, Set<String> excludedApps,
                     Runnable openLauncherSettings) {
        this.activity = activity;
        this.animations = animations;
        this.rtl = activity.getResources().getBoolean(R.bool.rtl_app_grid);
        this.reducedMotion = reducedMotion;
        this.selectionMode = selectionMode;
        this.okOpens = okOpens && !selectionMode;
        this.onHome = onHome;
        this.changed = changed;
        this.dismissed = dismissed;
        this.excludedApps = excludedApps;
        this.openLauncherSettings = openLauncherSettings;
        density = activity.getResources().getDisplayMetrics().density;
        panel = new LinearLayout(activity);
        panel.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(12), dp(14), dp(12));
        panel.setBackground(surface(0xDC0A101B, 22));
        panel.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(22));
            }
        });
        panel.setClipToOutline(true);
        View decor = activity.getWindow().getDecorView();
        catalogWidth = Math.min(dp(860), Math.max(dp(200), decor.getWidth() - dp(48)));
        int width = catalogWidth;
        int height = dp(186);
        popup = new PopupWindow(panel, width, height, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setOnDismissListener(() -> {
            closed = true;
            dismissActions();
            stopHighlight();
            dismissed.run();
        });
    }

    void close() {
        dismissActions();
        if (popup.isShowing()) {
            popup.dismiss();
        } else if (!closed) {
            closed = true;   // still loading: it never shows
            dismissed.run();
        }
    }

    void show() {
        load(true);
    }

    private void reveal() {
        panel.setAlpha(0f);
        panel.setTranslationY(reducedMotion ? 0f : dp(16));
        popup.showAtLocation(activity.getWindow().getDecorView(), Gravity.CENTER, 0, 0);
        View container = panel.getRootView();
        if (container.getLayoutParams() instanceof WindowManager.LayoutParams) {
            WindowManager.LayoutParams params = (WindowManager.LayoutParams) container.getLayoutParams();
            params.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND;
            params.dimAmount = 0.42f;
            activity.getWindowManager().updateViewLayout(container, params);
        }
        panel.post(() -> {
            if (closed || !popup.isShowing()) return;
            panel.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .withLayer()
                    .setDuration(reducedMotion ? Motion.REDUCED_MS : 200)
                    .setInterpolator(new DecelerateInterpolator(1.5f))
                    .start();
        });
    }

    /** Called by the activity's existing package receiver; an uninstall cannot leave a stale action. */
    /** Packages with a leanback entry, from the last refresh. */
    private final java.util.Set<String> tvPackages = new java.util.HashSet<>();

    void refresh() {
        load(false);
    }

    /**
     * Reads the catalogue on LOADER, then fills it on the UI thread. reveal: from opening the library; the popup
     * appears once the latest load has filled it, even when a refresh replaced the opening's own load.
     */
    private void load(boolean reveal) {
        dismissActions();
        int load = loads.start(reveal);
        PackageManager pm = activity.getPackageManager();
        String self = activity.getPackageName();
        LOADER.execute(() -> {
            Map<String, ResolveInfo> unique = new LinkedHashMap<>();
            Set<String> tv = new HashSet<>();
            int flags = PackageManager.MATCH_ALL;
            // Prefer the TV entry when an app declares both categories.
            for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), flags)) {
                    if (info.activityInfo == null || !info.activityInfo.exported) continue;
                    String pkg = info.activityInfo.packageName;
                    if (Intent.CATEGORY_LEANBACK_LAUNCHER.equals(category)) tv.add(pkg);
                    if (!pkg.equals(self) && !LibraryApps.excludedFromCatalog(excludedApps, pkg) && !unique.containsKey(pkg)) unique.put(pkg, info);
                }
            }
            Map<String, String> names = new HashMap<>();
            Map<String, Long> installed = new HashMap<>();
            for (Map.Entry<String, ResolveInfo> entry : unique.entrySet()) {
                String pkg = entry.getKey();
                long updated = 0;
                try {
                    PackageInfo info = pm.getPackageInfo(pkg, 0);
                    installed.put(pkg, info.firstInstallTime);
                    updated = info.lastUpdateTime;
                } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
                    installed.put(pkg, 0L);
                }
                Known known = KNOWN.get(pkg);
                if (known == null || known.updated != updated) {
                    known = new Known(updated, loadLabel(pm, entry.getValue()));
                    KNOWN.put(pkg, known);
                }
                names.put(pkg, known.label);
            }
            KNOWN.keySet().retainAll(unique.keySet());
            final List<ResolveInfo> resolvedList = new ArrayList<>(unique.values());
            AppIconHelper.prewarmCatalogue(activity, resolvedList);
            main.post(() -> {
                if (closed || !loads.isLatest(load)) return;
                tvPackages.clear();
                tvPackages.addAll(tv);
                installTimes.clear();
                installTimes.putAll(installed);
                labels.clear();
                labels.putAll(names);
                fill(resolvedList);
                if (loads.takeReveal()) reveal();
            });
        });
    }

    private void fill(List<ResolveInfo> catalogue) {
        totalApps = catalogue.size();
        apps = catalogue;
        Map<String, Boolean> home = new HashMap<>();
        for (ResolveInfo app : apps) {
            String pkg = app.activityInfo.packageName;
            home.put(pkg, onHome.test(pkg));
        }
        catalogTime = System.currentTimeMillis();
        Collator collator = Collator.getInstance();
        apps.sort((a, b) -> {
            String pa = a.activityInfo.packageName, pb = b.activityInfo.packageName;
            if (selectionMode) return LibraryApps.compareCatalog(home.get(pa), label(a), pa,
                    home.get(pb), label(b), pb, collator);
            int priority = LibraryApps.comparePriority(home.get(pa), installTimes.get(pa),
                    home.get(pb), installTimes.get(pb), catalogTime);
            if (priority != 0) return priority;
            int byLabel = collator.compare(label(a), label(b));
            return byLabel != 0 ? byLabel : pa.compareTo(pb);
        });
        showCatalog();
    }

    private String label(ResolveInfo app) {
        String pkg = app.activityInfo.packageName;
        String cached = labels.get(pkg);
        if (cached != null) return cached;
        String value = loadLabel(activity.getPackageManager(), app);
        labels.put(pkg, value);
        return value;
    }

    private static String loadLabel(PackageManager pm, ResolveInfo app) {
        String pkg = app.activityInfo.packageName;
        try { return Cards.cleanLabel(String.valueOf(app.loadLabel(pm)), pkg); }
        catch (RuntimeException unavailable) { return pkg; }
    }

    /** Clean Play Store icon + translucent metallic style from persistent cache or multi-waiter async load. */
    private void bindCardIcon(ImageView iconView, View cardView, ResolveInfo app) {
        String pkg = app.activityInfo.packageName;
        cardView.setTag(pkg);
        AppIconHelper.CachedIcon hit = AppIconHelper.getCached(pkg);
        if (hit != null) {
            iconView.setImageDrawable(AppIconHelper.prepareBitmapFilter(hit.cleanIcon));
            AppAdapter.applyCardVisuals(cardView, hit.style, false, cardView.isFocused(), density);
            return;
        }
        iconView.setImageDrawable(null);
        AppIconHelper.loadAsync(activity, app, 0L, loaded -> {
            if (closed || !pkg.equals(cardView.getTag())) return;
            iconView.setImageDrawable(AppIconHelper.prepareBitmapFilter(loaded.cleanIcon));
            AppAdapter.applyCardVisuals(cardView, loaded.style, false, cardView.isFocused(), density);
        });
    }

    private void heading(String text) {
        TextView title = text(text, 18, 0xFFFFFFFF);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(12), dp(10), dp(12), dp(8));
        panel.addView(title, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Reuse translated actions instead of shipping another hint in every locale. */
    private String hint(boolean home) {
        if (selectionMode) return activity.getString(android.R.string.ok) + ": "
                + activity.getString(home ? R.string.library_remove_shortcut : R.string.library_add_home);
        return activity.getString(home || okOpens ? R.string.library_hint_open : R.string.library_hint_add);
    }

    private TextView buildHeaderPill(int iconRes, int labelRes, View.OnClickListener onClick) {
        TextView pill = new TextView(activity);
        pill.setText(labelRes);
        pill.setTextSize(12);
        pill.setTextColor(0xEEFFFFFF);
        pill.setTypeface(UiFont.get(activity, R.string.font_medium));
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setSingleLine(true);
        pill.setFocusable(true);
        pill.setFocusableInTouchMode(true);
        pill.setClickable(true);
        pill.setPadding(dp(12), dp(6), dp(14), dp(6));
        Drawable d = activity.getDrawable(iconRes);
        if (d != null) {
            d = d.mutate();
            d.setBounds(0, 0, dp(16), dp(16));
            d.setTint(0xE6FFFFFF);
            pill.setCompoundDrawables(d, null, null, null);
            pill.setCompoundDrawablePadding(dp(7));
        }
        AppAdapter.BrandStyle pillStyle = new AppAdapter.BrandStyle(0xCC162235, 0xE00C1320, 0x4C80A8D0, 0xFF66D8FF);
        pill.setBackground(pillStyle.getDrawable(false, density, pill.getResources()));
        pill.setOnFocusChangeListener((v, focused) -> {
            pill.setBackground(pillStyle.getDrawable(focused, density, pill.getResources()));
            v.animate().scaleX(focused ? 1.05f : 1f).scaleY(focused ? 1.05f : 1f)
                    .setDuration(reducedMotion ? Motion.REDUCED_MS : 140).start();
        });
        pill.setOnKeyListener((v, key, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN && key == KeyEvent.KEYCODE_DPAD_DOWN && catalog != null) {
                restoreCardFocus();
                return true;
            }
            return event.getAction() == KeyEvent.ACTION_DOWN && key == KeyEvent.KEYCODE_DPAD_UP;
        });
        pill.setOnClickListener(onClick);
        return pill;
    }

    private void showCatalog() {
        stopHighlight();
        resize(catalogWidth, dp(186));
        panel.removeAllViews();
        LinearLayout header = new LinearLayout(activity);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(10), dp(2), dp(10), dp(6));

        TextView title = text(activity.getString(R.string.app_library), 21, Color.WHITE);
        title.setGravity(Gravity.CENTER_VERTICAL | (rtl ? Gravity.END : Gravity.START));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(34), 1));

        TextView count = text(activity.getResources().getQuantityString(
                R.plurals.library_app_count, totalApps, totalApps), 12, 0x99FFFFFF);
        count.setSingleLine(true);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(-2, -2);
        countLp.setMarginEnd(dp(14));
        header.addView(count, countLp);

        final int tvSettingsId = View.generateViewId();
        final int launcherSettingsId = View.generateViewId();
        final int catalogId = View.generateViewId();

        TextView btnTvSettings = buildHeaderPill(R.drawable.ic_settings, R.string.settings, v -> {
            close();
            try {
                activity.startActivity(SystemSettings.intent(activity, Settings.ACTION_SETTINGS));
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(activity, R.string.not_available, Toast.LENGTH_SHORT).show();
            }
        });
        btnTvSettings.setId(tvSettingsId);
        LinearLayout.LayoutParams tvSetLp = new LinearLayout.LayoutParams(-2, -2);
        tvSetLp.setMarginEnd(dp(8));
        header.addView(btnTvSettings, tvSetLp);

        TextView launcherPill = buildHeaderPill(R.drawable.ic_home_settings, R.string.launcher_settings, v -> {
            close();
            if (openLauncherSettings != null) {
                openLauncherSettings.run();
            } else {
                activity.startActivity(new Intent(activity, LauncherSettingsActivity.class));
            }
        });
        launcherPill.setId(launcherSettingsId);
        btnLauncherSettings = launcherPill;
        header.addView(launcherPill, new LinearLayout.LayoutParams(-2, -2));

        btnTvSettings.setNextFocusLeftId(tvSettingsId);
        btnTvSettings.setNextFocusRightId(launcherSettingsId);
        btnTvSettings.setNextFocusUpId(tvSettingsId);
        btnTvSettings.setNextFocusDownId(catalogId);

        launcherPill.setNextFocusLeftId(tvSettingsId);
        launcherPill.setNextFocusRightId(launcherSettingsId);
        launcherPill.setNextFocusUpId(launcherSettingsId);
        launcherPill.setNextFocusDownId(catalogId);

        View.OnKeyListener pillKeyListener = (v, key, event) -> {
            if (GlassContextMenu.handleColorKeyEvent(activity, event, true)) return true;
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (key == KeyEvent.KEYCODE_DPAD_UP) return true;
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                restoreCardFocus();
                return true;
            }
            if (v == btnTvSettings && key == KeyEvent.KEYCODE_DPAD_LEFT) return true;
            if (v == launcherPill && key == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            return false;
        };
        btnTvSettings.setOnKeyListener(pillKeyListener);
        launcherPill.setOnKeyListener(pillKeyListener);

        panel.addView(header, new LinearLayout.LayoutParams(-1, dp(42)));
        instructions = text(hint(false), 12, 0x99FFFFFF);
        instructions.setSingleLine(true);
        instructions.setEllipsize(TextUtils.TruncateAt.END);
        instructions.setPadding(dp(10), 0, dp(10), dp(6));
        panel.addView(instructions, new LinearLayout.LayoutParams(-1, dp(22)));
        panel.setFocusableInTouchMode(apps.isEmpty());
        if (apps.isEmpty()) {
            instructions.setVisibility(View.GONE);
            heading(activity.getString(R.string.library_empty));
            panel.setFocusableInTouchMode(true);
            panel.requestFocus();
            return;
        }
        shelf = new FrameLayout(activity);
        shelf.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        shelf.setClipChildren(false);
        shelf.setClipToPadding(false);
        RecyclerView list = new RecyclerView(activity);
        list.setId(catalogId);
        list.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        catalog = list;
        list.setLayoutManager(new LinearLayoutManager(activity, RecyclerView.HORIZONTAL, false) {
            @Override protected boolean isLayoutRTL() { return rtl; }

            @Override
            public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                int count = getItemCount();
                if (count == 0) return super.onInterceptFocusSearch(focused, direction);
                int forwardDir = rtl ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
                int backwardDir = rtl ? View.FOCUS_RIGHT : View.FOCUS_LEFT;
                if (direction == forwardDir || direction == backwardDir) {
                    View child = findContainingItemView(focused);
                    int pos = child != null ? getPosition(child) : RecyclerView.NO_POSITION;
                    if (pos != RecyclerView.NO_POSITION) {
                        int next = resolveHorizontalFocusTarget(pos, count, direction == forwardDir);
                        if (next < 0) return focused;
                        View nextView = findViewByPosition(next);
                        if (nextView != null) return nextView;
                        scrollAndFocusPosition(list, next);
                    }
                    return focused;
                }
                if (direction == View.FOCUS_UP && btnLauncherSettings != null) {
                    return btnLauncherSettings;
                }
                if (direction == View.FOCUS_DOWN) {
                    return focused;
                }
                return super.onInterceptFocusSearch(focused, direction);
            }
        });
        list.setHasFixedSize(true);
        list.setItemViewCacheSize(14);
        list.setItemAnimator(null);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setClipToPadding(false);
        list.setClipChildren(false);
        list.setHorizontalFadingEdgeEnabled(false);
        list.setPadding(dp(12), dp(10), dp(12), dp(10));
        list.setAdapter(new Catalog());
        shelf.addView(list, new FrameLayout.LayoutParams(-1, -1));
        panel.addView(shelf, new LinearLayout.LayoutParams(-1, 0, 1));
        int position = Math.min(selectedPosition, apps.size() - 1);
        for (int i = 0; i < apps.size(); i++) {
            if (apps.get(i).activityInfo.packageName.equals(selectedPackage)) { position = i; break; }
        }
        ((LinearLayoutManager) list.getLayoutManager()).scrollToPositionWithOffset(position, selectedOffset);
        final int target = position;
        list.post(() -> {
            if (catalog != list || !popup.isShowing()) return;
            RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(target);
            if (holder != null) holder.itemView.requestFocus();
        });
    }

    private void dismissActions() {
        PopupWindow menu = actionPopup;
        actionPopup = null;
        if (menu != null) menu.dismiss();
    }

    private void restoreCardFocus() {
        if (catalog == null || !popup.isShowing()) return;
        catalog.post(() -> {
            if (catalog == null || !popup.isShowing() || actionPopup != null) return;
            RecyclerView.ViewHolder holder = catalog.findViewHolderForAdapterPosition(selectedPosition);
            if (holder != null) holder.itemView.requestFocus();
        });
    }

    private void changeHome(ResolveInfo app, boolean add) {
        String pkg = app.activityInfo.packageName;
        if (!LibraryApps.save(activity, pkg, add)) {
            Toast.makeText(activity, R.string.library_save_failed, Toast.LENGTH_LONG).show();
            return;
        }
        GlassContextMenu.setInDock(activity, pkg, add);
        if (selectionMode) {
            updateSelectionFocus(app, add);
            changed.run();
            fill(new ArrayList<>(apps));
            return;
        }
        selectedOffset = 0;
        if (add && catalog != null) {
            RecyclerView.ViewHolder holder = catalog.findViewHolderForAdapterPosition(selectedPosition);
            if (holder != null) {
                View card = holder.itemView;
                RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) card.getLayoutParams();
                selectedOffset = rtl
                        ? catalog.getWidth() - catalog.getPaddingRight()
                            - catalog.getLayoutManager().getDecoratedRight(card) - params.rightMargin
                        : catalog.getLayoutManager().getDecoratedLeft(card)
                            - params.leftMargin - catalog.getPaddingLeft();
            }
            // Advance through missing shortcuts instead of following the newly checked app
            // into the Home group. Preserve its screen slot when the catalogue is rebuilt.
            int next = LibraryApps.nextFocus(selectedPosition, apps.size(),
                    index -> !onHome.test(apps.get(index).activityInfo.packageName));
            if (next >= 0) {
                selectedPackage = apps.get(next).activityInfo.packageName;
                selectedPosition = next;
            }
        }
        dismissActions();
        changed.run();
        refresh();
    }

    private void updateSelectionFocus(ResolveInfo app, boolean add) {
        int position = apps.indexOf(app);
        int next = add ? -1 : LibraryApps.nextAfterRemoval(position, apps.size());
        selectedOffset = 0;
        if (!add && catalog != null) {
            RecyclerView.ViewHolder holder = catalog.findViewHolderForAdapterPosition(position);
            if (holder != null) {
                View card = holder.itemView;
                RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) card.getLayoutParams();
                selectedOffset = rtl
                        ? catalog.getWidth() - catalog.getPaddingRight()
                            - catalog.getLayoutManager().getDecoratedRight(card) - params.rightMargin
                        : catalog.getLayoutManager().getDecoratedLeft(card)
                            - params.leftMargin - catalog.getPaddingLeft();
            }
        }
        selectedPackage = next >= 0 ? apps.get(next).activityInfo.packageName : app.activityInfo.packageName;
    }

    private void open(ResolveInfo app) {
        close();
        Intent intent = new Intent(Intent.ACTION_MAIN).setComponent(
                new ComponentName(app.activityInfo.packageName, app.activityInfo.name));
        // TV apps keep the leanback launch intent, so an app already running resumes instead of restarting.
        if (tvPackages.contains(app.activityInfo.packageName)) intent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            activity.startActivity(intent);
            if (animations && !reducedMotion) {
                activity.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit);
            }
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(activity, activity.getString(R.string.cant_open, label(app)), Toast.LENGTH_SHORT).show();
        }
    }

    private void showActions(ResolveInfo app, View anchor) {
        dismissActions();
        selectedPackage = app.activityInfo.packageName;
        String pkg = selectedPackage;
        View menuPanel = activity.getLayoutInflater().inflate(R.layout.popup_inputs, panel, false);
        LinearLayout rows = menuPanel.findViewById(R.id.rows);
        PopupWindow menu = new PopupWindow(menuPanel, dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        actionPopup = menu;
        menu.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        menu.setOutsideTouchable(true);
        menu.setAnimationStyle(0);
        menu.setElevation(0f);
        menu.setOnDismissListener(() -> {
            if (actionPopup == menu) actionPopup = null;
            restoreCardFocus();
        });
        addAction(rows, R.string.library_open, () -> open(app));
        boolean home = onHome.test(pkg);
        addAction(rows, home ? R.string.library_remove_shortcut : R.string.library_add_home,
                () -> changeHome(app, !home));
        Intent info = SystemSettings.appInfo(activity, pkg);
        if (info != null) addAction(rows, R.string.library_app_info, () -> {
            close();
            try {
                activity.startActivity(info);
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(activity, activity.getString(R.string.cant_open, label(app)), Toast.LENGTH_SHORT).show();
            }
        });
        int menuWidth = dp(220);
        for (int i = 0; i < rows.getChildCount(); i++) {
            TextView title = rows.getChildAt(i).findViewById(R.id.title);
            menuWidth = Math.max(menuWidth, (int) Math.ceil(title.getPaint().measureText(title.getText().toString())) + dp(58));
            title.setEllipsize(TextUtils.TruncateAt.END);
        }
        menuWidth = Math.min(menuWidth, panel.getWidth() - dp(24));
        menu.setWidth(menuWidth);
        menuPanel.measure(View.MeasureSpec.makeMeasureSpec(menuWidth, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        int[] panelLocation = new int[2];
        panel.getLocationOnScreen(panelLocation);
        Rect screen = new Rect(panelLocation[0], panelLocation[1],
                panelLocation[0] + panel.getWidth(), panelLocation[1] + panel.getHeight());
        int x = Math.max(screen.left + dp(12), Math.min(location[0] + anchor.getWidth() - dp(12), screen.right - menuWidth - dp(12)));
        int y = Math.max(screen.top + dp(12), Math.min(location[1] + dp(8), screen.bottom - menuPanel.getMeasuredHeight() - dp(12)));
        menuPanel.setAlpha(0f);
        menuPanel.setPivotY(0f);
        menuPanel.setScaleY(0.92f);
        menuPanel.setTranslationY(-dp(8));
        menu.showAtLocation(activity.getWindow().getDecorView(), Gravity.TOP | Gravity.START, x, y);
        menuPanel.animate().alpha(1f).scaleY(1f).translationY(0f).setDuration(reducedMotion ? Motion.REDUCED_MS : 220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        rows.getChildAt(0).requestFocus();
    }

    private void addAction(LinearLayout rows, int label, Runnable action) {
        View row = activity.getLayoutInflater().inflate(R.layout.item_input, rows, false);
        ((TextView) row.findViewById(R.id.title)).setText(label);
        row.setFocusableInTouchMode(true);
        row.findViewById(R.id.icon).setVisibility(View.GONE);
        row.findViewById(R.id.dot).setVisibility(View.GONE);
        row.findViewById(R.id.status).setVisibility(View.GONE);
        row.setOnClickListener(v -> action.run());
        rows.addView(row);
        row.setOnKeyListener((v, key, event) -> {
            int index = rows.indexOfChild(v);
            return event.getAction() == KeyEvent.ACTION_DOWN && (key == KeyEvent.KEYCODE_DPAD_LEFT
                    || key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_UP && index == 0
                    || key == KeyEvent.KEYCODE_DPAD_DOWN && index == rows.getChildCount() - 1);
        });
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_FIRST_STRONG);
        view.setGravity(rtl ? Gravity.END : Gravity.START);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(UiFont.get(activity, R.string.font_medium));
        view.setLetterSpacing(0.01f);
        view.setIncludeFontPadding(false);
        return view;
    }

    static int resolveHorizontalFocusTarget(int currentPos, int count, boolean forward) {
        if (currentPos < 0 || count <= 0) return -1;
        int next = currentPos + (forward ? 1 : -1);
        return (next >= 0 && next < count) ? next : -1;
    }

    private void scrollAndFocusPosition(RecyclerView targetList, int targetIdx) {
        if (targetList == null || targetIdx < 0) return;
        targetList.scrollToPosition(targetIdx);
        targetList.post(() -> {
            if (catalog != targetList || !popup.isShowing()) return;
            RecyclerView.ViewHolder vh = targetList.findViewHolderForAdapterPosition(targetIdx);
            if (vh != null) vh.itemView.requestFocus();
        });
    }

    private int dp(int value) { return Math.round(value * density); }

    private final class Catalog extends RecyclerView.Adapter<Row> {
        @NonNull @Override public Row onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            FrameLayout row = new FrameLayout(activity);
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(dp(146), dp(60));
            params.setMargins(dp(6), dp(4), dp(6), dp(4));
            row.setLayoutParams(params);
            row.setFocusableInTouchMode(true);
            row.setClickable(true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                row.setDefaultFocusHighlightEnabled(false);
            }
            row.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                            AppAdapter.CARD_CORNER_RADIUS_DP * density);
                }
            });
            row.setClipToOutline(true);

            LinearLayout content = new LinearLayout(activity);
            content.setOrientation(LinearLayout.HORIZONTAL);
            content.setGravity(Gravity.CENTER);
            content.setPadding(dp(11), dp(6), dp(11), dp(6));
            row.addView(content, new FrameLayout.LayoutParams(-1, -1));

            ImageView icon = new ImageView(activity);
            icon.setId(R.id.icon);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            content.addView(icon, new LinearLayout.LayoutParams(dp(32), dp(32)));

            TextView name = text("", 12, 0xF5FFFFFF);
            name.setId(R.id.title);
            name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setMaxWidth(dp(86));
            name.setShadowLayer(3f, 0f, 1f, 0x80000000);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
            nameParams.setMarginStart(dp(8));
            content.addView(name, nameParams);

            View shimmer = new View(activity);
            shimmer.setId(R.id.shimmer);
            shimmer.setBackgroundResource(R.drawable.shimmer_specular);
            shimmer.setVisibility(View.GONE);
            row.addView(shimmer, new FrameLayout.LayoutParams(dp(116), dp(148), Gravity.CENTER));

            View check = new View(activity);
            check.setId(R.id.dot);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            check.setBackground(dotBg);
            FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(dp(6), dp(6), Gravity.TOP | Gravity.END);
            badge.setMargins(0, dp(6), dp(6), 0);
            row.addView(check, badge);

            // Keep the fine LED rim above the card content and shimmer, without intercepting D-pad input.
            View focusLed = new View(activity);
            focusLed.setId(R.id.focusLed);
            focusLed.setFocusable(false);
            focusLed.setClickable(false);
            focusLed.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(focusLed, new FrameLayout.LayoutParams(-1, -1));
            return new Row(row);
        }

        @Override public void onBindViewHolder(@NonNull Row holder, int position) {
            holder.itemView.clearAnimation();
            holder.itemView.setTranslationX(0f);
            holder.itemView.setTranslationY(0f);
            ResolveInfo app = apps.get(position);
            String pkg = app.activityInfo.packageName;
            ImageView iconView = holder.itemView.findViewById(R.id.icon);
            View shimmer = holder.itemView.findViewById(R.id.shimmer);
            AppIconHelper.stopShimmer(shimmer);

            bindCardIcon(iconView, holder.itemView, app);
            TextView name = holder.itemView.findViewById(R.id.title);
            name.setText(label(app));
            name.setEllipsize(TextUtils.TruncateAt.END);

            boolean home = onHome.test(pkg);
            boolean recent = !selectionMode && LibraryApps.recent(installTimes.getOrDefault(pkg, 0L), catalogTime);
            AppIconHelper.CachedIcon cached = AppIconHelper.getCached(pkg);
            AppAdapter.BrandStyle style = cached != null ? cached.style : AppIconHelper.peekStyle(pkg);
            boolean focused = holder.itemView.isFocused();
            AppAdapter.applyCardVisuals(holder.itemView, style, false, focused, density);
            holder.itemView.setScaleX(focused ? 1.05f : 1f);
            holder.itemView.setScaleY(focused ? 1.05f : 1f);
            holder.itemView.setTranslationY(focused ? -3f * density : 0f);
            holder.itemView.setAlpha(focused ? 1f : 0.90f);

            View check = holder.itemView.findViewById(R.id.dot);
            if (check.getBackground() instanceof GradientDrawable) {
                ((GradientDrawable) check.getBackground()).setColor(home ? 0xFF70E8B0 : 0xFF66C8FF);
            }
            check.setVisibility(home || recent ? View.VISIBLE : View.GONE);

            holder.itemView.setOnClickListener(v -> open(app));
            holder.itemView.setOnLongClickListener(v -> {
                AppIconHelper.CachedIcon latest = AppIconHelper.getCached(pkg);
                Drawable appIcon = latest != null ? latest.rawIcon : null;
                GlassContextMenu.show(activity, pkg, label(app), appIcon, () -> {
                    if (changed != null) changed.run();
                    notifyItemChanged(holder.getBindingAdapterPosition());
                });
                return true;
            });
            holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                v.animate().cancel();
                AppIconHelper.stopFocusBreathing(v);
                AppIconHelper.CachedIcon cachedStyle = AppIconHelper.getCached(pkg);
                AppAdapter.BrandStyle curStyle = cachedStyle != null ? cachedStyle.style : AppIconHelper.peekStyle(pkg);
                AppAdapter.updateFocusVisualsFast(v, curStyle, hasFocus, density);
                if (hasFocus) {
                    selectedPackage = pkg;
                    instructions.setText(hint(onHome.test(pkg)));
                    int index = holder.getBindingAdapterPosition();
                    if (index != RecyclerView.NO_POSITION) selectedPosition = index;
                    v.setTranslationZ(8f * density);
                    v.animate()
                            .scaleX(1.05f)
                            .scaleY(1.05f)
                            .translationY(-3f * density)
                            .alpha(1f)
                            .setDuration(reducedMotion ? Motion.REDUCED_MS : 95)
                            .setInterpolator(new DecelerateInterpolator())
                            .withEndAction(() -> {
                                if (v.hasFocus() && v.isAttachedToWindow() && animations && !reducedMotion && !closed) {
                                    AppIconHelper.startFocusBreathing(v, v.findViewById(R.id.focusLed), 1.05f, density);
                                }
                            })
                            .start();
                    if (animations && !reducedMotion && !closed) {
                        AppIconHelper.playDiagonalShimmer(shimmer, density, 145f);
                    }
                } else {
                    AppIconHelper.stopShimmer(shimmer);
                    v.setTranslationZ(0f);
                    v.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .translationY(0f)
                            .alpha(0.90f)
                            .setDuration(reducedMotion ? Motion.REDUCED_MS : 85)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                }
            });
            holder.itemView.setOnKeyListener((v, key, event) -> {
                if (GlassContextMenu.handleColorKeyEvent(activity, event, true)) return true;
                if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (key == KeyEvent.KEYCODE_DPAD_UP) {
                    if (btnLauncherSettings != null) btnLauncherSettings.requestFocus();
                    return true;
                }
                if (key == KeyEvent.KEYCODE_DPAD_DOWN) return true;
                int index = holder.getBindingAdapterPosition();
                if (index == RecyclerView.NO_POSITION) return false;
                boolean forward = rtl ? key == KeyEvent.KEYCODE_DPAD_LEFT : key == KeyEvent.KEYCODE_DPAD_RIGHT;
                boolean backward = rtl ? key == KeyEvent.KEYCODE_DPAD_RIGHT : key == KeyEvent.KEYCODE_DPAD_LEFT;
                if (forward || backward) {
                    int next = resolveHorizontalFocusTarget(index, apps.size(), forward);
                    if (next < 0) return true;
                    if (catalog != null && catalog.findViewHolderForAdapterPosition(next) == null) {
                        scrollAndFocusPosition(catalog, next);
                        return true;
                    }
                }
                return false;
            });
        }
        @Override public void onViewRecycled(@NonNull Row holder) {
            super.onViewRecycled(holder);
            AppIconHelper.stopShimmer(holder.itemView.findViewById(R.id.shimmer));
            AppIconHelper.stopFocusBreathing(holder.itemView);
        }
        @Override public void onViewDetachedFromWindow(@NonNull Row holder) {
            super.onViewDetachedFromWindow(holder);
            AppIconHelper.stopShimmer(holder.itemView.findViewById(R.id.shimmer));
            AppIconHelper.stopFocusBreathing(holder.itemView);
        }

        @Override public void onViewAttachedToWindow(@NonNull Row holder) {
            super.onViewAttachedToWindow(holder);
            if (holder.itemView.hasFocus() && animations && !reducedMotion) {
                holder.itemView.post(() -> {
                    if (holder.itemView.isAttachedToWindow() && holder.itemView.hasFocus() && !closed) {
                        AppIconHelper.startFocusBreathing(holder.itemView,
                                holder.itemView.findViewById(R.id.focusLed), 1.05f, density);
                    }
                });
            }
        }
        @Override public int getItemCount() { return apps.size(); }
    }

    private static final class Row extends RecyclerView.ViewHolder {
        Row(View view) { super(view); }
    }
}
