package com.gathin.tvhome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.app.ActivityManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;

import java.io.File;
import java.util.Calendar;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 24-Hour Solar Earth Dynamic Backdrop Manager.
 * Loads 4K optimized JPGs directly into GPU memory (Bitmap.Config.HARDWARE)
 * with a 2-second crossfade on each hour tick. Strictly maintains at most 2 bitmaps in RAM.
 */
public class Earth24HourWallpaper {

    private static final String TAG = "Earth24HourWallpaper";
    private static final String RELATIVE_FALLBACK_DIR = "Android/data/com.gathin.tvhome/files";

    // Single-slot process cache: keeps at most one decoded hardware bitmap warm across Activity.recreate()
    // (e.g. returning from LauncherSettingsActivity) so Earth renders on Frame 1 without eMMC re-decode.
    private static int processCachedHour = -1;
    private static boolean processCachedLowRam = false;
    private static Bitmap processCachedBitmap = null;

    private final Context context;
    private final ImageView bgBase;
    private final ImageView bgFade;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "tv-earth-decode");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.setDaemon(true);
        return t;
    });

    private int currentHour = -1;
    private int requestedHour = -1;
    private volatile long requestGeneration;
    private Bitmap currentBitmap = null;
    private boolean receiverRegistered = false;
    private boolean started = false;
    private volatile boolean stopped = false;

    private final BroadcastReceiver timeTickReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            if (Intent.ACTION_TIME_TICK.equals(intent.getAction())
                    || Intent.ACTION_TIME_CHANGED.equals(intent.getAction())
                    || Intent.ACTION_TIMEZONE_CHANGED.equals(intent.getAction())) {
                checkAndRefreshHour(false);
            }
        }
    };

    public Earth24HourWallpaper(Context context, ImageView bgBase, ImageView bgFade) {
        this.context = context;
        this.bgBase = bgBase;
        this.bgFade = bgFade;
        this.bgBase.forceHasOverlappingRendering(false);
        this.bgFade.forceHasOverlappingRendering(false);
        this.bgFade.setLayerType(View.LAYER_TYPE_NONE, null);
    }

    static boolean hasCachedCurrentHour(Context context) {
        if (context == null) return false;
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean lowRam = isLowRamDevice(context);
        synchronized (Earth24HourWallpaper.class) {
            return processCachedBitmap != null && !processCachedBitmap.isRecycled()
                    && processCachedHour == hour && processCachedLowRam == lowRam;
        }
    }

    static void releaseProcessCache() {
        synchronized (Earth24HourWallpaper.class) {
            processCachedBitmap = null;
            processCachedHour = -1;
        }
    }

    private static boolean isLowRamDevice(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        return manager != null && manager.isLowRamDevice();
    }

    public void start() {
        if (started || stopped) return;
        started = true;
        checkAndRefreshHour(true);
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_TIME_TICK);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            context.registerReceiver(timeTickReceiver, filter);
            receiverRegistered = true;
        }
    }

    public void onResume() {
        if (started && !stopped) checkAndRefreshHour(false);
    }

    public void stop() {
        stopped = true;
        requestGeneration++;
        requestedHour = -1;
        if (receiverRegistered) {
            try {
                context.unregisterReceiver(timeTickReceiver);
            } catch (Exception ignored) {}
            receiverRegistered = false;
        }
        try {
            executor.shutdownNow();
        } catch (Exception ignored) {}
        mainHandler.removeCallbacksAndMessages(null);
        releaseBitmap();
    }

    /** Releases large Earth VRAM buffers when Home goes to background under low-memory pressure. */
    public void trimMemory() {
        mainHandler.post(this::releaseBitmap);
    }

    private void releaseBitmap() {
        requestGeneration++;
        requestedHour = -1;
        bgFade.animate().cancel();
        bgFade.setAlpha(0f);
        bgFade.setImageDrawable(null);
        bgBase.setImageDrawable(null);
        // Drop references and let Android release the hardware bitmap after RenderThread is done with it.
        // Calling recycle() immediately after clearing an ImageView can race a frame already queued for drawing.
        currentBitmap = null;
        currentHour = -1;
    }

    private void checkAndRefreshHour(boolean force) {
        if (stopped) return;
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean hasCurrentBitmap = currentBitmap != null && !currentBitmap.isRecycled();
        if (!shouldRequestHour(hour, requestedHour, currentHour, hasCurrentBitmap, force)) return;

        final boolean lowRam = isLowRamDevice(context);
        Bitmap warmBitmap = null;
        synchronized (Earth24HourWallpaper.class) {
            if (processCachedBitmap != null && !processCachedBitmap.isRecycled()
                    && processCachedHour == hour && processCachedLowRam == lowRam) {
                warmBitmap = processCachedBitmap;
            }
        }
        if (warmBitmap != null) {
            final long generation = ++requestGeneration;
            applyDecodedBitmap(hour, warmBitmap, generation, force);
            return;
        }

        requestedHour = hour;
        final long generation = ++requestGeneration;
        executor.execute(() -> {
            if (stopped || generation != requestGeneration) return;
            File imgFile = getFileForHour(hour);
            if (!imgFile.exists()) {
                Log.w(TAG, "Solar wallpaper not found for hour " + hour + " at " + imgFile.getAbsolutePath());
                clearRequestIfCurrent(generation);
                return;
            }

            // Decode 4K JPGs to native TV resolution (1920x1080 on FHD/4K TVs) for razor-sharp visuals.
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(imgFile.getAbsolutePath(), bounds);
            android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
            int[] target = WallpaperSize.earthTargetSize(dm.widthPixels, dm.heightPixels, lowRam);
            int sample = WallpaperSize.sampleSize(bounds.outWidth, bounds.outHeight, target[0], target[1]);

            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = Math.max(1, sample);
            options.inPreferredConfig = Bitmap.Config.HARDWARE;
            Bitmap newBitmap = BitmapFactory.decodeFile(imgFile.getAbsolutePath(), options);
            if (newBitmap == null) {
                Log.e(TAG, "Failed to decode hardware bitmap for " + imgFile.getAbsolutePath());
                clearRequestIfCurrent(generation);
                return;
            }

            synchronized (Earth24HourWallpaper.class) {
                if (!stopped && generation == requestGeneration) {
                    processCachedHour = hour;
                    processCachedLowRam = lowRam;
                    processCachedBitmap = newBitmap;
                }
            }

            mainHandler.post(() -> applyDecodedBitmap(hour, newBitmap, generation, force));
        });
    }

    private void applyDecodedBitmap(int hour, Bitmap newBitmap, long generation, boolean force) {
        // A newer hour or a memory trim superseded this decode. Drop the unshown bitmap by reference;
        // recycle() is unnecessary for the hardware config and can race renderer ownership.
        if (stopped || generation != requestGeneration || newBitmap.isRecycled()) return;
        final Bitmap previous = currentBitmap;
        if (currentHour == -1 || force || previous == null) {
            bgFade.animate().cancel();
            currentBitmap = newBitmap;
            currentHour = hour;
            requestedHour = -1;
            bgBase.setImageBitmap(newBitmap);
            bgBase.setAlpha(1f);
            bgFade.setAlpha(0f);
            bgFade.setImageDrawable(null);
        } else {
            // Bitmap.Config.HARDWARE already draws directly in GPU; LAYER_TYPE_HARDWARE would allocate
            // a redundant 1080p FBO copy on Mali-G52.
            bgFade.animate().cancel();
            bgFade.setAlpha(0f);
            bgFade.setImageBitmap(newBitmap);
            bgFade.animate()
                    .alpha(1f)
                    .setDuration(2000)
                    .withEndAction(() -> {
                        if (stopped || generation != requestGeneration || newBitmap.isRecycled()) return;
                        bgBase.setImageBitmap(newBitmap);
                        bgFade.setAlpha(0f);
                        bgFade.setImageDrawable(null);
                        currentBitmap = newBitmap;
                        currentHour = hour;
                        requestedHour = -1;
                    })
                    .start();
        }
    }

    static boolean shouldRequestHour(int hour, int requestedHour, int currentHour,
                                     boolean hasCurrentBitmap, boolean force) {
        if (requestedHour == hour) return false;
        return force || !hasCurrentBitmap || currentHour != hour;
    }

    private void clearRequestIfCurrent(long generation) {
        mainHandler.post(() -> {
            if (generation == requestGeneration) requestedHour = -1;
        });
    }

    private File getFileForHour(int hour) {
        String fileName = String.format(Locale.US, "tierra_%02d.jpg", hour);
        File dir = context.getExternalFilesDir(null);
        if (dir != null && dir.exists()) {
            File f = new File(dir, fileName);
            if (f.exists()) return f;
        }
        return new File(new File(Environment.getExternalStorageDirectory(), RELATIVE_FALLBACK_DIR), fileName);
    }
}
