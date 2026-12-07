package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Native Smart TV OS-grade Icon Loader, Transparent Mark Extractor, Persistent Cache & Metallic Styler.
 * Shared across Home Dock, App Library, and Context Menu so every surface looks uniform and opens in <16 ms.
 */
final class AppIconHelper {

    static final class CachedIcon {
        final long updatedTime;
        final Drawable cleanIcon;
        final Drawable rawIcon;
        final AppAdapter.BrandStyle style;

        CachedIcon(long updatedTime, Drawable cleanIcon, Drawable rawIcon, AppAdapter.BrandStyle style) {
            this.updatedTime = updatedTime;
            this.cleanIcon = cleanIcon;
            this.rawIcon = rawIcon;
            this.style = style;
        }
    }

    interface IconCallback {
        void onReady(CachedIcon cached);
    }

    private static final ExecutorService ICON_POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "tv-icon-worker");
        t.setPriority(Thread.NORM_PRIORITY);
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService PREWARM_POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "tv-icon-prewarm");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        return t;
    });

    private static final class MainHolder {
        static final Handler MAIN = new Handler(Looper.getMainLooper());
    }
    // Raw source artwork plus the processed transparent mark can vary greatly in size between apps.
    // Bound by bitmap memory, not by the number of installed packages.
    private static final int ICON_CACHE_KB = 12 * 1024;
    private static final int DISK_CACHE_SCHEMA = 2;
    private static final LruCache<String, CachedIcon> CACHE = new LruCache<String, CachedIcon>(ICON_CACHE_KB) {
        @Override
        protected int sizeOf(String key, CachedIcon value) {
            long bytes = drawableBytes(value.rawIcon) + drawableBytes(value.cleanIcon);
            return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, (bytes + 1023L) / 1024L));
        }
    };
    private static final Map<String, CachedIcon> DOCK_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> PINNED_DOCK_PACKAGES = ConcurrentHashMap.newKeySet();
    private static final Map<String, AppAdapter.BrandStyle> STYLE_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, CopyOnWriteArrayList<IconCallback>> IN_FLIGHT = new ConcurrentHashMap<>();

    private AppIconHelper() {}

    /** Pins Home dock packages so catalogue prewarming never evicts dock logos across Settings returns. */
    static void setPinnedDockPackages(@Nullable Collection<String> pkgs) {
        PINNED_DOCK_PACKAGES.clear();
        if (pkgs != null) {
            for (String pkg : pkgs) {
                if (pkg != null && !pkg.isEmpty()) PINNED_DOCK_PACKAGES.add(pkg);
            }
        }
        DOCK_CACHE.keySet().retainAll(PINNED_DOCK_PACKAGES);
        for (String pkg : PINNED_DOCK_PACKAGES) {
            if (DOCK_CACHE.size() >= 12) break;
            CachedIcon warm = CACHE.get(pkg);
            if (warm != null) DOCK_CACHE.putIfAbsent(pkg, warm);
        }
    }

    /** Removes stale cache entries when an app is updated or uninstalled. */
    static void invalidatePackage(@Nullable String pkg) {
        if (pkg == null) return;
        DOCK_CACHE.remove(pkg);
        CACHE.remove(pkg);
        STYLE_CACHE.remove(pkg);
    }

    /** Clears all cached bitmaps only on severe background memory pressure. */
    static void clearCache() {
        DOCK_CACHE.clear();
        CACHE.evictAll();
    }

    /** Synchronously reads a warm cached icon + style if present in memory. */
    @Nullable
    static CachedIcon getCached(@Nullable String pkg) {
        if (pkg == null) return null;
        CachedIcon pinned = DOCK_CACHE.get(pkg);
        return pinned != null ? pinned : CACHE.get(pkg);
    }

    /** Background pre-warmer triggered quietly after Home settles so App Library opens instantaneously. */
    static void prewarmInstalledCatalogueAsync(final Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        PREWARM_POOL.execute(() -> {
            try {
                PackageManager pm = appCtx.getPackageManager();
                String self = appCtx.getPackageName();
                Map<String, ResolveInfo> unique = new LinkedHashMap<>();
                int flags = PackageManager.MATCH_ALL;
                for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                    for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), flags)) {
                        if (info.activityInfo == null || !info.activityInfo.exported) continue;
                        String pkg = info.activityInfo.packageName;
                        if (!pkg.equals(self) && !unique.containsKey(pkg)) unique.put(pkg, info);
                    }
                }
                final int softBudgetKb = (ICON_CACHE_KB * 8) / 10;
                for (ResolveInfo ri : unique.values()) {
                    String pkg = ri.activityInfo.packageName;
                    boolean isDock = PINNED_DOCK_PACKAGES.contains(pkg);
                    if (!isDock && CACHE.size() >= softBudgetKb) break;
                    if (getCached(pkg) != null) continue;
                    buildAndCache(appCtx, ri, 0L);
                    if (!isDock) {
                        try { Thread.sleep(20L); } catch (InterruptedException ignored) { break; }
                    }
                }
            } catch (Throwable ignored) {}
        });
    }

    /** Pre-warms clean Play Store icons & metallic styles for dock & top catalogue apps in low-priority background. */
    static void prewarmCatalogue(final Context ctx, final List<ResolveInfo> list) {
        if (ctx == null || list == null || list.isEmpty()) return;
        final Context appCtx = ctx.getApplicationContext();
        final List<ResolveInfo> copy = new ArrayList<>(list);
        PREWARM_POOL.execute(() -> {
            final int softBudgetKb = (ICON_CACHE_KB * 8) / 10;
            for (ResolveInfo ri : copy) {
                if (ri == null || ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                boolean isDock = PINNED_DOCK_PACKAGES.contains(pkg);
                if (!isDock && CACHE.size() >= softBudgetKb) continue;
                if (getCached(pkg) != null) continue;
                buildAndCache(appCtx, ri, 0L);
            }
        });
    }

    /** Loads and caches clean icon + metallic style asynchronously using multi-waiter deduplication. */
    static void loadAsync(final Context ctx, final ResolveInfo ri, long updatedTime, @NonNull final IconCallback cb) {
        if (ctx == null || ri == null || ri.activityInfo == null) return;
        final String pkg = ri.activityInfo.packageName;
        CachedIcon hit = getCached(pkg);
        if (hit != null && (updatedTime == 0L || hit.updatedTime == updatedTime)) {
            cb.onReady(hit);
            return;
        }
        CopyOnWriteArrayList<IconCallback> waiters = IN_FLIGHT.get(pkg);
        if (waiters != null) {
            waiters.add(cb);
            // Re-check race in case worker finished just before add()
            CachedIcon raced = getCached(pkg);
            if (raced != null) cb.onReady(raced);
            return;
        }
        CopyOnWriteArrayList<IconCallback> freshWaiters = new CopyOnWriteArrayList<>();
        freshWaiters.add(cb);
        CopyOnWriteArrayList<IconCallback> prev = IN_FLIGHT.putIfAbsent(pkg, freshWaiters);
        if (prev != null) {
            prev.add(cb);
            CachedIcon raced = getCached(pkg);
            if (raced != null) cb.onReady(raced);
            return;
        }
        final Context appCtx = ctx.getApplicationContext();
        ICON_POOL.execute(() -> {
            CachedIcon built = buildAndCache(appCtx, ri, updatedTime);
            CopyOnWriteArrayList<IconCallback> done = IN_FLIGHT.remove(pkg);
            if (built != null && done != null) {
                MainHolder.MAIN.post(() -> {
                    for (IconCallback listener : done) {
                        listener.onReady(built);
                    }
                });
            }
        });
    }

    /** Builds a clean transparent emblem or squircle-clipped HD icon + matching translucent metallic style. */
    static CachedIcon buildAndCache(Context ctx, ResolveInfo ri, long updatedTime) {
        if (ri == null || ri.activityInfo == null) return null;
        String pkg = ri.activityInfo.packageName;
        PackageManager pm = ctx.getPackageManager();
        long verTime = updatedTime;
        if (verTime == 0L) {
            try {
                PackageInfo pi = pm.getPackageInfo(pkg, 0);
                verTime = pi.lastUpdateTime;
            } catch (Exception ignored) {}
        }
        CachedIcon diskHit = readDiskCache(ctx, pm, ri, pkg, verTime);
        if (diskHit != null) {
            STYLE_CACHE.put(pkg, diskHit.style);
            if (PINNED_DOCK_PACKAGES.contains(pkg) && DOCK_CACHE.size() < 12) {
                DOCK_CACHE.put(pkg, diskHit);
            }
            CACHE.put(pkg, diskHit);
            return diskHit;
        }
        Drawable raw = loadHighResIconRaw(pm, ri, ctx);
        if (raw == null) raw = ctx.getDrawable(R.drawable.ic_apps);
        Drawable clean = extractCleanMark(ctx, raw);
        AppAdapter.BrandStyle style = computeStyle(pkg, raw);
        STYLE_CACHE.put(pkg, style);
        writeDiskCache(ctx, pkg, verTime, clean, style);
        CachedIcon entry = new CachedIcon(verTime, clean, raw, style);
        if (PINNED_DOCK_PACKAGES.contains(pkg) && DOCK_CACHE.size() < 12) {
            DOCK_CACHE.put(pkg, entry);
        }
        CACHE.put(pkg, entry);
        return entry;
    }

    @Nullable
    private static CachedIcon readDiskCache(Context ctx, PackageManager pm, ResolveInfo ri, String pkg, long verTime) {
        if (verTime == 0L) return null;
        try {
            File dir = new File(ctx.getCodeCacheDir(), "clean_icons_v2");
            String safe = pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
            File metaFile = new File(dir, safe + ".meta");
            File pngFile = new File(dir, safe + ".png");
            if (!metaFile.isFile() || !pngFile.isFile()) return null;
            long cachedVer;
            int bgTop, bgBottom, strokeRest, strokeFocus;
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(metaFile)))) {
                int schema = in.readInt();
                if (schema != DISK_CACHE_SCHEMA) return null;
                cachedVer = in.readLong();
                if (cachedVer != verTime) return null;
                bgTop = in.readInt();
                bgBottom = in.readInt();
                strokeRest = in.readInt();
                strokeFocus = in.readInt();
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            opts.inScaled = false;
            Bitmap cleanBmp = BitmapFactory.decodeFile(pngFile.getAbsolutePath(), opts);
            if (cleanBmp == null) return null;
            cleanBmp.setHasMipMap(true);
            Drawable clean = new BitmapDrawable(ctx.getResources(), cleanBmp);
            AppAdapter.BrandStyle preset = presetStyle(pkg);
            AppAdapter.BrandStyle style = preset != null
                    ? preset : new AppAdapter.BrandStyle(bgTop, bgBottom, strokeRest, strokeFocus);
            Drawable raw = loadHighResIconRaw(pm, ri, ctx);
            if (raw == null) raw = clean;
            return new CachedIcon(verTime, clean, raw, style);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void writeDiskCache(Context ctx, String pkg, long verTime, @Nullable Drawable clean, AppAdapter.BrandStyle style) {
        if (verTime == 0L || !(clean instanceof BitmapDrawable)) return;
        Bitmap bmp = ((BitmapDrawable) clean).getBitmap();
        if (bmp == null || bmp.isRecycled()) return;
        try {
            File dir = new File(ctx.getCodeCacheDir(), "clean_icons_v2");
            if (!dir.exists() && !dir.mkdirs()) return;
            String safe = pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
            File pngTmp = new File(dir, safe + ".png.tmp");
            File pngOut = new File(dir, safe + ".png");
            try (BufferedOutputStream os = new BufferedOutputStream(new FileOutputStream(pngTmp))) {
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, os)) return;
            }
            if (!pngTmp.renameTo(pngOut)) {
                // Fallback if target existed
                pngOut.delete();
                if (!pngTmp.renameTo(pngOut)) return;
            }
            File metaTmp = new File(dir, safe + ".meta.tmp");
            File metaOut = new File(dir, safe + ".meta");
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(metaTmp)))) {
                out.writeInt(DISK_CACHE_SCHEMA);
                out.writeLong(verTime);
                out.writeInt(style.bgTop);
                out.writeInt(style.bgBottom);
                out.writeInt(style.strokeRest);
                out.writeInt(style.strokeFocus);
            }
            if (!metaTmp.renameTo(metaOut)) {
                metaOut.delete();
                metaTmp.renameTo(metaOut);
            }
        } catch (Throwable ignored) {}
    }

    /** Loads the highest-density official app icon (DENSITY_XXXHIGH) directly from the installed APK. */
    @Nullable
    static Drawable loadHighResIconRaw(PackageManager pm, ResolveInfo ri, Context ctx) {
        if (pm == null || ri == null || ri.activityInfo == null) return null;
        ApplicationInfo ai = ri.activityInfo.applicationInfo;
        int id = ri.activityInfo.icon != 0 ? ri.activityInfo.icon : (ai != null ? ai.icon : 0);
        Drawable icon = loadResDrawable(pm, ai, id, ctx);
        if (icon == null) {
            try { icon = ri.loadIcon(pm); }
            catch (RuntimeException ignored) {}
        }
        if (icon == null && ai != null) {
            try { icon = ai.loadIcon(pm); }
            catch (RuntimeException ignored) {}
        }
        return prepareBitmapFilter(icon);
    }

    @Nullable
    private static Drawable loadResDrawable(PackageManager pm, @Nullable ApplicationInfo ai, int resId, Context ctx) {
        if (resId == 0 || ai == null) return null;
        try {
            Resources res = pm.getResourcesForApplication(ai);
            int targetDensity = Math.max(DisplayMetrics.DENSITY_XXXHIGH,
                    ctx.getResources().getDisplayMetrics().densityDpi);
            return res.getDrawableForDensity(resId, targetDensity, null);
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Produces a crisp icon suitable for translucent metallic glass cards:
     * - Strips flat neutral AdaptiveIconDrawable plates when present.
     * - Intelligently dissolves opaque/rounded sticker plates (white YouTube box, turquoise Disney+
     *   box, dark Xuper/HBO plates) via border BFS + nearby-row hole cleanup + soft alpha feathering,
     *   falling back safely whenever an icon has no enclosing plate.
     */
    @Nullable
    private static Drawable extractCleanMark(Context ctx, @Nullable Drawable raw) {
        if (raw == null) return null;
        try {
            final int size = iconRenderSize(ctx);
            Bitmap src = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(src);
            boolean usedAdaptiveFg = false;

            if (raw instanceof AdaptiveIconDrawable) {
                AdaptiveIconDrawable aid = (AdaptiveIconDrawable) raw;
                Drawable bg = aid.getBackground();
                Drawable fg = aid.getForeground();
                if (fg != null && isFlatNeutralPlate(bg)) {
                    int pad = Math.round(-size * 0.14f);
                    Drawable fgCopy = fg.getConstantState() != null
                            ? fg.getConstantState().newDrawable().mutate() : fg.mutate();
                    fgCopy.setBounds(pad, pad, size - pad, size - pad);
                    fgCopy.draw(canvas);
                    if (hasMeaningfulPixels(src)) {
                        usedAdaptiveFg = true;
                    } else {
                        canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR);
                    }
                }
            }

            if (!usedAdaptiveFg) {
                Drawable dCopy = raw.getConstantState() != null
                        ? raw.getConstantState().newDrawable().mutate() : raw.mutate();
                dCopy.setBounds(0, 0, size, size);
                dCopy.draw(canvas);
            }

            Bitmap dissolved = dissolveStickerAndFeather(src);
            if (dissolved != src) {
                src.recycle();
                src = dissolved;
            }
            Bitmap finalBmp = addDarkEmblemContrastHaloIfNeeded(src);
            if (finalBmp != src) {
                src.recycle();
                src = finalBmp;
            }
            src.setHasMipMap(true);
            return new BitmapDrawable(ctx.getResources(), src);
        } catch (Throwable ignored) {
            return prepareBitmapFilter(raw);
        }
    }

    /** Protects very dark monochrome logos against dark translucent glass via a subtle ice-white rim halo. */
    private static Bitmap addDarkEmblemContrastHaloIfNeeded(Bitmap bmp) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int count = 0;
        double sumLum = 0.0;
        for (int y = 0; y < h; y += 2) {
            for (int x = 0; x < w; x += 2) {
                int p = bmp.getPixel(x, y);
                int a = Color.alpha(p);
                if (a < 120) continue;
                count++;
                sumLum += (0.2126 * Color.red(p) + 0.7152 * Color.green(p) + 0.0722 * Color.blue(p)) / 255.0;
            }
        }
        if (count < 24 || (sumLum / count) >= 0.24) return bmp;

        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        glowPaint.setColorFilter(new PorterDuffColorFilter(0x36D8ECFF, PorterDuff.Mode.SRC_IN));
        float r = Math.max(2f, w * 0.013f);
        for (int i = 0; i < 8; i++) {
            double ang = i * (Math.PI / 4.0);
            c.drawBitmap(bmp, (float) (Math.cos(ang) * r), (float) (Math.sin(ang) * r), glowPaint);
        }
        Paint cleanPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(bmp, 0f, 0f, cleanPaint);
        return out;
    }

    private static int iconRenderSize(Context ctx) {
        float density = ctx.getResources().getDisplayMetrics().density;
        return Math.max(192, Math.min(384, Math.round(128f * density)));
    }

    private static long drawableBytes(@Nullable Drawable drawable) {
        if (drawable == null) return 0L;
        if (drawable instanceof BitmapDrawable) {
            Bitmap bitmap = ((BitmapDrawable) drawable).getBitmap();
            if (bitmap != null && !bitmap.isRecycled()) return bitmap.getAllocationByteCount();
        }
        if (drawable instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable adaptive = (AdaptiveIconDrawable) drawable;
            return drawableBytes(adaptive.getBackground()) + drawableBytes(adaptive.getForeground());
        }
        if (drawable instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable layers = (android.graphics.drawable.LayerDrawable) drawable;
            long total = 0L;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) total += drawableBytes(layers.getDrawable(i));
            return total;
        }
        int width = Math.max(0, drawable.getIntrinsicWidth());
        int height = Math.max(0, drawable.getIntrinsicHeight());
        return Math.min(256L * 1024L, (long) width * height * 4L);
    }

    private static Bitmap dissolveStickerAndFeather(Bitmap src) {
        final int w = src.getWidth();
        final int h = src.getHeight();
        final int total = w * h;
        int[] px = new int[total];
        src.getPixels(px, 0, w, 0, 0, w, h);

        int minX = w, minY = h, maxX = -1, maxY = -1;
        int opaqueCount = 0;
        for (int y = 0; y < h; y++) {
            int rowOff = y * w;
            for (int x = 0; x < w; x++) {
                int a = Color.alpha(px[rowOff + x]);
                if (a >= 24) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                    if (a >= 120) opaqueCount++;
                }
            }
        }
        if (maxX - minX < 12 || maxY - minY < 12) return src;

        int bw = maxX - minX + 1;
        int bh = maxY - minY + 1;
        float fillRatio = opaqueCount / (float) (bw * bh);

        // Sample outermost opaque silhouette frontier pixels inside content bbox
        int[] frontier = new int[512];
        int fCount = 0;
        for (int y = minY; y <= maxY && fCount < 508; y += 2) {
            int rowOff = y * w;
            for (int x = minX; x <= maxX; x++) {
                if (Color.alpha(px[rowOff + x]) >= 140) {
                    frontier[fCount++] = px[rowOff + x];
                    break;
                }
            }
            for (int x = maxX; x >= minX && fCount < 508; x--) {
                if (Color.alpha(px[rowOff + x]) >= 140) {
                    frontier[fCount++] = px[rowOff + x];
                    break;
                }
            }
        }
        for (int x = minX; x <= maxX && fCount < 508; x += 2) {
            for (int y = minY; y <= maxY; y++) {
                int p = px[y * w + x];
                if (Color.alpha(p) >= 140) {
                    frontier[fCount++] = p;
                    break;
                }
            }
            for (int y = maxY; y >= minY && fCount < 508; y--) {
                int p = px[y * w + x];
                if (Color.alpha(p) >= 140) {
                    frontier[fCount++] = p;
                    break;
                }
            }
        }
        if (fCount < 16) return src;

        int[] rs = new int[fCount], gs = new int[fCount], bs = new int[fCount];
        for (int i = 0; i < fCount; i++) {
            rs[i] = Color.red(frontier[i]);
            gs[i] = Color.green(frontier[i]);
            bs[i] = Color.blue(frontier[i]);
        }
        java.util.Arrays.sort(rs);
        java.util.Arrays.sort(gs);
        java.util.Arrays.sort(bs);
        int medR = rs[fCount / 2];
        int medG = gs[fCount / 2];
        int medB = bs[fCount / 2];

        int matchCount = 0;
        for (int i = 0; i < fCount; i++) {
            if (colorDist(frontier[i], medR, medG, medB) <= 56) matchCount++;
        }
        float matchFrac = matchCount / (float) fCount;

        float[] medHsv = new float[3];
        Color.RGBToHSV(medR, medG, medB, medHsv);
        boolean isNeutralPlate = medHsv[1] < 0.24f && (medHsv[2] > 0.80f || medHsv[2] < 0.28f);
        boolean isCornerFilled = hasOpaqueSquareCorners(px, w, h);

        boolean shouldStripPlate = (fillRatio >= 0.80f && matchFrac >= 0.56f)
                || (isCornerFilled && matchFrac >= 0.44f)
                || (isNeutralPlate && matchFrac >= 0.62f && fillRatio >= 0.68f);

        int[] working = java.util.Arrays.copyOf(px, total);
        boolean strippedSuccess = false;

        if (shouldStripPlate) {
            boolean[] removed = new boolean[total];
            boolean[] queued = new boolean[total];
            int[] queue = new int[total];
            int head = 0, tail = 0;

            for (int x = 0; x < w; x++) {
                int top = x;
                int bot = (h - 1) * w + x;
                if (!queued[top] && canSeedPlate(working[top], medR, medG, medB)) {
                    queued[top] = true;
                    queue[tail++] = top;
                }
                if (!queued[bot] && canSeedPlate(working[bot], medR, medG, medB)) {
                    queued[bot] = true;
                    queue[tail++] = bot;
                }
            }
            for (int y = 1; y < h - 1; y++) {
                int left = y * w;
                int right = y * w + (w - 1);
                if (!queued[left] && canSeedPlate(working[left], medR, medG, medB)) {
                    queued[left] = true;
                    queue[tail++] = left;
                }
                if (!queued[right] && canSeedPlate(working[right], medR, medG, medB)) {
                    queued[right] = true;
                    queue[tail++] = right;
                }
            }

            final int[] dx = {1, -1, 0, 0};
            final int[] dy = {0, 0, 1, -1};
            long[] rowSumR = new long[h], rowSumG = new long[h], rowSumB = new long[h];
            int[] rowCnt = new int[h];
            final boolean nonWhitePlate = medHsv[2] <= 0.70f;
            final int maxSeedDist = nonWhitePlate ? 135 : 78;

            while (head < tail) {
                int idx = queue[head++];
                int p = working[idx];
                int a = Color.alpha(p);
                int cx = idx % w;
                int cy = idx / w;
                if (a >= 24) {
                    removed[idx] = true;
                    rowSumR[cy] += Color.red(p);
                    rowSumG[cy] += Color.green(p);
                    rowSumB[cy] += Color.blue(p);
                    rowCnt[cy]++;
                }
                for (int d = 0; d < 4; d++) {
                    int nx = cx + dx[d], ny = cy + dy[d];
                    if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                    int nIdx = ny * w + nx;
                    if (queued[nIdx]) continue;
                    int np = working[nIdx];
                    int na = Color.alpha(np);
                    if (na < 24) {
                        queued[nIdx] = true;
                        queue[tail++] = nIdx;
                    } else if (a < 24) {
                        // Entering solid/anti-aliased plate from transparent outer padding
                        if (colorDist(np, medR, medG, medB) <= 64) {
                            queued[nIdx] = true;
                            queue[tail++] = nIdx;
                        }
                    } else {
                        // Never eat bright white lettering/glyphs on non-white radial plates (e.g. Disney+, HBO)
                        boolean brightGlyph = nonWhitePlate
                                && Color.red(np) > 165 && Color.green(np) > 165 && Color.blue(np) > 165;
                        // Continue across smooth radial/linear gradient plates (e.g. Disney+ teal aura)
                        if (!brightGlyph && colorDistSame(np, p) <= 16
                                && colorDist(np, medR, medG, medB) <= maxSeedDist) {
                            queued[nIdx] = true;
                            queue[tail++] = nIdx;
                        }
                    }
                }
            }

            // Clean trapped enclosed plate holes (like interior of D, O, P, e) safely without touching white inner marks on white plates
            boolean allowHoleClean = medHsv[2] < 0.45f || medHsv[1] >= 0.25f;
            if (allowHoleClean) {
                for (int y = minY + 6; y <= maxY - 6; y++) {
                    int refR = medR, refG = medG, refB = medB;
                    long sr = 0, sg = 0, sb = 0;
                    int sc = 0;
                    for (int ry = Math.max(0, y - 5); ry <= Math.min(h - 1, y + 5); ry++) {
                        sr += rowSumR[ry];
                        sg += rowSumG[ry];
                        sb += rowSumB[ry];
                        sc += rowCnt[ry];
                    }
                    if (sc > 0) {
                        refR = (int) (sr / sc);
                        refG = (int) (sg / sc);
                        refB = (int) (sb / sc);
                    }
                    int rowOff = y * w;
                    for (int x = minX + 6; x <= maxX - 6; x++) {
                        int idx = rowOff + x;
                        if (removed[idx]) continue;
                        int p = working[idx];
                        if (Color.alpha(p) >= 24 && colorDist(p, refR, refG, refB) <= 36) {
                            removed[idx] = true;
                        }
                    }
                }
            }

            // Soft 2px edge feather against removed plate pixels so logos dissolve organically
            int remainOpaque = 0;
            for (int y = 0; y < h; y++) {
                int rowOff = y * w;
                for (int x = 0; x < w; x++) {
                    int idx = rowOff + x;
                    if (removed[idx]) {
                        working[idx] = Color.TRANSPARENT;
                        continue;
                    }
                    int p = working[idx];
                    int a = Color.alpha(p);
                    if (a < 24) continue;
                    boolean nearRemoved = false;
                    for (int oy = -1; oy <= 1 && !nearRemoved; oy++) {
                        for (int ox = -1; ox <= 1; ox++) {
                            int nx = x + ox, ny = y + oy;
                            if (nx >= 0 && nx < w && ny >= 0 && ny < h && removed[ny * w + nx]) {
                                nearRemoved = true;
                                break;
                            }
                        }
                    }
                    if (nearRemoved) {
                        int dist = colorDist(p, medR, medG, medB);
                        float keep = Math.max(0f, Math.min(1f, (dist - 36f) / 48f));
                        int newA = Math.round(a * keep);
                        working[idx] = Color.argb(newA, Color.red(p), Color.green(p), Color.blue(p));
                        if (newA >= 80) remainOpaque++;
                    } else if (a >= 80) {
                        remainOpaque++;
                    }
                }
            }

            if (remainOpaque >= Math.max(48, (int) (opaqueCount * 0.06f))) {
                strippedSuccess = true;
            }
        }

        if (!strippedSuccess) {
            working = px;
        }

        // Re-measure remaining visible bounds after plate dissolve
        int eMinX = w, eMinY = h, eMaxX = -1, eMaxY = -1;
        int finalOpaque = 0;
        for (int y = 0; y < h; y++) {
            int rowOff = y * w;
            for (int x = 0; x < w; x++) {
                int a = Color.alpha(working[rowOff + x]);
                if (a >= 24) {
                    if (x < eMinX) eMinX = x;
                    if (x > eMaxX) eMaxX = x;
                    if (y < eMinY) eMinY = y;
                    if (y > eMaxY) eMaxY = y;
                    if (a >= 90) finalOpaque++;
                }
            }
        }
        if (eMaxX - eMinX < 8 || eMaxY - eMinY < 8) return src;

        // Subtle optical squircle perimeter feather ONLY if the remaining shape itself still fills a box
        float remFill = finalOpaque / (float) ((eMaxX - eMinX + 1) * (eMaxY - eMinY + 1));
        if (remFill >= 0.82f || hasOpaqueSquareCorners(working, w, h)) {
            float cx = (eMinX + eMaxX) * 0.5f;
            float cy = (eMinY + eMaxY) * 0.5f;
            float rx = Math.max(8f, (eMaxX - eMinX) * 0.5f);
            float ry = Math.max(8f, (eMaxY - eMinY) * 0.5f);
            for (int y = eMinY; y <= eMaxY; y++) {
                int rowOff = y * w;
                float ny = Math.abs(y - cy) / ry;
                for (int x = eMinX; x <= eMaxX; x++) {
                    int idx = rowOff + x;
                    int p = working[idx];
                    int a = Color.alpha(p);
                    if (a < 16) continue;
                    float nx = Math.abs(x - cx) / rx;
                    // Smooth L4 superellipse (squircle) distance
                    double sd = Math.pow(nx * nx * nx * nx + ny * ny * ny * ny, 0.25);
                    if (sd > 0.78) {
                        float t = (float) Math.max(0.0, Math.min(1.0, (1.02 - sd) / 0.24));
                        float smooth = t * t * (3f - 2f * t);
                        int na = Math.round(a * smooth);
                        working[idx] = Color.argb(na, Color.red(p), Color.green(p), Color.blue(p));
                    }
                }
            }
        }

        Bitmap cleanBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        cleanBmp.setPixels(working, 0, w, 0, 0, w, h);

        // Trim transparent outer halo into crisp centered 128x128 emblem
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas outCanvas = new Canvas(out);
        int cropW = eMaxX - eMinX + 1;
        int cropH = eMaxY - eMinY + 1;
        float scale = Math.min((w - 4f) / cropW, (h - 4f) / cropH);
        float dstW = cropW * scale;
        float dstH = cropH * scale;
        float left = (w - dstW) * 0.5f;
        float top = (h - dstH) * 0.5f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        outCanvas.drawBitmap(
                cleanBmp,
                new Rect(eMinX, eMinY, eMaxX + 1, eMaxY + 1),
                new RectF(left, top, left + dstW, top + dstH),
                p);
        cleanBmp.recycle();
        return out;
    }

    private static boolean canSeedPlate(int p, int medR, int medG, int medB) {
        return Color.alpha(p) < 24 || colorDist(p, medR, medG, medB) <= 58;
    }

    private static int colorDist(int p, int r, int g, int b) {
        return Math.abs(Color.red(p) - r) + Math.abs(Color.green(p) - g) + Math.abs(Color.blue(p) - b);
    }

    private static int colorDistSame(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b))
                + Math.abs(Color.green(a) - Color.green(b))
                + Math.abs(Color.blue(a) - Color.blue(b));
    }

    private static boolean isFlatNeutralPlate(@Nullable Drawable bg) {
        if (bg == null) return true;
        try {
            Bitmap b = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Drawable copy = bg.getConstantState() != null ? bg.getConstantState().newDrawable().mutate() : bg.mutate();
            copy.setBounds(0, 0, 12, 12);
            copy.draw(c);
            int p0 = b.getPixel(2, 2);
            int p1 = b.getPixel(6, 6);
            int p2 = b.getPixel(9, 9);
            b.recycle();
            if (Color.alpha(p1) < 200) return true;
            // Must be flat uniform color AND neutral (white/light-grey or near-black)
            int diff = Math.abs(Color.red(p0) - Color.red(p2))
                    + Math.abs(Color.green(p0) - Color.green(p2))
                    + Math.abs(Color.blue(p0) - Color.blue(p2));
            if (diff > 24) return false;
            float[] hsv = new float[3];
            Color.colorToHSV(p1, hsv);
            return hsv[1] < 0.14f && (hsv[2] > 0.86f || hsv[2] < 0.12f);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean hasMeaningfulPixels(Bitmap bmp) {
        int count = 0;
        int w = bmp.getWidth(), h = bmp.getHeight();
        for (int y = 16; y < h - 16; y += 8) {
            for (int x = 16; x < w - 16; x += 8) {
                if (Color.alpha(bmp.getPixel(x, y)) > 120) count++;
            }
        }
        return count > 6;
    }

    private static boolean hasOpaqueSquareCorners(int[] px, int w, int h) {
        int m = 5;
        return Color.alpha(px[m * w + m]) > 180
                && Color.alpha(px[m * w + (w - 1 - m)]) > 180
                && Color.alpha(px[(h - 1 - m) * w + m]) > 180
                && Color.alpha(px[(h - 1 - m) * w + (w - 1 - m)]) > 180;
    }

    /** Safely creates a private mutated Drawable copy with bilinear filtering & mipmaps enabled. */
    @Nullable
    static Drawable prepareBitmapFilter(@Nullable Drawable d) {
        if (d == null) return null;
        Drawable.ConstantState cs = d.getConstantState();
        Drawable copy = cs != null ? cs.newDrawable().mutate() : d.mutate();
        if (copy instanceof BitmapDrawable) {
            BitmapDrawable bd = (BitmapDrawable) copy;
            bd.setAntiAlias(true);
            bd.setFilterBitmap(true);
            bd.setDither(true);
            Bitmap bmp = bd.getBitmap();
            if (bmp != null && !bmp.isRecycled()) {
                bmp.setHasMipMap(true);
            }
        }
        return copy;
    }

    /** Returns fast cached or preset translucent metallic style without blocking UI thread. */
    static AppAdapter.BrandStyle peekStyle(@Nullable String pkg) {
        if (pkg != null) {
            AppAdapter.BrandStyle cached = STYLE_CACHE.get(pkg);
            if (cached != null) return cached;
            AppAdapter.BrandStyle preset = presetStyle(pkg);
            if (preset != null) {
                STYLE_CACHE.put(pkg, preset);
                return preset;
            }
        }
        return defaultGraphiteStyle();
    }

    private static AppAdapter.BrandStyle defaultGraphiteStyle() {
        return new AppAdapter.BrandStyle(0x6E182434, 0x8C0A101A, 0x6AA8C8EC, 0xFFEAF4FF);
    }

    private static AppAdapter.BrandStyle computeStyle(String pkg, @Nullable Drawable raw) {
        AppAdapter.BrandStyle preset = pkg != null ? presetStyle(pkg) : null;
        if (preset != null) return preset;
        int dom = extractDominantColor(raw);
        return styleFromHue(dom);
    }

    @Nullable
    private static AppAdapter.BrandStyle presetStyle(String pkg) {
        String p = pkg.toLowerCase(Locale.ROOT);
        if (p.contains("netflix")) {
            return new AppAdapter.BrandStyle(0x70340608, 0x8E160204, 0x76F21D2C, 0xFFFF3642);
        } else if (p.contains("youtube") || p.contains("videomanager") || p.contains("smarttube") || p.contains("vanced")) {
            return new AppAdapter.BrandStyle(0x703C0707, 0x8E1A0303, 0x78FF2E2E, 0xFFFF4646);
        } else if (p.contains("paramount") || p.contains("cbs")) {
            return new AppAdapter.BrandStyle(0x70042650, 0x8E021126, 0x7418AEFF, 0xFF42CAFF);
        } else if (p.contains("hbo") || p.contains("wbd") || p.contains("max")) {
            return new AppAdapter.BrandStyle(0x701B113E, 0x8E0B071E, 0x769662FF, 0xFFB88CFF);
        } else if (p.contains("crunchyroll")) {
            return new AppAdapter.BrandStyle(0x703C1802, 0x8E1E0B01, 0x76F87E28, 0xFFFF9A4A);
        } else if (p.contains("disney") || p.contains("starplus") || p.contains("espn")) {
            // Pure sapphire-cyan oceanic translucent glass (cosmos shines gently through borders)
            return new AppAdapter.BrandStyle(0x70043054, 0x8E02162A, 0x781EBFFF, 0xFF48DEFF);
        } else if (p.contains("prime") || p.contains("amazon")) {
            return new AppAdapter.BrandStyle(0x70052842, 0x8E021322, 0x740EB4ED, 0xFF3AD0FF);
        } else if (p.contains("spotify")) {
            return new AppAdapter.BrandStyle(0x70093216, 0x8E04180A, 0x7424C85E, 0xFF3BF078);
        } else if (p.contains("apple") || p.contains("atv")) {
            return new AppAdapter.BrandStyle(0x70242830, 0x8E101218, 0x6CE0E6EE, 0xFFFFFFFF);
        } else if (p.contains("twitch") || p.contains("stremio") || p.contains("roku")) {
            return new AppAdapter.BrandStyle(0x70240C42, 0x8E110522, 0x769B56FF, 0xFFBB88FF);
        } else if (p.contains("xuper") || p.contains("mgstv") || p.contains("magis")) {
            // Vibrant cobalt/sapphire BLUE translucent metallic glass for Xuper TV
            return new AppAdapter.BrandStyle(0x72083A84, 0x90021942, 0x7C44A4FF, 0xFF6AE2FF);
        } else if (p.contains("kawaiianimes") || p.contains("anime") || p.contains("tiktok")) {
            return new AppAdapter.BrandStyle(0x7034122B, 0x8E180714, 0x74FF64B4, 0xFFFF8ECA);
        } else if (p.contains("plex") || p.contains("vlc") || p.contains("downloader") || p.contains("fx") || p.contains("apkmirror")) {
            return new AppAdapter.BrandStyle(0x703A2404, 0x8E1B1002, 0x74F2A41C, 0xFFFFC048);
        } else if (p.contains("kodi") || p.contains("tivimate") || p.contains("pluto") || p.contains("tubi") || p.contains("dazn")) {
            return new AppAdapter.BrandStyle(0x70062C4E, 0x8E031426, 0x7428B2FF, 0xFF5CD0FF);
        } else if (p.contains("jellyfin") || p.contains("emby") || p.contains("kick") || p.contains("nvidia") || p.contains("geforce") || p.contains("moonlight") || p.contains("steam")) {
            return new AppAdapter.BrandStyle(0x700A2E20, 0x8E041610, 0x7430D898, 0xFF5CF2B8);
        } else if (p.contains("chrome") || p.contains("vending") || p.contains("play") || p.contains("tvbro") || p.contains("browser")) {
            return new AppAdapter.BrandStyle(0x7016283E, 0x8E0B1420, 0x7258B8FF, 0xFF82D2FF);
        } else if (p.contains("settings") || p.contains("explorer") || p.contains("files") || p.contains("cxinventor")) {
            return new AppAdapter.BrandStyle(0x701E2836, 0x8E0D121A, 0x6E8CB4DC, 0xFFD4E8FC);
        }
        return null;
    }

    private static AppAdapter.BrandStyle styleFromHue(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        // Ensure vibrant anodized hue even if unknown icon was subdued
        hsv[1] = Math.max(0.45f, Math.min(0.88f, hsv[1]));
        hsv[2] = Math.max(0.55f, Math.min(0.95f, hsv[2]));
        int cleanColor = Color.HSVToColor(hsv);
        int r = Color.red(cleanColor);
        int g = Color.green(cleanColor);
        int b = Color.blue(cleanColor);
        // Sheer translucent metallic glass (0x6E..0x8C alpha) so stars and Earth gleam through rims
        int bgTop = Color.argb(110, Math.max(14, Math.round(r * 0.34f)), Math.max(16, Math.round(g * 0.34f)), Math.max(22, Math.round(b * 0.34f)));
        int bgBottom = Color.argb(140, Math.max(6, Math.round(r * 0.16f)), Math.max(8, Math.round(g * 0.16f)), Math.max(12, Math.round(b * 0.16f)));
        int strokeRest = Color.argb(116, Math.min(255, r + 48), Math.min(255, g + 48), Math.min(255, b + 48));
        int strokeFocus = Color.argb(255, Math.min(255, r + 68), Math.min(255, g + 68), Math.min(255, b + 68));
        return new AppAdapter.BrandStyle(bgTop, bgBottom, strokeRest, strokeFocus);
    }

    static int extractDominantColor(@Nullable Drawable drawable) {
        if (drawable == null) return 0xFF52C8FF;
        try {
            Rect saved = new Rect(drawable.getBounds());
            int n = 18;
            Bitmap bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            Drawable d = drawable.getConstantState() != null ? drawable.getConstantState().newDrawable().mutate() : drawable.mutate();
            d.setBounds(0, 0, n, n);
            d.draw(canvas);
            drawable.setBounds(saved);
            float[] hsv = new float[3];
            float[] weight = new float[12];
            float[][] sum = new float[12][3];
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    int pixel = bmp.getPixel(x, y);
                    if (Color.alpha(pixel) < 120) continue;
                    Color.colorToHSV(pixel, hsv);
                    if (hsv[1] < 0.25f || hsv[2] < 0.20f) continue;
                    int bin = Math.min(11, (int) (hsv[0] / 30f));
                    float w = hsv[1] * hsv[2];
                    weight[bin] += w;
                    sum[bin][0] += Color.red(pixel) * w;
                    sum[bin][1] += Color.green(pixel) * w;
                    sum[bin][2] += Color.blue(pixel) * w;
                }
            }
            bmp.recycle();
            int best = 0;
            for (int i = 1; i < 12; i++) if (weight[i] > weight[best]) best = i;
            if (weight[best] > 0.2f) {
                float w = weight[best];
                return Color.rgb((int) (sum[best][0] / w), (int) (sum[best][1] / w), (int) (sum[best][2] / w));
            }
        } catch (Throwable ignored) {}
        return 0xFF6EA8D8;
    }

    static long compensateShimmerDurationMs(float sysScale) {
        float safeScale = Math.max(0.2f, Math.min(2.0f, sysScale));
        return Math.round(540f / safeScale);
    }

    /** Small, symmetric pulse around the focused tile's settled scale. */
    static float focusBreathScale(float baseScale, float phase) {
        float t = Math.max(0f, Math.min(1f, phase));
        return baseScale + 0.018f * t;
    }

    static float focusLedAlpha(float phase) {
        float t = Math.max(0f, Math.min(1f, phase));
        return 0.32f + 0.62f * t;
    }

    /** Settles the focused LED rim glow via RenderThread without keeping an infinite 60 Hz UI ValueAnimator running. */
    static void startFocusBreathing(@Nullable View view, @Nullable View led,
                                    float baseScale, float density) {
        if (view == null || led == null || !view.hasFocus() || !view.isAttachedToWindow()) return;
        stopFocusBreathing(view);
        led.animate().cancel();
        led.animate()
                .alpha(focusLedAlpha(0.85f))
                .setDuration(140L)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .start();
    }

    static void stopFocusBreathing(@Nullable View view) {
        if (view == null) return;
        Object previous = view.getTag(R.id.shimmer);
        if (previous instanceof ValueAnimator) {
            ((ValueAnimator) previous).cancel();
            view.setTag(R.id.shimmer, null);
        }
        View led = view.findViewById(R.id.focusLed);
        if (led != null) {
            led.animate().cancel();
            led.setAlpha(0f);
        }
    }

    /** Keeps brand wordmarks legible without changing the shared card geometry. */
    static float iconScaleForPackage(@Nullable String pkg) {
        return pkg != null && pkg.toLowerCase(Locale.ROOT).contains("disney") ? 1.06f : 1f;
    }

    /**
     * Triggers a 60 FPS RenderThread-driven 26-degree tilted metallic specular shimmer across focused glass.
     * Compensates Android's global animator_duration_scale so the sweep stays near 858ms in real time
     * without running a per-frame UI-thread ValueAnimator.
     */
    static void playDiagonalShimmer(@Nullable View shimmer, float density, float travelDp) {
        if (shimmer == null) return;
        stopShimmer(shimmer);
        final float startX = -115f * density;
        final float endX = (travelDp + 55f) * density;
        float sysScale = 1.0f;
        try {
            sysScale = Settings.Global.getFloat(
                    shimmer.getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1.0f);
        } catch (Throwable ignored) {}
        final long durationMs = compensateShimmerDurationMs(sysScale);

        Runnable launch = () -> {
            if (!shimmer.isAttachedToWindow()) return;
            shimmer.setRotation(26f);
            shimmer.setAlpha(0.95f);
            shimmer.setTranslationX(startX);
            shimmer.setVisibility(View.VISIBLE);
            shimmer.animate()
                    .translationX(endX)
                    .setDuration(durationMs)
                    .setInterpolator(new AccelerateDecelerateInterpolator())
                    .withEndAction(() -> {
                        shimmer.setAlpha(0f);
                        shimmer.setVisibility(View.GONE);
                    })
                    .start();
        };

        if (shimmer.getWidth() == 0) {
            shimmer.post(launch);
        } else {
            launch.run();
        }
    }

    static void stopShimmer(@Nullable View shimmer) {
        if (shimmer == null) return;
        shimmer.animate().cancel();
        shimmer.setLayerType(View.LAYER_TYPE_NONE, null);
        shimmer.setAlpha(0f);
        shimmer.setVisibility(View.GONE);
    }

}
