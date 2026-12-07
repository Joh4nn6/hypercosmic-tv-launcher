package com.gathin.tvhome;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.SurfaceTexture;
import android.hardware.display.DisplayManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Choreographer;
import android.view.Display;
import android.view.TextureView;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Dedicated OpenGL ES 2.0 deep-space starfield, Moon, and meteor renderer on TextureView.
 * Runs 100% off the UI thread on a Choreographer-paced Looper synchronized to display VSync,
 * uses adaptive VSync cadence (30 Hz steady drift / 60 Hz active meteors / 20 Hz screensaver),
 * cleanly recreates EGLSurface across lifecycle transitions, and preserves star/Moon state
 * across Activity.recreate() so returning from Settings never flashes or jumps.
 */
public class SpaceOverlayView extends TextureView implements TextureView.SurfaceTextureListener {

    private static final String TAG = "SpaceOverlayView";
    // Keep the star map stable if Android recreates the Activity/EGL thread while Settings covers Home.
    private static final long STARFIELD_SEED = new Random().nextLong();
    private static final int STAR_STRIDE_FLOATS = 8; // x, y, sizePx, alpha, r, g, b, sparkle
    private static final int MAX_METEORS = 3;
    // Two extra segments form a short cross-shaped flash when a rare pair meets.
    private static final int METEOR_VERTS = MAX_METEORS * 2 + 4;
    private static final int METEOR_STRIDE_FLOATS = 4; // x, y, alpha, lum

    // Process-level state preservation across MainActivity.recreate() (e.g. Launcher Settings return).
    private static final Object PROCESS_CACHE_LOCK = new Object();
    private static SavedSkyState savedSkyState;

    private static final class SavedSkyState {
        final int width;
        final int height;
        final int starCount;
        final int farCount;
        final float[] starX;
        final float[] starY;
        final float[] starVx;
        final float[] starVy;
        final float[] starSize;
        final float[] starBaseAlpha;
        final float[] starR;
        final float[] starG;
        final float[] starB;
        final float[] starPhase;
        final float[] starTwinkle;
        final float[] starTwinkleAmount;
        final float[] starSparkle;
        final boolean[] starInBand;
        final long savedAtMs;

        SavedSkyState(int width, int height, int starCount, int farCount,
                      float[] starX, float[] starY, float[] starVx, float[] starVy,
                      float[] starSize, float[] starBaseAlpha, float[] starR, float[] starG, float[] starB,
                      float[] starPhase, float[] starTwinkle, float[] starTwinkleAmount,
                      float[] starSparkle, boolean[] starInBand, long savedAtMs) {
            this.width = width;
            this.height = height;
            this.starCount = starCount;
            this.farCount = farCount;
            this.starX = starX;
            this.starY = starY;
            this.starVx = starVx;
            this.starVy = starVy;
            this.starSize = starSize;
            this.starBaseAlpha = starBaseAlpha;
            this.starR = starR;
            this.starG = starG;
            this.starB = starB;
            this.starPhase = starPhase;
            this.starTwinkle = starTwinkle;
            this.starTwinkleAmount = starTwinkleAmount;
            this.starSparkle = starSparkle;
            this.starInBand = starInBand;
            this.savedAtMs = savedAtMs;
        }
    }

    private final Object lock = new Object();
    private volatile boolean paused = false;
    private volatile boolean screenOffPaused = false;
    private volatile boolean idleMode = false;
    private volatile double observerLatDeg = SpaceAstronomy.DEFAULT_LAT_DEG;
    private volatile double observerLonDeg = SpaceAstronomy.DEFAULT_LON_DEG;
    private volatile boolean surfaceReady = false;
    private SurfaceTexture pendingSurface = null;
    private boolean surfaceDirty = false;
    private RenderThread renderThread;
    private View fallbackView;
    private DisplayManager displayManager;
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) {}
        @Override public void onDisplayRemoved(int displayId) {}
        @Override public void onDisplayChanged(int displayId) {
            if (displayId != Display.DEFAULT_DISPLAY) return;
            updateScreenOffState();
        }
    };
    private int renderWidth = 1920;
    private int renderHeight = 1080;
    private int starCount = 1500;
    private boolean lowRam;

    public SpaceOverlayView(Context context) {
        super(context);
        init();
    }

    public SpaceOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public SpaceOverlayView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setOpaque(false);
        ActivityManager manager = (ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
        lowRam = manager != null && manager.isLowRamDevice();
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        SpaceRenderQuality.Profile quality = SpaceRenderQuality.forDisplay(
                metrics.widthPixels, metrics.heightPixels, lowRam);
        renderWidth = quality.width;
        renderHeight = quality.height;
        starCount = quality.stars;
        refreshObserverLocation();
        setSurfaceTextureListener(this);
    }

    void refreshObserverLocation() {
        WeatherLocation.City city = WeatherLocation.get(getContext());
        if (city != null && Double.isFinite(city.latitude) && Double.isFinite(city.longitude)) {
            observerLatDeg = city.latitude;
            observerLonDeg = city.longitude;
        } else {
            java.util.TimeZone tz = java.util.TimeZone.getDefault();
            observerLatDeg = SpaceAstronomy.defaultLatitudeForTimezone(tz);
            observerLonDeg = SpaceAstronomy.defaultLongitudeForTimezone(tz);
        }
    }

    private void updateScreenOffState() {
        DisplayManager dm = displayManager;
        if (dm == null) return;
        Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
        int state = d != null ? d.getState() : Display.STATE_ON;
        boolean off = state == Display.STATE_OFF || state == Display.STATE_DOZE || state == Display.STATE_DOZE_SUSPEND;
        RenderThread thread;
        synchronized (lock) {
            if (screenOffPaused == off) return;
            screenOffPaused = off;
            thread = renderThread;
        }
        if (thread != null) thread.postStateSignal();
    }

    /** Clears process-cached sky state only under moderate/critical background memory pressure. */
    static void trimProcessCache() {
        synchronized (PROCESS_CACHE_LOCK) {
            savedSkyState = null;
        }
    }

    public void setFallbackView(@Nullable View view) {
        fallbackView = view;
        if (view != null) view.setVisibility(View.GONE);
    }

    private void showFallback(boolean show) {
        View fallback = fallbackView;
        if (fallback != null) fallback.post(() -> fallback.setVisibility(show ? View.VISIBLE : View.GONE));
    }

    public void pause() {
        RenderThread thread;
        synchronized (lock) {
            paused = true;
            thread = renderThread;
        }
        if (thread != null) thread.postStateSignal();
    }

    public void resume() {
        refreshObserverLocation();
        updateScreenOffState();
        RenderThread thread;
        synchronized (lock) {
            paused = false;
            if (isAvailable() && !surfaceReady) {
                SurfaceTexture st = getSurfaceTexture();
                if (st != null) {
                    st.setDefaultBufferSize(renderWidth, renderHeight);
                    pendingSurface = st;
                    surfaceReady = true;
                    surfaceDirty = true;
                }
            }
            if (surfaceReady && (renderThread == null || !renderThread.isAlive())) {
                renderThread = new RenderThread();
                renderThread.start();
                return;
            }
            thread = renderThread;
        }
        if (thread != null) thread.postStateSignal();
    }

    public void setIdleMode(boolean idle) {
        idleMode = idle;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (displayManager == null) {
            displayManager = (DisplayManager) getContext().getSystemService(Context.DISPLAY_SERVICE);
        }
        if (displayManager != null) {
            displayManager.registerDisplayListener(displayListener, new Handler(Looper.getMainLooper()));
            updateScreenOffState();
        }
        if (isAvailable()) {
            SurfaceTexture st = getSurfaceTexture();
            if (st != null) onSurfaceTextureAvailable(st, getWidth(), getHeight());
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (displayManager != null) {
            try { displayManager.unregisterDisplayListener(displayListener); }
            catch (RuntimeException ignored) {}
        }
        stopThread();
        super.onDetachedFromWindow();
    }

    @Override
    public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
        surface.setDefaultBufferSize(renderWidth, renderHeight);
        RenderThread thread = null;
        synchronized (lock) {
            pendingSurface = surface;
            surfaceReady = true;
            surfaceDirty = true;
            if (renderThread == null || !renderThread.isAlive()) {
                renderThread = new RenderThread();
                renderThread.start();
            } else {
                thread = renderThread;
            }
        }
        if (thread != null) thread.postStateSignal();
    }

    @Override
    public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
        surface.setDefaultBufferSize(renderWidth, renderHeight);
        RenderThread thread;
        synchronized (lock) {
            surfaceDirty = true;
            thread = renderThread;
        }
        if (thread != null) thread.postStateSignal();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
        RenderThread thread;
        synchronized (lock) {
            surfaceReady = false;
            pendingSurface = null;
            surfaceDirty = false;
            thread = renderThread;
        }
        // Unbind and destroy EGLSurface before returning true so Mali BufferQueue cannot deadlock.
        if (thread != null) thread.destroySurfaceSync();
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
        // Driven by RenderThread Choreographer VSync loop.
    }

    private void stopThread() {
        RenderThread thread;
        synchronized (lock) {
            surfaceReady = false;
            pendingSurface = null;
            surfaceDirty = false;
            thread = renderThread;
            renderThread = null;
            if (thread != null) thread.requestExit();
        }
        if (thread != null) {
            thread.quitSync();
            try {
                thread.join(250);
            } catch (InterruptedException ignored) {}
        }
    }

    private final class RenderThread extends Thread {
        private volatile boolean shouldExit = false;
        private volatile Looper glLooper;
        private volatile Handler glHandler;
        private Choreographer choreographer;
        private boolean frameScheduled = false;
        private boolean forceNextFrame = true;
        private long vsyncCounter = 0L;
        private boolean activeMeteorInFlight = false;
        private long lastFrameMs = 0L;

        private EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
        private EGLConfig cfg = null;
        private EGLContext eglCtx = EGL14.EGL_NO_CONTEXT;
        private EGLSurface eglSurf = EGL14.EGL_NO_SURFACE;
        private boolean programsInitialized = false;
        private int lastViewportW = 0;
        private int lastViewportH = 0;
        private final int[] eglQueryBuf = new int[1];

        private int starProg = 0;
        private int lineProg = 0;
        private int milkyWayProg = 0;
        private int milkyWayBlitProg = 0;
        private int galaxy3dProg = 0;
        private int moonProgram = 0;
        private int aPos, aSize, aAlpha, aColor, aSparkle, uScreen, uPointScale, uOccludeEarth, uEarthCenter, uEarthRadius;
        private int mwQuad, mwuScreen, mwuEarthCenter, mwuEarthRadius, mwuDrift;
        private int mwBlitQuad = -1, mwBlitTex = -1;
        private int g3Quad = -1, g3uScreen = -1, g3uCenter = -1, g3uRadius = -1, g3uEarthCenter = -1,
                g3uEarthRadius = -1, g3uSpin = -1, g3uAlpha = -1;
        private int milkyWayFbo = 0;
        private int milkyWayFboTex = 0;
        private int cachedMwWidth = 0;
        private int cachedMwHeight = 0;
        private float cachedMwDrift = -10f;
        private int mQuad, muScreen, muCenter, muRadius, muSunCel, muMoonBasis, muLibration,
                muEclipseOffset, muEclipseRadii, muTexture;
        private int lPos, lAlpha, lLum, luScreen, luEarthCenter, luEarthRadius;

        private final Random random = new Random(STARFIELD_SEED);
        private final Random eventRandom = new Random();
        private final float[] starX = new float[starCount];
        private final float[] starY = new float[starCount];
        private final float[] starVx = new float[starCount];
        private final float[] starVy = new float[starCount];
        private final float[] starSize = new float[starCount];
        private final float[] starBaseAlpha = new float[starCount];
        private final float[] starR = new float[starCount];
        private final float[] starG = new float[starCount];
        private final float[] starB = new float[starCount];
        private final float[] starPhase = new float[starCount];
        private final float[] starTwinkle = new float[starCount];
        private final float[] starTwinkleAmount = new float[starCount];
        private final float[] starSparkle = new float[starCount];
        private final boolean[] starInBand = new boolean[starCount];
        private int farCount = starCount;

        private final float[] starVerts = new float[starCount * STAR_STRIDE_FLOATS];
        private final FloatBuffer starBuf = ByteBuffer
                .allocateDirect(starVerts.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();

        private final boolean[] mActive = new boolean[MAX_METEORS];
        private final float[] mStartX = new float[MAX_METEORS];
        private final float[] mStartY = new float[MAX_METEORS];
        private final float[] mLen = new float[MAX_METEORS];
        private final float[] mAngle = new float[MAX_METEORS];
        private final long[] mStartMs = new long[MAX_METEORS];
        private final long[] mDurMs = new long[MAX_METEORS];
        private long nextMeteorAtMs = 0;
        private float collisionX;
        private float collisionY;
        private long collisionFlashAtMs;
        private long collisionFlashEndMs;

        private volatile Bitmap pendingMoonBitmap;
        private volatile boolean moonDecodeStarted = false;
        private int moonTexture = 0;
        private long nextMoonStateAtMs = 0L;
        private MoonCycle.State moonState;
        private SpaceAstronomy.State astroState;

        private final float[] moonQuad = {-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f};
        private final FloatBuffer moonBuffer = ByteBuffer
                .allocateDirect(moonQuad.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();

        private final float[] meteorVerts = new float[METEOR_VERTS * METEOR_STRIDE_FLOATS];
        private final FloatBuffer meteorBuf = ByteBuffer
                .allocateDirect(meteorVerts.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();

        private final Runnable stateSignalTask = this::reconcileStateOnGlThread;

        private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
            @Override
            public void doFrame(long frameTimeNanos) {
                frameScheduled = false;
                renderTick();
            }
        };

        RenderThread() {
            super("SpaceGLThread");
            moonBuffer.put(moonQuad);
            moonBuffer.position(0);
            initStars();
        }

        void requestExit() {
            shouldExit = true;
            Handler h = glHandler;
            if (h != null) h.post(stateSignalTask);
        }

        void postStateSignal() {
            Handler h = glHandler;
            if (h != null && !shouldExit) h.post(stateSignalTask);
        }

        void destroySurfaceSync() {
            Handler h = glHandler;
            if (h == null || shouldExit) return;
            final CountDownLatch latch = new CountDownLatch(1);
            boolean posted = h.post(() -> {
                try {
                    saveSkyState();
                    unscheduleFrame();
                    destroyEglSurface();
                } finally {
                    latch.countDown();
                }
            });
            if (posted) {
                try {
                    latch.await(150, TimeUnit.MILLISECONDS);
                } catch (InterruptedException ignored) {}
            }
        }

        void quitSync() {
            Handler h = glHandler;
            if (h != null) {
                h.post(() -> {
                    unscheduleFrame();
                    Looper l = glLooper;
                    if (l != null) l.quitSafely();
                });
            }
        }

        private void unscheduleFrame() {
            if (frameScheduled && choreographer != null) {
                choreographer.removeFrameCallback(frameCallback);
                frameScheduled = false;
            }
        }

        private void scheduleFrame() {
            if (!frameScheduled && choreographer != null && !shouldExit && !paused && !screenOffPaused && surfaceReady) {
                frameScheduled = true;
                choreographer.postFrameCallback(frameCallback);
            }
        }

        private void initStars() {
            SavedSkyState restored;
            synchronized (PROCESS_CACHE_LOCK) {
                restored = savedSkyState;
            }
            if (restored != null && restored.width == renderWidth && restored.height == renderHeight
                    && restored.starCount == starCount) {
                System.arraycopy(restored.starX, 0, starX, 0, starCount);
                System.arraycopy(restored.starY, 0, starY, 0, starCount);
                System.arraycopy(restored.starVx, 0, starVx, 0, starCount);
                System.arraycopy(restored.starVy, 0, starVy, 0, starCount);
                System.arraycopy(restored.starSize, 0, starSize, 0, starCount);
                System.arraycopy(restored.starBaseAlpha, 0, starBaseAlpha, 0, starCount);
                System.arraycopy(restored.starR, 0, starR, 0, starCount);
                System.arraycopy(restored.starG, 0, starG, 0, starCount);
                System.arraycopy(restored.starB, 0, starB, 0, starCount);
                System.arraycopy(restored.starPhase, 0, starPhase, 0, starCount);
                System.arraycopy(restored.starTwinkle, 0, starTwinkle, 0, starCount);
                System.arraycopy(restored.starTwinkleAmount, 0, starTwinkleAmount, 0, starCount);
                System.arraycopy(restored.starSparkle, 0, starSparkle, 0, starCount);
                System.arraycopy(restored.starInBand, 0, starInBand, 0, starCount);
                farCount = restored.farCount;
                float gapDt = Math.min(0.25f, Math.max(0f, (SystemClock.uptimeMillis() - restored.savedAtMs) / 1000f));
                if (gapDt > 0f) {
                    for (int i = 0; i < starCount; i++) {
                        advanceAndWrapStar(i, gapDt);
                    }
                }
                return;
            }

            final float[][] spectral = {
                    {1.00f, 1.00f, 1.00f}, // Class A Pure White
                    {0.84f, 0.92f, 1.00f}, // Class B Ice Blue
                    {1.00f, 0.96f, 0.87f}, // Class G Warm White
                    {1.00f, 0.86f, 0.72f}, // Class K Pale Amber
                    {0.74f, 0.85f, 1.00f}, // Class O Diamond Blue
                    {1.00f, 0.80f, 0.68f}  // Class M Soft Coral Giant
            };

            float[] tmpX = new float[starCount];
            float[] tmpY = new float[starCount];
            float[] tmpVx = new float[starCount];
            float[] tmpVy = new float[starCount];
            float[] tmpSize = new float[starCount];
            float[] tmpAlpha = new float[starCount];
            float[] tmpR = new float[starCount];
            float[] tmpG = new float[starCount];
            float[] tmpB = new float[starCount];
            float[] tmpPhase = new float[starCount];
            float[] tmpTwinkle = new float[starCount];
            float[] tmpTwinkleAmt = new float[starCount];
            float[] tmpSparkle = new float[starCount];
            boolean[] tmpInBand = new boolean[starCount];
            boolean[] tmpFg = new boolean[starCount];

            int farTotal = 0;
            for (int i = 0; i < starCount; i++) {
                tmpX[i] = random.nextFloat() * (renderWidth + 80f) - 20f;
                // 38% concentrated along the tilted Milky Way core, 62% filling the entire outer dark cosmos.
                tmpInBand[i] = random.nextFloat() < 0.38f;
                tmpY[i] = initialStarY(tmpX[i], tmpInBand[i]);
                float[] col = spectral[random.nextInt(spectral.length)];
                tmpR[i] = col[0];
                tmpG[i] = col[1];
                tmpB[i] = col[2];

                float sizeScale = renderHeight / 1080f;
                float kind = random.nextFloat();
                float depth;
                if (kind < 0.46f) {
                    // Distant cosmic pinpoint stars (deep dark sky realism)
                    tmpSize[i] = (1.15f + random.nextFloat() * 0.70f) * sizeScale;
                    tmpAlpha[i] = 0.26f + random.nextFloat() * 0.22f;
                    tmpSparkle[i] = 0f;
                    depth = 0.06f + random.nextFloat() * 0.26f;
                } else if (kind < 0.82f) {
                    // Mid-field spectral stars
                    tmpSize[i] = (2.15f + random.nextFloat() * 1.20f) * sizeScale;
                    tmpAlpha[i] = 0.56f + random.nextFloat() * 0.26f;
                    tmpSparkle[i] = 0f;
                    depth = 0.34f + random.nextFloat() * 0.36f;
                } else {
                    // Bright high-contrast supergiant stars with sharp 4-point diffraction spikes
                    tmpSize[i] = (3.85f + random.nextFloat() * 2.65f) * sizeScale;
                    tmpAlpha[i] = 0.88f + random.nextFloat() * 0.12f;
                    tmpSparkle[i] = 0.62f + random.nextFloat() * 0.38f;
                    depth = 0.72f + random.nextFloat() * 0.28f;
                }
                tmpFg[i] = kind >= 0.46f && random.nextFloat() < 0.16f;
                if (!tmpFg[i]) farTotal++;
                tmpVx[i] = -(0.18f + depth * depth * 2.85f) * SpaceEventMath.STAR_SPEED_MULTIPLIER * sizeScale;
                tmpVy[i] = SpaceEventMath.alignedStarVy(tmpVx[i]);
                tmpPhase[i] = random.nextFloat() * 6.283185f;
                tmpTwinkle[i] = 0.008f + random.nextFloat() * 0.007f;
                tmpTwinkleAmt[i] = SpaceEventMath.sampleStarTwinkleAmount(random);
            }

            // Partition stars into contiguous [far | near] slices so both GL passes have zero fragment discard.
            farCount = farTotal;
            int farIdx = 0;
            int nearIdx = farTotal;
            for (int i = 0; i < starCount; i++) {
                int dst = tmpFg[i] ? nearIdx++ : farIdx++;
                starX[dst] = tmpX[i];
                starY[dst] = tmpY[i];
                starVx[dst] = tmpVx[i];
                starVy[dst] = tmpVy[i];
                starSize[dst] = tmpSize[i];
                starBaseAlpha[dst] = tmpAlpha[i];
                starR[dst] = tmpR[i];
                starG[dst] = tmpG[i];
                starB[dst] = tmpB[i];
                starPhase[dst] = tmpPhase[i];
                starTwinkle[dst] = tmpTwinkle[i];
                starTwinkleAmount[dst] = tmpTwinkleAmt[i];
                starSparkle[dst] = tmpSparkle[i];
                starInBand[dst] = tmpInBand[i];
            }
        }

        private void saveSkyState() {
            SavedSkyState snapshot = new SavedSkyState(
                    renderWidth, renderHeight, starCount, farCount,
                    starX.clone(), starY.clone(), starVx.clone(), starVy.clone(),
                    starSize.clone(), starBaseAlpha.clone(), starR.clone(), starG.clone(), starB.clone(),
                    starPhase.clone(), starTwinkle.clone(), starTwinkleAmount.clone(),
                    starSparkle.clone(), starInBand.clone(), SystemClock.uptimeMillis());
            synchronized (PROCESS_CACHE_LOCK) {
                savedSkyState = snapshot;
            }
        }

        private float initialStarY(float x, boolean inBand) {
            if (!inBand) return random.nextFloat() * renderHeight;
            double spread = random.nextGaussian() * (155.0 * (renderHeight / 1080.0));
            return Math.max(0f, Math.min(renderHeight, galaxyBandCenter(x) + (float) spread));
        }

        private float galaxyBandCenter(float x) {
            return SpaceEventMath.galaxyBandCenterY(x, renderWidth, renderHeight);
        }

        private void advanceAndWrapStar(int i, float dt) {
            float x = starX[i] + starVx[i] * dt;
            float y = starY[i] + starVy[i] * dt;
            if (!starInBand[i] && y < -10f) {
                y += renderHeight + 20f;
            }
            if (x < -20f) {
                float oldCenter = galaxyBandCenter(x);
                float span = renderWidth + 40f;
                x += span;
                if (starInBand[i]) {
                    // Preserve exact perpendicular offset from the diagonal Milky Way axis across wraps.
                    float bandOffset = y - oldCenter;
                    y = Math.max(0f, Math.min(renderHeight, galaxyBandCenter(x) + bandOffset));
                } else {
                    y = initialStarY(x, false);
                }
            }
            starX[i] = x;
            starY[i] = y;
        }

        private float dustLaneOpacity(float x, float y) {
            float offset = y - galaxyBandCenter(x);
            float distanceToLane = Math.min(Math.abs(offset - 31f), Math.abs(offset + 31f));
            return distanceToLane < 10f ? 0.20f : 1f;
        }

        @Override
        public void run() {
            if (!initEglDisplayAndContext()) {
                showFallback(true);
                clearSelfRef();
                return;
            }

            Looper.prepare();
            glLooper = Looper.myLooper();
            glHandler = new Handler(glLooper);
            choreographer = Choreographer.getInstance();

            lastFrameMs = SystemClock.uptimeMillis();
            nextMeteorAtMs = lastFrameMs + sampleMeteorWaitMs();

            try {
                reconcileStateOnGlThread();
                if (!shouldExit) {
                    Looper.loop();
                }
            } finally {
                saveSkyState();
                unscheduleFrame();
                cleanupGlAndEgl();
                clearSelfRef();
            }
        }

        private void clearSelfRef() {
            synchronized (lock) {
                if (renderThread == this) renderThread = null;
            }
        }

        private boolean initEglDisplayAndContext() {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (dpy == EGL14.EGL_NO_DISPLAY) return false;
            int[] vers = new int[2];
            if (!EGL14.eglInitialize(dpy, vers, 0, vers, 1)) {
                dpy = EGL14.EGL_NO_DISPLAY;
                return false;
            }
            int[] cfgAttr = {
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] numCfg = new int[1];
            if (!EGL14.eglChooseConfig(dpy, cfgAttr, 0, configs, 0, 1, numCfg, 0) || numCfg[0] == 0) {
                EGL14.eglTerminate(dpy);
                dpy = EGL14.EGL_NO_DISPLAY;
                return false;
            }
            cfg = configs[0];
            int[] ctxAttr = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
            eglCtx = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT, ctxAttr, 0);
            if (eglCtx == EGL14.EGL_NO_CONTEXT) {
                EGL14.eglTerminate(dpy);
                dpy = EGL14.EGL_NO_DISPLAY;
                return false;
            }
            return true;
        }

        private void destroyEglSurface() {
            if (dpy != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (eglSurf != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(dpy, eglSurf);
                    eglSurf = EGL14.EGL_NO_SURFACE;
                }
            }
        }

        private boolean ensureEglSurface(SurfaceTexture st) {
            destroyEglSurface();
            st.setDefaultBufferSize(renderWidth, renderHeight);
            int[] surfAttr = {EGL14.EGL_NONE};
            eglSurf = EGL14.eglCreateWindowSurface(dpy, cfg, st, surfAttr, 0);
            if (eglSurf == EGL14.EGL_NO_SURFACE) return false;
            if (!EGL14.eglMakeCurrent(dpy, eglSurf, eglSurf, eglCtx)) {
                EGL14.eglDestroySurface(dpy, eglSurf);
                eglSurf = EGL14.EGL_NO_SURFACE;
                return false;
            }
            // Choreographer paces VSync; 0 avoids redundant swap-interval stalling in TextureView BufferQueue.
            EGL14.eglSwapInterval(dpy, 0);
            lastViewportW = 0;
            lastViewportH = 0;
            syncViewportToSurface();
            return true;
        }

        private void syncViewportToSurface() {
            if (dpy == EGL14.EGL_NO_DISPLAY || eglSurf == EGL14.EGL_NO_SURFACE) return;
            EGL14.eglQuerySurface(dpy, eglSurf, EGL14.EGL_WIDTH, eglQueryBuf, 0);
            int w = eglQueryBuf[0];
            EGL14.eglQuerySurface(dpy, eglSurf, EGL14.EGL_HEIGHT, eglQueryBuf, 0);
            int h = eglQueryBuf[0];
            if (w > 0 && h > 0 && (w != lastViewportW || h != lastViewportH)) {
                lastViewportW = w;
                lastViewportH = h;
                GLES20.glViewport(0, 0, w, h);
            }
        }

        private boolean initProgramsIfNeeded() {
            if (programsInitialized) return true;
            starProg = createProgram(STAR_VS, STAR_FS);
            lineProg = createProgram(LINE_VS, LINE_FS);
            if (starProg == 0 || lineProg == 0) return false;
            milkyWayProg = createProgram(MILKYWAY_VS, MILKYWAY_FS);
            if (milkyWayProg == 0) Log.w(TAG, "Milky Way shader unavailable; keeping stars active");
            moonProgram = createProgram(MOON_VS, MOON_FS);
            if (moonProgram == 0) Log.w(TAG, "Moon shader unavailable; keeping the star scene active");
            galaxy3dProg = createProgram(GALAXY_3D_VS, GALAXY_3D_FS);
            if (galaxy3dProg != 0) {
                g3Quad = GLES20.glGetAttribLocation(galaxy3dProg, "aQuad");
                g3uScreen = GLES20.glGetUniformLocation(galaxy3dProg, "uScreen");
                g3uCenter = GLES20.glGetUniformLocation(galaxy3dProg, "uCenter");
                g3uRadius = GLES20.glGetUniformLocation(galaxy3dProg, "uRadius");
                g3uEarthCenter = GLES20.glGetUniformLocation(galaxy3dProg, "uEarthCenter");
                g3uEarthRadius = GLES20.glGetUniformLocation(galaxy3dProg, "uEarthRadius");
                g3uSpin = GLES20.glGetUniformLocation(galaxy3dProg, "uSpin");
                g3uAlpha = GLES20.glGetUniformLocation(galaxy3dProg, "uAlpha");
            }

            aPos = GLES20.glGetAttribLocation(starProg, "aPos");
            aSize = GLES20.glGetAttribLocation(starProg, "aSize");
            aAlpha = GLES20.glGetAttribLocation(starProg, "aAlpha");
            aColor = GLES20.glGetAttribLocation(starProg, "aColor");
            aSparkle = GLES20.glGetAttribLocation(starProg, "aSparkle");
            uScreen = GLES20.glGetUniformLocation(starProg, "uScreen");
            uPointScale = GLES20.glGetUniformLocation(starProg, "uPointScale");
            uOccludeEarth = GLES20.glGetUniformLocation(starProg, "uOccludeEarth");
            uEarthCenter = GLES20.glGetUniformLocation(starProg, "uEarthCenter");
            uEarthRadius = GLES20.glGetUniformLocation(starProg, "uEarthRadius");

            if (milkyWayProg != 0) {
                mwQuad = GLES20.glGetAttribLocation(milkyWayProg, "aQuad");
                mwuScreen = GLES20.glGetUniformLocation(milkyWayProg, "uScreen");
                mwuEarthCenter = GLES20.glGetUniformLocation(milkyWayProg, "uEarthCenter");
                mwuEarthRadius = GLES20.glGetUniformLocation(milkyWayProg, "uEarthRadius");
                mwuDrift = GLES20.glGetUniformLocation(milkyWayProg, "uDrift");
                milkyWayBlitProg = createProgram(MILKYWAY_BLIT_VS, MILKYWAY_BLIT_FS);
                if (milkyWayBlitProg != 0) {
                    mwBlitQuad = GLES20.glGetAttribLocation(milkyWayBlitProg, "aQuad");
                    mwBlitTex = GLES20.glGetUniformLocation(milkyWayBlitProg, "uTex");
                }
            } else {
                mwQuad = -1;
            }

            mQuad = moonProgram == 0 ? -1 : GLES20.glGetAttribLocation(moonProgram, "aQuad");
            muScreen = moonProgram == 0 ? -1 : GLES20.glGetUniformLocation(moonProgram, "uScreen");
            muCenter = moonProgram == 0 ? -1 : GLES20.glGetUniformLocation(moonProgram, "uCenter");
            muRadius = moonProgram == 0 ? -1 : GLES20.glGetUniformLocation(moonProgram, "uRadius");
            muSunCel = moonProgram == 0 ? -1 : GLES20.glGetUniformLocation(moonProgram, "uMoonSunCel");
            muMoonBasis = moonProgram == 0 ? -1 : GLES20.glGetUniformLocation(moonProgram, "uMoonBasis");
            muLibration = moonProgram == 0 ? -1 : GLES20.glGetUniformLocation(moonProgram, "uLibration");
            muEclipseOffset = moonProgram == 0 ? -1 : GLES20.glGetUniformLocation(moonProgram, "uEclipseOffset");
            muEclipseRadii = moonProgram == 0 ? -1 : GLES20.glGetUniformLocation(moonProgram, "uEclipseRadii");
            muTexture = moonProgram == 0 ? -1 : GLES20.glGetUniformLocation(moonProgram, "uMoonMap");

            lPos = GLES20.glGetAttribLocation(lineProg, "aPos");
            lAlpha = GLES20.glGetAttribLocation(lineProg, "aAlpha");
            lLum = GLES20.glGetAttribLocation(lineProg, "aLum");
            luScreen = GLES20.glGetUniformLocation(lineProg, "uScreen");
            luEarthCenter = GLES20.glGetUniformLocation(lineProg, "uEarthCenter");
            luEarthRadius = GLES20.glGetUniformLocation(lineProg, "uEarthRadius");

            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glClearColor(0f, 0f, 0f, 0f);
            GLES20.glLineWidth(2.0f);

            prepareMoonBitmap();
            programsInitialized = true;
            return true;
        }

        private void reconcileStateOnGlThread() {
            if (shouldExit) {
                unscheduleFrame();
                if (glLooper != null) glLooper.quitSafely();
                return;
            }

            boolean isPaused;
            boolean isReady;
            boolean needSurface;
            SurfaceTexture st;
            synchronized (lock) {
                isPaused = paused || screenOffPaused;
                isReady = surfaceReady;
                st = pendingSurface;
                needSurface = surfaceDirty;
                if (needSurface && st != null) surfaceDirty = false;
            }

            if (isPaused || !isReady || st == null) {
                unscheduleFrame();
                saveSkyState();
                return;
            }

            if (needSurface || eglSurf == EGL14.EGL_NO_SURFACE) {
                if (!ensureEglSurface(st)) {
                    showFallback(true);
                    shouldExit = true;
                    if (glLooper != null) glLooper.quitSafely();
                    return;
                }
                if (!initProgramsIfNeeded()) {
                    showFallback(true);
                    shouldExit = true;
                    if (glLooper != null) glLooper.quitSafely();
                    return;
                }
                showFallback(false);
                lastFrameMs = SystemClock.uptimeMillis();
            }

            forceNextFrame = true;
            scheduleFrame();
        }

        private void renderTick() {
            if (shouldExit) {
                if (glLooper != null) glLooper.quitSafely();
                return;
            }

            boolean needReconcile = false;
            synchronized (lock) {
                if (paused || screenOffPaused || !surfaceReady || pendingSurface == null) {
                    unscheduleFrame();
                    return;
                }
                if (surfaceDirty || eglSurf == EGL14.EGL_NO_SURFACE) {
                    needReconcile = true;
                }
            }
            if (needReconcile) {
                reconcileStateOnGlThread();
                return;
            }

            vsyncCounter++;
            int divisor = SpaceRenderQuality.vsyncDivisor(lowRam, idleMode, activeMeteorInFlight);
            if (!forceNextFrame && (vsyncCounter % divisor) != 0) {
                scheduleFrame();
                return;
            }
            forceNextFrame = false;

            long now = SystemClock.uptimeMillis();
            float dt = Math.min(0.066f, Math.max(0.001f, (now - lastFrameMs) / 1000f));
            lastFrameMs = now;

            syncViewportToSurface();
            uploadPendingMoonTexture();
            long utcMs = System.currentTimeMillis();
            if (moonState == null || astroState == null || now >= nextMoonStateAtMs) {
                moonState = MoonCycle.atUtcMillis(utcMs);
                astroState = SpaceAstronomy.atUtcMillis(utcMs, observerLatDeg, observerLonDeg);
                nextMoonStateAtMs = now + 1000L;
            }
            updateStars(dt, now);
            int meteorVertexCount = updateMeteors(now);
            activeMeteorInFlight = meteorVertexCount > 0 || (now >= collisionFlashAtMs && now < collisionFlashEndMs);

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

            float earthCx = SpaceSceneGeometry.centerX(renderWidth);
            float earthCy = SpaceSceneGeometry.centerY(renderHeight);
            float earthR = SpaceSceneGeometry.radius(renderHeight);

            // 1. Volumetric 3D Milky Way galactic band & cosmic dust lanes (strictly outside Earth's disc)
            float galaxyDrift = (float) ((utcMs % 36000_000L) / 36000_000.0) * 0.24f;
            drawMilkyWay(earthCx, earthCy, earthR, galaxyDrift);

            // 1b. Distant tilted 3D spiral galaxy drifting majestically across the extragalactic background
            drawDistantGalaxy3D(earthCx, earthCy, earthR, utcMs);

            // 2. Far 3D starfield (behind Moon, occluded behind Earth)
            float pointScale = (lastViewportH > 0 && renderHeight > 0)
                    ? Math.max(0.5f, Math.min(2.5f, (float) lastViewportH / renderHeight))
                    : 1.0f;
            GLES20.glUseProgram(starProg);
            GLES20.glUniform2f(uScreen, renderWidth, renderHeight);
            GLES20.glUniform1f(uPointScale, pointScale);
            GLES20.glUniform2f(uEarthCenter, earthCx, earthCy);
            GLES20.glUniform1f(uEarthRadius, earthR);
            bindStarAttributes();
            if (farCount > 0) {
                GLES20.glUniform1f(uOccludeEarth, 1f);
                GLES20.glDrawArrays(GLES20.GL_POINTS, 0, farCount);
            }

            // 3. Real-time 3D Moon (Shared ephemeris, Southern/Northern parallactic tilt, LROC crater relief, Eclipses)
            drawMoon(astroState);

            // 4. Near parallax 3D stars (occluded cleanly behind Earth so stars never bleed across continents)
            int nearCount = starCount - farCount;
            if (nearCount > 0) {
                GLES20.glUseProgram(starProg);
                bindStarAttributes();
                GLES20.glUniform1f(uOccludeEarth, 1f);
                GLES20.glDrawArrays(GLES20.GL_POINTS, farCount, nearCount);
            }
            disableStarAttributes();

            // 4. Meteors (single batched GL_LINES draw call)
            if (meteorVertexCount > 0) {
                GLES20.glUseProgram(lineProg);
                GLES20.glUniform2f(luScreen, renderWidth, renderHeight);
                GLES20.glUniform2f(luEarthCenter, SpaceSceneGeometry.centerX(renderWidth),
                        SpaceSceneGeometry.centerY(renderHeight));
                GLES20.glUniform1f(luEarthRadius, SpaceSceneGeometry.radius(renderHeight));
                meteorBuf.position(0);
                GLES20.glEnableVertexAttribArray(lPos);
                GLES20.glVertexAttribPointer(lPos, 2, GLES20.GL_FLOAT, false, METEOR_STRIDE_FLOATS * 4, meteorBuf);
                meteorBuf.position(2);
                GLES20.glEnableVertexAttribArray(lAlpha);
                GLES20.glVertexAttribPointer(lAlpha, 1, GLES20.GL_FLOAT, false, METEOR_STRIDE_FLOATS * 4, meteorBuf);
                meteorBuf.position(3);
                GLES20.glEnableVertexAttribArray(lLum);
                GLES20.glVertexAttribPointer(lLum, 1, GLES20.GL_FLOAT, false, METEOR_STRIDE_FLOATS * 4, meteorBuf);
                GLES20.glDrawArrays(GLES20.GL_LINES, 0, meteorVertexCount);
                GLES20.glDisableVertexAttribArray(lPos);
                GLES20.glDisableVertexAttribArray(lAlpha);
                GLES20.glDisableVertexAttribArray(lLum);
            }

            if (shouldExit || !surfaceReady) return;
            if (!EGL14.eglSwapBuffers(dpy, eglSurf)) {
                Log.w(TAG, "EGL swap failed: " + EGL14.eglGetError());
                showFallback(true);
                shouldExit = true;
                if (glLooper != null) glLooper.quitSafely();
                return;
            }

            scheduleFrame();
        }

        private void bindStarAttributes() {
            starBuf.position(0);
            GLES20.glEnableVertexAttribArray(aPos);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, STAR_STRIDE_FLOATS * 4, starBuf);
            starBuf.position(2);
            GLES20.glEnableVertexAttribArray(aSize);
            GLES20.glVertexAttribPointer(aSize, 1, GLES20.GL_FLOAT, false, STAR_STRIDE_FLOATS * 4, starBuf);
            starBuf.position(3);
            GLES20.glEnableVertexAttribArray(aAlpha);
            GLES20.glVertexAttribPointer(aAlpha, 1, GLES20.GL_FLOAT, false, STAR_STRIDE_FLOATS * 4, starBuf);
            starBuf.position(4);
            GLES20.glEnableVertexAttribArray(aColor);
            GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, STAR_STRIDE_FLOATS * 4, starBuf);
            if (aSparkle >= 0) {
                starBuf.position(7);
                GLES20.glEnableVertexAttribArray(aSparkle);
                GLES20.glVertexAttribPointer(aSparkle, 1, GLES20.GL_FLOAT, false, STAR_STRIDE_FLOATS * 4, starBuf);
            }
        }

        private void disableStarAttributes() {
            GLES20.glDisableVertexAttribArray(aPos);
            GLES20.glDisableVertexAttribArray(aSize);
            GLES20.glDisableVertexAttribArray(aAlpha);
            GLES20.glDisableVertexAttribArray(aColor);
            if (aSparkle >= 0) GLES20.glDisableVertexAttribArray(aSparkle);
        }

        private void cleanupGlAndEgl() {
            if (dpy != EGL14.EGL_NO_DISPLAY && eglCtx != EGL14.EGL_NO_CONTEXT) {
                if (eglSurf != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglMakeCurrent(dpy, eglSurf, eglSurf, eglCtx);
                }
                if (starProg != 0) { GLES20.glDeleteProgram(starProg); starProg = 0; }
                if (lineProg != 0) { GLES20.glDeleteProgram(lineProg); lineProg = 0; }
                if (milkyWayProg != 0) { GLES20.glDeleteProgram(milkyWayProg); milkyWayProg = 0; }
                if (milkyWayBlitProg != 0) { GLES20.glDeleteProgram(milkyWayBlitProg); milkyWayBlitProg = 0; }
                if (galaxy3dProg != 0) { GLES20.glDeleteProgram(galaxy3dProg); galaxy3dProg = 0; }
                if (moonProgram != 0) { GLES20.glDeleteProgram(moonProgram); moonProgram = 0; }
                deleteTexture(moonTexture); moonTexture = 0;
                deleteTexture(milkyWayFboTex); milkyWayFboTex = 0;
                if (milkyWayFbo != 0) {
                    GLES20.glDeleteFramebuffers(1, new int[]{milkyWayFbo}, 0);
                    milkyWayFbo = 0;
                }
                cachedMwDrift = -10f;
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (eglSurf != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(dpy, eglSurf);
                    eglSurf = EGL14.EGL_NO_SURFACE;
                }
                EGL14.eglDestroyContext(dpy, eglCtx);
                eglCtx = EGL14.EGL_NO_CONTEXT;
                EGL14.eglTerminate(dpy);
                dpy = EGL14.EGL_NO_DISPLAY;
            }
            recyclePending(pendingMoonBitmap); pendingMoonBitmap = null;
        }

        private void deleteTexture(int tex) {
            if (tex != 0) {
                int[] arr = {tex};
                GLES20.glDeleteTextures(1, arr, 0);
            }
        }

        private void recyclePending(@Nullable Bitmap bmp) {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        }

        private void prepareMoonBitmap() {
            if (moonDecodeStarted) return;
            moonDecodeStarted = true;
            Thread moonDecoder = new Thread(() -> {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inScaled = false;
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                options.inSampleSize = 1; // Full native 2048x1024 LROC map
                Bitmap bitmap = BitmapFactory.decodeResource(getResources(), R.drawable.moon_lroc_2k, options);
                if (bitmap == null) {
                    Log.w(TAG, "Moon map could not be decoded; stars and Earth remain active");
                    return;
                }
                if (shouldExit) recyclePending(bitmap);
                else pendingMoonBitmap = bitmap;
            }, "MoonTextureDecode");
            moonDecoder.setDaemon(true);
            moonDecoder.start();
        }

        private void uploadPendingMoonTexture() {
            if (moonProgram != 0 && moonTexture == 0 && pendingMoonBitmap != null) {
                Bitmap bmp = pendingMoonBitmap;
                pendingMoonBitmap = null;
                moonTexture = uploadMipmappedTexture(bmp);
            }
        }

        private int uploadMipmappedTexture(@Nullable Bitmap bitmap) {
            if (bitmap == null || bitmap.isRecycled()) return 0;
            int[] texture = new int[1];
            GLES20.glGenTextures(1, texture, 0);
            if (texture[0] == 0) {
                bitmap.recycle();
                return 0;
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
            bitmap.recycle(); // Free Java heap immediately once uploaded to GPU memory.
            int error = GLES20.glGetError();
            if (error != GLES20.GL_NO_ERROR) {
                GLES20.glDeleteTextures(1, texture, 0);
                Log.w(TAG, "Moon texture upload failed: GL " + error);
                return 0;
            }
            return texture[0];
        }

        private static final int MILKYWAY_FBO_W = 480;
        private static final int MILKYWAY_FBO_H = 270;

        private boolean ensureMilkyWayFbo() {
            if (milkyWayFbo != 0 && milkyWayFboTex != 0) return true;
            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            if (tex[0] == 0) return false;
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, MILKYWAY_FBO_W, MILKYWAY_FBO_H, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            int[] fbo = new int[1];
            GLES20.glGenFramebuffers(1, fbo, 0);
            if (fbo[0] == 0) {
                deleteTexture(tex[0]);
                return false;
            }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0]);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, tex[0], 0);
            int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                GLES20.glDeleteFramebuffers(1, fbo, 0);
                deleteTexture(tex[0]);
                return false;
            }
            milkyWayFboTex = tex[0];
            milkyWayFbo = fbo[0];
            return true;
        }

        private void drawMilkyWay(float earthCx, float earthCy, float earthR, float drift) {
            if (milkyWayProg == 0 || mwQuad < 0) return;
            if (milkyWayBlitProg != 0 && mwBlitQuad >= 0 && mwBlitTex >= 0 && ensureMilkyWayFbo()) {
                if (cachedMwWidth != renderWidth || cachedMwHeight != renderHeight
                        || Math.abs(drift - cachedMwDrift) >= 0.00025f) {
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, milkyWayFbo);
                    GLES20.glViewport(0, 0, MILKYWAY_FBO_W, MILKYWAY_FBO_H);
                    GLES20.glDisable(GLES20.GL_BLEND);
                    GLES20.glClearColor(0f, 0f, 0f, 0f);
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                    GLES20.glUseProgram(milkyWayProg);
                    GLES20.glUniform2f(mwuScreen, renderWidth, renderHeight);
                    GLES20.glUniform2f(mwuEarthCenter, earthCx, earthCy);
                    GLES20.glUniform1f(mwuEarthRadius, earthR);
                    GLES20.glUniform1f(mwuDrift, drift);
                    moonBuffer.position(0);
                    GLES20.glEnableVertexAttribArray(mwQuad);
                    GLES20.glVertexAttribPointer(mwQuad, 2, GLES20.GL_FLOAT, false, 2 * 4, moonBuffer);
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                    GLES20.glDisableVertexAttribArray(mwQuad);
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
                    GLES20.glViewport(0, 0,
                            lastViewportW > 0 ? lastViewportW : renderWidth,
                            lastViewportH > 0 ? lastViewportH : renderHeight);
                    GLES20.glEnable(GLES20.GL_BLEND);
                    cachedMwWidth = renderWidth;
                    cachedMwHeight = renderHeight;
                    cachedMwDrift = drift;
                }
                GLES20.glUseProgram(milkyWayBlitProg);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, milkyWayFboTex);
                GLES20.glUniform1i(mwBlitTex, 0);
                moonBuffer.position(0);
                GLES20.glEnableVertexAttribArray(mwBlitQuad);
                GLES20.glVertexAttribPointer(mwBlitQuad, 2, GLES20.GL_FLOAT, false, 2 * 4, moonBuffer);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                GLES20.glDisableVertexAttribArray(mwBlitQuad);
                return;
            }
            GLES20.glUseProgram(milkyWayProg);
            GLES20.glUniform2f(mwuScreen, renderWidth, renderHeight);
            GLES20.glUniform2f(mwuEarthCenter, earthCx, earthCy);
            GLES20.glUniform1f(mwuEarthRadius, earthR);
            GLES20.glUniform1f(mwuDrift, drift);
            moonBuffer.position(0);
            GLES20.glEnableVertexAttribArray(mwQuad);
            GLES20.glVertexAttribPointer(mwQuad, 2, GLES20.GL_FLOAT, false, 2 * 4, moonBuffer);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(mwQuad);
        }

        private void drawDistantGalaxy3D(float earthCx, float earthCy, float earthR, long utcMs) {
            if (galaxy3dProg == 0 || g3Quad < 0) return;
            // 120s smooth extragalactic traversal across upper deep space.
            long cycleMs = 120_000L;
            float phase = (float) ((utcMs % cycleMs) / (double) cycleMs);
            float fadeIn = Math.min(1f, phase / 0.08f);
            float fadeOut = Math.min(1f, (1f - phase) / 0.08f);
            float alpha = 0.90f * Math.min(fadeIn, fadeOut);
            if (alpha <= 0.01f) return;

            float radius = renderHeight * 0.15f;
            float cx = renderWidth * (1.06f - phase * 1.12f);
            float cy = renderHeight * (0.20f + phase * 0.06f);
            float spin = (float) ((utcMs % 240_000L) / 240_000.0 * Math.PI * 2.0);

            GLES20.glUseProgram(galaxy3dProg);
            GLES20.glUniform2f(g3uScreen, renderWidth, renderHeight);
            GLES20.glUniform2f(g3uCenter, cx, cy);
            GLES20.glUniform1f(g3uRadius, radius);
            GLES20.glUniform2f(g3uEarthCenter, earthCx, earthCy);
            GLES20.glUniform1f(g3uEarthRadius, earthR);
            GLES20.glUniform1f(g3uSpin, spin);
            GLES20.glUniform1f(g3uAlpha, alpha);
            moonBuffer.position(0);
            GLES20.glEnableVertexAttribArray(g3Quad);
            GLES20.glVertexAttribPointer(g3Quad, 2, GLES20.GL_FLOAT, false, 2 * 4, moonBuffer);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(g3Quad);
        }

        private void drawMoon(SpaceAstronomy.State astro) {
            if (moonProgram == 0 || moonTexture == 0 || moonState == null || astro == null) return;
            float earthRadius = SpaceSceneGeometry.radius(renderHeight);
            float angle = (float) moonState.orbitalAngle;
            float centerX = SpaceSceneGeometry.centerX(renderWidth) + (float) Math.cos(angle) * earthRadius * 1.60f;
            float centerY = SpaceSceneGeometry.centerY(renderHeight) + (float) Math.sin(angle) * earthRadius * 1.04f;
            float radius = Math.max(22f, earthRadius * 0.18f * astro.lunarApparentScale);
            // Keep Moon clear beneath the top-left pill and above the lower app dock.
            float minY = renderHeight * 0.105f + radius * 1.24f;
            if (centerX - radius * 1.24f < renderWidth * 0.35f && centerY < minY) {
                centerY = minY;
            }
            float maxY = renderHeight * 0.64f - radius * 1.1f;
            if (centerY > maxY) {
                centerY = maxY;
            }
            if (centerX + radius * 1.24f < 0f || centerX - radius * 1.24f > renderWidth
                    || centerY + radius * 1.24f < 0f || centerY - radius * 1.24f > renderHeight) return;

            GLES20.glUseProgram(moonProgram);
            GLES20.glUniform2f(muScreen, renderWidth, renderHeight);
            GLES20.glUniform2f(muCenter, centerX, centerY);
            GLES20.glUniform1f(muRadius, radius);
            GLES20.glUniform3f(muSunCel, astro.moonSunCelX, astro.moonSunCelY, astro.moonSunCelZ);
            GLES20.glUniform4f(muMoonBasis, astro.moonBasisXX, astro.moonBasisXY,
                    astro.moonBasisYX, astro.moonBasisYY);
            GLES20.glUniform2f(muLibration, astro.moonLibrationLonRad, astro.moonLibrationLatRad);
            GLES20.glUniform2f(muEclipseOffset, astro.eclipseOffsetCelX, astro.eclipseOffsetCelY);
            GLES20.glUniform2f(muEclipseRadii, astro.eclipseUmbraRadiusMoon, astro.eclipsePenumbraRadiusMoon);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, moonTexture);
            GLES20.glUniform1i(muTexture, 0);
            moonBuffer.position(0);
            GLES20.glEnableVertexAttribArray(mQuad);
            GLES20.glVertexAttribPointer(mQuad, 2, GLES20.GL_FLOAT, false, 2 * 4, moonBuffer);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(mQuad);
        }

        private void updateStars(float dt, long now) {
            int idx = 0;
            for (int i = 0; i < starCount; i++) {
                advanceAndWrapStar(i, dt);
                float x = starX[i];
                float y = starY[i];

                float twinkle = starTwinkleAmount[i] == 0f ? 1f
                        : SpaceEventMath.starTwinkleMultiplier(starTwinkleAmount[i],
                        now * 0.001f * starTwinkle[i] + starPhase[i]);
                float alpha = starBaseAlpha[i] * twinkle * dustLaneOpacity(x, y);

                starVerts[idx++] = x;
                starVerts[idx++] = y;
                starVerts[idx++] = starSize[i];
                starVerts[idx++] = alpha;
                starVerts[idx++] = starR[i];
                starVerts[idx++] = starG[i];
                starVerts[idx++] = starB[i];
                starVerts[idx++] = starSparkle[i] * (0.72f + 0.28f * twinkle);
            }
            starBuf.clear();
            starBuf.put(starVerts);
            starBuf.position(0);
        }

        private long sampleMeteorWaitMs() {
            return SpaceEventMath.sampleMeteorWaitMs(eventRandom, idleMode);
        }

        private int firstFreeMeteorSlot() {
            for (int i = 0; i < MAX_METEORS; i++) if (!mActive[i]) return i;
            return -1;
        }

        private void spawnSingleMeteor(int slot, long now) {
            mActive[slot] = true;
            boolean leftSide = eventRandom.nextBoolean();
            mStartX[slot] = leftSide ? (renderWidth * 0.08f + eventRandom.nextFloat() * renderWidth * 0.25f)
                    : (renderWidth * 0.65f + eventRandom.nextFloat() * renderWidth * 0.28f);
            mStartY[slot] = renderHeight * 0.08f + eventRandom.nextFloat() * (renderHeight * 0.25f);
            mLen[slot] = 260f + eventRandom.nextFloat() * 180f;
            mAngle[slot] = (float) Math.toRadians(26 + eventRandom.nextInt(18));
            mStartMs[slot] = now;
            mDurMs[slot] = 850 + eventRandom.nextInt(451);
        }

        private void spawnCrossingPair(int first, int second, long now) {
            collisionX = renderWidth * (0.82f + eventRandom.nextFloat() * 0.12f);
            collisionY = renderHeight * (0.12f + eventRandom.nextFloat() * 0.20f);
            float length = 280f + eventRandom.nextFloat() * 140f;
            float angle = (float) Math.toRadians(28 + eventRandom.nextInt(10));
            float progress = 0.55f;
            long duration = 950 + eventRandom.nextInt(401);
            float[] starts = SpaceEventMath.crossingPairStartPositions(collisionX, collisionY,
                    length, angle, progress);
            int[] pairSlots = {first, second};
            for (int pairIndex = 0; pairIndex < pairSlots.length; pairIndex++) {
                int slot = pairSlots[pairIndex];
                mActive[slot] = true;
                mLen[slot] = length;
                mAngle[slot] = slot == first ? angle : -angle;
                mStartX[slot] = starts[pairIndex * 2];
                mStartY[slot] = starts[pairIndex * 2 + 1];
                mStartMs[slot] = now;
                mDurMs[slot] = duration;
            }
            collisionFlashAtMs = now + (long) (duration * progress);
            collisionFlashEndMs = collisionFlashAtMs + 180;
        }

        private int updateMeteors(long now) {
            if (now >= nextMeteorAtMs) {
                nextMeteorAtMs = now + sampleMeteorWaitMs();
                int first = firstFreeMeteorSlot();
                if (first >= 0 && eventRandom.nextFloat() < SpaceEventMath.DOUBLE_METEOR_PROBABILITY) {
                    mActive[first] = true;
                    int second = firstFreeMeteorSlot();
                    if (second >= 0) spawnCrossingPair(first, second, now);
                    else spawnSingleMeteor(first, now);
                } else if (first >= 0) {
                    spawnSingleMeteor(first, now);
                }
            }

            int idx = 0;
            for (int i = 0; i < MAX_METEORS; i++) {
                if (!mActive[i]) continue;
                float p = (float) (now - mStartMs[i]) / mDurMs[i];
                if (p >= 1.0f) {
                    mActive[i] = false;
                    continue;
                }
                float cos = (float) Math.cos(mAngle[i]);
                float sin = (float) Math.sin(mAngle[i]);
                float travel = mLen[i] * 2.3f * p;
                float headX = mStartX[i] + cos * travel;
                float headY = mStartY[i] + sin * travel;
                float tailLen = mLen[i] * (1.0f - p * 0.42f);
                float tailX = headX - cos * tailLen;
                float tailY = headY - sin * tailLen;
                float fade = (1.0f - p) * (float) Math.sin(p * Math.PI);

                meteorVerts[idx++] = tailX;
                meteorVerts[idx++] = tailY;
                meteorVerts[idx++] = 0.0f;
                meteorVerts[idx++] = 0.7f;

                meteorVerts[idx++] = headX;
                meteorVerts[idx++] = headY;
                meteorVerts[idx++] = Math.min(1.0f, fade * 1.15f);
                meteorVerts[idx++] = 1.0f;
            }

            int vertexCount = idx / METEOR_STRIDE_FLOATS;
            if (now >= collisionFlashAtMs && now < collisionFlashEndMs) {
                float fade = Math.min(1f, (collisionFlashEndMs - now) / 90f);
                float radius = 8f + (1f - fade) * 16f;
                float alpha = 0.75f * fade;
                meteorVerts[idx++] = collisionX - radius;
                meteorVerts[idx++] = collisionY;
                meteorVerts[idx++] = alpha;
                meteorVerts[idx++] = 1.5f;
                meteorVerts[idx++] = collisionX + radius;
                meteorVerts[idx++] = collisionY;
                meteorVerts[idx++] = alpha;
                meteorVerts[idx++] = 1.5f;
                meteorVerts[idx++] = collisionX;
                meteorVerts[idx++] = collisionY - radius;
                meteorVerts[idx++] = alpha;
                meteorVerts[idx++] = 1.5f;
                meteorVerts[idx++] = collisionX;
                meteorVerts[idx++] = collisionY + radius;
                meteorVerts[idx++] = alpha;
                meteorVerts[idx++] = 1.5f;
                vertexCount += 4;
            }
            if (vertexCount > 0) {
                meteorBuf.clear();
                meteorBuf.put(meteorVerts, 0, vertexCount * METEOR_STRIDE_FLOATS);
                meteorBuf.position(0);
            }
            return vertexCount;
        }
    }

    private static int loadShader(int type, String src) {
        int shader = GLES20.glCreateShader(type);
        if (shader == 0) return 0;
        GLES20.glShaderSource(shader, src);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            Log.e(TAG, "Shader error: " + GLES20.glGetShaderInfoLog(shader));
            GLES20.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }

    private static int createProgram(String vsSrc, String fsSrc) {
        int vs = loadShader(GLES20.GL_VERTEX_SHADER, vsSrc);
        int fs = loadShader(GLES20.GL_FRAGMENT_SHADER, fsSrc);
        if (vs == 0 || fs == 0) return 0;
        int prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, vs);
        GLES20.glAttachShader(prog, fs);
        GLES20.glLinkProgram(prog);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        return prog;
    }

    private static final String MILKYWAY_BLIT_VS = ""
            + "attribute vec2 aQuad;\n"
            + "varying vec2 vTexUv;\n"
            + "void main() {\n"
            + "  gl_Position = vec4(aQuad, 0.0, 1.0);\n"
            + "  vTexUv = aQuad * 0.5 + 0.5;\n"
            + "}\n";

    private static final String MILKYWAY_BLIT_FS = ""
            + "precision lowp float;\n"
            + "varying vec2 vTexUv;\n"
            + "uniform sampler2D uTex;\n"
            + "void main() {\n"
            + "  gl_FragColor = texture2D(uTex, vTexUv);\n"
            + "}\n";

    private static final String MILKYWAY_VS = ""
            + "attribute vec2 aQuad;\n"
            + "uniform vec2 uScreen;\n"
            + "varying vec2 vPixelPos;\n"
            + "varying vec2 vUv;\n"
            + "void main() {\n"
            + "  gl_Position = vec4(aQuad, 0.0, 1.0);\n"
            + "  vUv = vec2(aQuad.x * 0.5 + 0.5, 0.5 - aQuad.y * 0.5);\n"
            + "  vPixelPos = vUv * uScreen;\n"
            + "}\n";

    private static final String MILKYWAY_FS = ""
            + "precision highp float;\n"
            + "varying vec2 vPixelPos;\n"
            + "varying vec2 vUv;\n"
            + "uniform vec2 uScreen;\n"
            + "uniform vec2 uEarthCenter;\n"
            + "uniform float uEarthRadius;\n"
            + "uniform float uDrift;\n"
            + "float hash21(vec2 p) {\n"
            + "  vec3 p3 = fract(vec3(p.xyx) * 0.1031);\n"
            + "  p3 += dot(p3, p3.yzx + 33.33);\n"
            + "  return fract((p3.x + p3.y) * p3.z);\n"
            + "}\n"
            + "float vnoise(vec2 p) {\n"
            + "  vec2 i = floor(p);\n"
            + "  vec2 f = fract(p);\n"
            + "  f = f * f * (3.0 - 2.0 * f);\n"
            + "  float a = hash21(i);\n"
            + "  float b = hash21(i + vec2(1.0, 0.0));\n"
            + "  float c = hash21(i + vec2(0.0, 1.0));\n"
            + "  float d = hash21(i + vec2(1.0, 1.0));\n"
            + "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n"
            + "}\n"
            + "float fbm(vec2 p) {\n"
            + "  float sum = 0.0;\n"
            + "  sum += 0.55 * vnoise(p);\n"
            + "  sum += 0.30 * vnoise(p * 2.07 + vec2(11.3, 4.7));\n"
            + "  sum += 0.15 * vnoise(p * 4.31 + vec2(27.1, 13.9));\n"
            + "  return sum;\n"
            + "}\n"
            + "void main() {\n"
            + "  vec2 ed = vPixelPos - uEarthCenter;\n"
            + "  float de = length(ed);\n"
            + "  if (de < uEarthRadius - 1.0) discard;\n"
            + "  float earthMask = smoothstep(uEarthRadius, uEarthRadius + 10.0, de);\n"
            + "  float clockX = smoothstep(0.28, 0.36, vUv.x);\n"
            + "  float clockY = smoothstep(0.08, 0.14, vUv.y);\n"
            + "  float clockMask = max(clockX, clockY);\n"
            + "  float bandCenter = uScreen.y * 0.45 + (vPixelPos.x - uScreen.x * 0.5) * 0.22;\n"
            + "  float tBand = (vPixelPos.y - bandCenter) / max(1.0, uScreen.y * 0.27);\n"
            + "  vec2 galCoord = vec2(vUv.x * 4.2 + uDrift, tBand * 1.45);\n"
            + "  float cloudA = fbm(galCoord);\n"
            + "  float cloudB = fbm(galCoord * 1.85 + vec2(5.2, -2.4));\n"
            + "  float wideGlow = exp(-tBand * tBand * 1.05) * (0.45 + 0.55 * cloudA);\n"
            + "  float coreBulge = exp(-tBand * tBand * 2.5) * smoothstep(0.06, 0.96, vUv.x) * (0.45 + 0.55 * cloudB);\n"
            + "  float riftOffset = (cloudB - 0.5) * 0.54;\n"
            + "  float greatRift = 1.0 - 0.68 * exp(-pow((tBand + riftOffset) * 2.8, 2.0));\n"
            + "  vec3 outerTint = vec3(0.085, 0.165, 0.35);\n"
            + "  vec3 coreTint = vec3(0.28, 0.21, 0.31);\n"
            + "  float intensity = clamp((wideGlow * 0.16 + coreBulge * 0.14) * greatRift * earthMask * clockMask, 0.0, 0.26);\n"
            + "  vec3 col = mix(outerTint, coreTint, clamp(coreBulge * 1.6, 0.0, 1.0));\n"
            + "  float dither = (hash21(gl_FragCoord.xy) - 0.5) * (1.0 / 255.0);\n"
            + "  float a = clamp(intensity + dither, 0.0, 1.0);\n"
            + "  gl_FragColor = vec4(col * a, a);\n"
            + "}\n";

    private static final String STAR_VS = ""
            + "attribute vec2 aPos;\n"
            + "attribute float aSize;\n"
            + "attribute float aAlpha;\n"
            + "attribute vec3 aColor;\n"
            + "attribute float aSparkle;\n"
            + "uniform vec2 uScreen;\n"
            + "uniform float uPointScale;\n"
            + "varying float vAlpha;\n"
            + "varying vec3 vColor;\n"
            + "varying vec2 vPixelPos;\n"
            + "varying vec2 vUv;\n"
            + "varying float vSparkle;\n"
            + "void main() {\n"
            + "  vec2 uv = aPos / uScreen;\n"
            + "  vec2 ndc = vec2(uv.x * 2.0 - 1.0, 1.0 - uv.y * 2.0);\n"
            + "  gl_Position = vec4(ndc, 0.0, 1.0);\n"
            + "  gl_PointSize = aSize * uPointScale;\n"
            + "  vAlpha = aAlpha;\n"
            + "  vColor = aColor;\n"
            + "  vPixelPos = aPos;\n"
            + "  vUv = uv;\n"
            + "  vSparkle = aSparkle;\n"
            + "}\n";

    private static final String STAR_FS = ""
            + "precision mediump float;\n"
            + "varying float vAlpha;\n"
            + "varying vec3 vColor;\n"
            + "varying vec2 vPixelPos;\n"
            + "varying vec2 vUv;\n"
            + "varying float vSparkle;\n"
            + "uniform vec2 uEarthCenter;\n"
            + "uniform float uEarthRadius;\n"
            + "uniform float uOccludeEarth;\n"
            + "void main() {\n"
            + "  float limbMask = 1.0;\n"
            + "  if (uOccludeEarth > 0.5) {\n"
            + "    vec2 ed = vPixelPos - uEarthCenter;\n"
            + "    float de2 = dot(ed, ed);\n"
            + "    if (de2 < uEarthRadius * uEarthRadius) discard;\n"
            + "    float outerR = uEarthRadius + 7.0;\n"
            + "    if (de2 < outerR * outerR) {\n"
            + "      limbMask = smoothstep(uEarthRadius, outerR, sqrt(de2));\n"
            + "    }\n"
            + "  }\n"
            + "  float clockX = smoothstep(0.305, 0.345, vUv.x);\n"
            + "  float clockY = smoothstep(0.088, 0.118, vUv.y);\n"
            + "  float clockMask = max(clockX, clockY);\n"
            + "  vec2 pc = gl_PointCoord - vec2(0.5);\n"
            + "  float d2 = dot(pc, pc) * 4.0;\n"
            + "  if (d2 > 1.0) discard;\n"
            + "  float core = exp(-d2 * 5.6) + 0.24 * exp(-d2 * 1.8);\n"
            + "  float spikes = 0.0;\n"
            + "  if (vSparkle > 0.01) {\n"
            + "    float sx = exp(-abs(pc.x) * 24.0) * exp(-abs(pc.y) * 5.2);\n"
            + "    float sy = exp(-abs(pc.y) * 24.0) * exp(-abs(pc.x) * 5.2);\n"
            + "    spikes = (sx + sy) * vSparkle * 0.55;\n"
            + "  }\n"
            + "  float psf = (core + spikes) * (1.0 - smoothstep(0.70, 1.0, d2));\n"
            + "  float a = clamp(vAlpha * psf * limbMask * clockMask, 0.0, 1.0);\n"
            + "  gl_FragColor = vec4(vColor * a, a);\n"
            + "}\n";

    private static final String MOON_VS = ""
            + "attribute vec2 aQuad;\n"
            + "uniform vec2 uScreen;\n"
            + "uniform vec2 uCenter;\n"
            + "uniform float uRadius;\n"
            + "varying vec2 vLocal;\n"
            + "void main() {\n"
            + "  vLocal = aQuad * 1.22;\n"
            + "  vec2 pixel = uCenter + vLocal * uRadius;\n"
            + "  vec2 ndc = vec2((pixel.x / uScreen.x) * 2.0 - 1.0, 1.0 - (pixel.y / uScreen.y) * 2.0);\n"
            + "  gl_Position = vec4(ndc, 0.0, 1.0);\n"
            + "}\n";

    private static final String MOON_FS = ""
            + "precision highp float;\n"
            + "varying vec2 vLocal;\n"
            + "uniform float uRadius;\n"
            + "uniform sampler2D uMoonMap;\n"
            + "uniform vec3 uMoonSunCel;\n"
            + "uniform vec4 uMoonBasis;\n"
            + "uniform vec2 uLibration;\n"
            + "uniform vec2 uEclipseOffset;\n"
            + "uniform vec2 uEclipseRadii;\n"
            + "void main() {\n"
            + "  float r2 = dot(vLocal, vLocal);\n"
            + "  if (r2 > 1.4884) discard;\n"
            + "  float r = sqrt(r2);\n"
            + "  float screenUp = -vLocal.y;\n"
            + "  vec2 celXY = vec2(vLocal.x * uMoonBasis.x + screenUp * uMoonBasis.y,\n"
            + "                    vLocal.x * uMoonBasis.z + screenUp * uMoonBasis.w);\n"
            + "  float halo = (1.0 - smoothstep(1.0, 1.22, r)) * 0.14;\n"
            + "  vec3 haloColor = vec3(0.42, 0.56, 0.78) * halo;\n"
            + "  float rimPx = 1.6 / max(uRadius, 1.0);\n"
            + "  float discAlpha = 1.0 - smoothstep(1.0 - rimPx, 1.0 + rimPx, r);\n"
            + "  if (r >= 1.0 + rimPx) {\n"
            + "    gl_FragColor = vec4(haloColor, halo);\n"
            + "    return;\n"
            + "  }\n"
            + "  float z = sqrt(max(0.0, 1.0 - min(1.0, r2)));\n"
            + "  vec3 celNormal = normalize(vec3(celXY.x, celXY.y, z));\n"
            + "  float cl = cos(uLibration.x); float sl = sin(uLibration.x);\n"
            + "  float cb = cos(uLibration.y); float sb = sin(uLibration.y);\n"
            + "  vec3 nLon = vec3(celNormal.x * cl + celNormal.z * sl, celNormal.y, -celNormal.x * sl + celNormal.z * cl);\n"
            + "  vec3 texVec = normalize(vec3(nLon.x, nLon.y * cb - nLon.z * sb, nLon.y * sb + nLon.z * cb));\n"
            + "  float longitude = atan(texVec.x, texVec.z);\n"
            + "  float latitude = asin(clamp(texVec.y, -1.0, 1.0));\n"
            + "  vec2 uv = vec2(longitude / 6.28318530718 + 0.5, 0.5 - latitude / 3.14159265359);\n"
            + "  vec3 rawAlbedo = texture2D(uMoonMap, uv).rgb;\n"
            + "  float hC = dot(rawAlbedo, vec3(0.30, 0.59, 0.11));\n"
            + "  float hR = dot(texture2D(uMoonMap, vec2(uv.x + 0.00055, uv.y)).rgb, vec3(0.30, 0.59, 0.11));\n"
            + "  float hU = dot(texture2D(uMoonMap, vec2(uv.x, clamp(uv.y - 0.0011, 0.0, 1.0))).rgb, vec3(0.30, 0.59, 0.11));\n"
            + "  vec3 upAxis = abs(celNormal.y) < 0.99 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);\n"
            + "  vec3 tanE = normalize(cross(upAxis, celNormal));\n"
            + "  vec3 bitN = cross(celNormal, tanE);\n"
            + "  vec3 reliefN = normalize(celNormal + (tanE * (hC - hR) + bitN * (hC - hU)) * 0.95);\n"
            + "  vec3 albedo = pow(max(rawAlbedo, vec3(0.004)), vec3(0.92));\n"
            + "  float direct = max(dot(reliefN, uMoonSunCel), 0.0);\n"
            + "  float geomDirect = max(dot(celNormal, uMoonSunCel), 0.0);\n"
            + "  // Lunar regolith Lommel-Seeliger backscatter.\n"
            + "  float lommel = direct / max(direct + z * 0.58, 0.08);\n"
            + "  float sunLit = mix(direct, lommel, 0.60) * smoothstep(0.0, 0.07, geomDirect);\n"
            + "  float fullness = 0.5 + 0.5 * uMoonSunCel.z;\n"
            + "  float earthshineAmt = mix(0.15, 0.055, fullness) * (0.76 + 0.24 * z);\n"
            + "  vec3 sunTint = vec3(1.0, 0.98, 0.945);\n"
            + "  vec3 earthTint = vec3(0.68, 0.82, 1.0);\n"
            + "  vec3 directLight = sunTint * (sunLit * 1.16);\n"
            + "  if (uEclipseRadii.y > 0.0) {\n"
            + "    float shadowDist = length(celXY - uEclipseOffset);\n"
            + "    float penumbraFade = smoothstep(uEclipseRadii.x, uEclipseRadii.y, shadowDist);\n"
            + "    float umbraInner = smoothstep(uEclipseRadii.x - 0.14, uEclipseRadii.x + 0.12, shadowDist);\n"
            + "    float umbraMask = 1.0 - umbraInner;\n"
            + "    vec3 copperUmbra = vec3(0.84, 0.21, 0.06) * (0.14 + 0.12 * smoothstep(0.0, uEclipseRadii.x, shadowDist)) * sunLit;\n"
            + "    directLight = directLight * mix(0.28, 1.0, penumbraFade) * umbraInner + copperUmbra * umbraMask;\n"
            + "  }\n"
            + "  vec3 color = clamp(albedo * (directLight + earthTint * earthshineAmt), 0.0, 1.0);\n"
            + "  vec3 outRgb = mix(haloColor, color, discAlpha);\n"
            + "  gl_FragColor = vec4(outRgb, max(discAlpha, halo));\n"
            + "}\n";

    private static final String GALAXY_3D_VS = ""
            + "attribute vec2 aQuad;\n"
            + "uniform vec2 uScreen;\n"
            + "uniform vec2 uCenter;\n"
            + "uniform float uRadius;\n"
            + "varying vec2 vLocal;\n"
            + "varying vec2 vPixelPos;\n"
            + "varying vec2 vUv;\n"
            + "void main() {\n"
            + "  vLocal = aQuad;\n"
            + "  vec2 pixel = uCenter + aQuad * uRadius;\n"
            + "  vec2 uv = pixel / uScreen;\n"
            + "  vec2 ndc = vec2(uv.x * 2.0 - 1.0, 1.0 - uv.y * 2.0);\n"
            + "  gl_Position = vec4(ndc, 0.0, 1.0);\n"
            + "  vPixelPos = pixel;\n"
            + "  vUv = uv;\n"
            + "}\n";

    private static final String GALAXY_3D_FS = ""
            + "precision mediump float;\n"
            + "varying vec2 vLocal;\n"
            + "varying vec2 vPixelPos;\n"
            + "varying vec2 vUv;\n"
            + "uniform vec2 uEarthCenter;\n"
            + "uniform float uEarthRadius;\n"
            + "uniform float uSpin;\n"
            + "uniform float uAlpha;\n"
            + "void main() {\n"
            + "  vec2 ed = vPixelPos - uEarthCenter;\n"
            + "  float de = length(ed);\n"
            + "  if (de < uEarthRadius - 1.0) discard;\n"
            + "  float earthMask = smoothstep(uEarthRadius, uEarthRadius + 10.0, de);\n"
            + "  float clockX = smoothstep(0.28, 0.36, vUv.x);\n"
            + "  float clockY = smoothstep(0.08, 0.14, vUv.y);\n"
            + "  float clockMask = max(clockX, clockY);\n"
            + "  // Rotate position angle (-26 deg) & compress tilted 3D disc (inclination ~58 deg)\n"
            + "  float pa = -0.45;\n"
            + "  float cpa = cos(pa); float spa = sin(pa);\n"
            + "  vec2 rot = vec2(vLocal.x * cpa - vLocal.y * spa, vLocal.x * spa + vLocal.y * cpa);\n"
            + "  vec2 disc = vec2(rot.x, rot.y * 2.15);\n"
            + "  float r = length(disc);\n"
            + "  if (r > 1.0) discard;\n"
            + "  float radialFade = 1.0 - smoothstep(0.32, 0.98, r);\n"
            + "  float angle = atan(disc.y, disc.x) + uSpin;\n"
            + "  float spiralPhase = angle + 3.4 * log(r + 0.09);\n"
            + "  float mainArms = 0.5 + 0.5 * cos(2.0 * spiralPhase);\n"
            + "  float fineSpurs = 0.5 + 0.5 * cos(4.0 * spiralPhase + 0.8);\n"
            + "  float arms = pow(mainArms, 1.55) * 0.72 + fineSpurs * 0.28;\n"
            + "  float dustLane = 1.0 - 0.52 * pow(0.5 + 0.5 * cos(2.0 * spiralPhase - 0.55), 3.0) * smoothstep(0.08, 0.55, r);\n"
            + "  float bulge = exp(-length(rot * vec2(1.1, 1.45)) * 7.2);\n"
            + "  float nucleus = exp(-r * 21.0);\n"
            + "  float diskGlow = exp(-r * 3.1) * (0.28 + 0.85 * arms) * dustLane;\n"
            + "  vec3 armColor = vec3(0.58, 0.78, 1.00);\n"
            + "  vec3 coreColor = vec3(1.00, 0.90, 0.74);\n"
            + "  vec3 col = armColor * diskGlow + coreColor * (bulge * 0.85 + nucleus * 0.95);\n"
            + "  float a = clamp((diskGlow * 0.58 + bulge * 0.75 + nucleus * 0.90) * radialFade * earthMask * clockMask * uAlpha, 0.0, 0.92);\n"
            + "  gl_FragColor = vec4(col * a, a);\n"
            + "}\n";

    private static final String LINE_VS = ""
            + "attribute vec2 aPos;\n"
            + "attribute float aAlpha;\n"
            + "attribute float aLum;\n"
            + "uniform vec2 uScreen;\n"
            + "uniform vec2 uEarthCenter;\n"
            + "uniform float uEarthRadius;\n"
            + "varying float vAlpha;\n"
            + "varying vec2 vPixelPos;\n"
            + "varying vec2 vUv;\n"
            + "void main() {\n"
            + "  vec2 uv = aPos / uScreen;\n"
            + "  vec2 ndc = vec2(uv.x * 2.0 - 1.0, 1.0 - uv.y * 2.0);\n"
            + "  gl_Position = vec4(ndc, 0.0, 1.0);\n"
            + "  vAlpha = aAlpha * aLum;\n"
            + "  vPixelPos = aPos;\n"
            + "  vUv = uv;\n"
            + "}\n";

    private static final String LINE_FS = ""
            + "precision mediump float;\n"
            + "varying float vAlpha;\n"
            + "varying vec2 vPixelPos;\n"
            + "varying vec2 vUv;\n"
            + "uniform vec2 uEarthCenter;\n"
            + "uniform float uEarthRadius;\n"
            + "void main() {\n"
            + "  vec2 ed = vPixelPos - uEarthCenter;\n"
            + "  float de2 = dot(ed, ed);\n"
            + "  if (de2 < uEarthRadius * uEarthRadius) discard;\n"
            + "  float limbMask = 1.0;\n"
            + "  float outerR = uEarthRadius + 7.0;\n"
            + "  if (de2 < outerR * outerR) limbMask = smoothstep(uEarthRadius, outerR, sqrt(de2));\n"
            + "  float clockX = smoothstep(0.320, 0.365, vUv.x);\n"
            + "  float clockY = smoothstep(0.092, 0.125, vUv.y);\n"
            + "  float a = clamp(vAlpha * limbMask * max(clockX, clockY), 0.0, 1.0);\n"
            + "  gl_FragColor = vec4(vec3(0.84, 0.93, 1.0) * a, a);\n"
            + "}\n";
}
