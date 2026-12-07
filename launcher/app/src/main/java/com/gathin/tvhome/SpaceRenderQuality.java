package com.gathin.tvhome;

/** Conservative render budgets for Android TV; never requests a buffer larger than 1080p. */
final class SpaceRenderQuality {
    static final class Profile {
        final int width;
        final int height;
        final int stars;
        final long frameBudgetMs;

        Profile(int width, int height, int stars, long frameBudgetMs) {
            this.width = width;
            this.height = height;
            this.stars = stars;
            this.frameBudgetMs = frameBudgetMs;
        }
    }

    private SpaceRenderQuality() {}

    static Profile forDisplay(int displayWidth, int displayHeight, boolean lowRam) {
        int safeWidth = Math.max(960, displayWidth);
        int width = Math.min(1920, safeWidth);
        float aspect = displayHeight > 0 ? (float) Math.max(1, displayWidth) / displayHeight : 16f / 9f;
        int height = Math.max(540, Math.round(width / Math.max(1.3f, Math.min(2.0f, aspect))));
        // Real Earth-orbit wide-field FOV (~1600-1850 stars visible outside Earth's disc down to mag ~6.5)
        int stars = lowRam ? 1600 : 1850;
        long budgetMs = lowRam ? 33L : 16L;
        return new Profile(width, height, stars, budgetMs);
    }

    /**
     * Adaptive VSync divisor for Mali-G52 / TextureView composition:
     * - Active shooting stars / collision flash: 1 VSync (native 60 Hz) for smooth streak travel.
     * - Screensaver idle: 3 VSyncs (~20 Hz) to ease GPU/thermal load.
     * - Steady sub-pixel starfield drift: 2 VSyncs (~30 Hz), cutting HWUI TextureView compositing in half.
     */
    static int vsyncDivisor(boolean lowRam, boolean idleMode, boolean activeMeteor) {
        if (activeMeteor) return 1;
        if (idleMode) return 3;
        return 2;
    }
}
