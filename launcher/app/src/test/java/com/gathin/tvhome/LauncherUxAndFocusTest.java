package com.gathin.tvhome;

import android.view.KeyEvent;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure JVM tests validating:
 * 1) App Library rapid DPAD_RIGHT/DPAD_LEFT hold simulation (never escapes to header Settings pills).
 * 2) Wide Asian-flagship rectangular Dock geometry (width > height, compact without clutter).
 * 3) Diagonal shimmer duration compensation for 0.5x system animator scale.
 * 4) Color remote shortcut mapping (Android KeyCodes + F1..F4 + Linux evdev 398..401).
 */
public class LauncherUxAndFocusTest {

    @Test
    public void libraryHorizontalTargetClampsToCatalogBounds() {
        final int appCount = 29;
        int focusedPos = 0;

        // Exercise the pure target calculation. RecyclerView attachment/focus recovery needs a device test.
        for (int step = 0; step < 35; step++) {
            int target = AppLibraryDialog.resolveHorizontalFocusTarget(focusedPos, appCount, true);
            if (target >= 0) {
                focusedPos = target;
                assertTrue("Focus target must stay inside the catalog",
                        focusedPos >= 0 && focusedPos < appCount);
            } else {
                assertEquals(appCount - 1, focusedPos);
            }
        }
        assertEquals(appCount - 1, focusedPos);

        // Now hold DPAD_LEFT all the way back past 0 and verify clamping at index 0.
        for (int step = 0; step < 35; step++) {
            int target = AppLibraryDialog.resolveHorizontalFocusTarget(focusedPos, appCount, false);
            if (target >= 0) {
                focusedPos = target;
            }
        }
        assertEquals(0, focusedPos);
    }

    @Test
    public void dockCardsAreWideRectanglesIconFirstProportion() {
        int[] fourApps = AppAdapter.dockCardSizeDp(4, 960);
        assertEquals(104, fourApps[0]);
        assertEquals(56, fourApps[1]);
        assertTrue("Dock card must be clearly wider than tall (landscape Asian TV rectangle)",
                fourApps[0] >= fourApps[1] * 1.75f);

        int[] sevenApps = AppAdapter.dockCardSizeDp(7, 960);
        assertEquals(58, sevenApps[1]);
        assertTrue(sevenApps[0] > sevenApps[1] * 1.5f);
    }

    @Test
    public void focusedAppBreathesWithinASmallSlowScaleRange() {
        assertEquals(1.060f, AppIconHelper.focusBreathScale(1.06f, 0f), 0.001f);
        assertEquals(1.069f, AppIconHelper.focusBreathScale(1.06f, 0.5f), 0.001f);
        assertEquals(1.078f, AppIconHelper.focusBreathScale(1.06f, 1f), 0.001f);
    }

    @Test
    public void appCardsUseCompactRadiusForRectangularSilhouette() {
        assertEquals(4f, AppAdapter.CARD_CORNER_RADIUS_DP, 0.001f);
        assertEquals(0.5f, AppAdapter.FOCUS_LED_WIDTH_DP, 0.001f);
        assertEquals(0.32f, AppIconHelper.focusLedAlpha(0f), 0.001f);
        assertEquals(0.63f, AppIconHelper.focusLedAlpha(0.5f), 0.001f);
        assertEquals(0.94f, AppIconHelper.focusLedAlpha(1f), 0.001f);
        assertTrue(AppAdapter.cornerRadius(116 * 3, 3f) < 9f);
    }

    @Test
    public void diagonalShimmerCompensatesHalfSystemAnimatorScale() {
        assertEquals(540L, AppIconHelper.compensateShimmerDurationMs(1.0f));
        assertEquals(1080L, AppIconHelper.compensateShimmerDurationMs(0.5f));
        assertTrue(AppIconHelper.compensateShimmerDurationMs(0.0f) <= 4400L);
    }

    @Test
    public void returningToHomeResetsFocusedCardToStableFocusGeometry() {
        float[] focused = AppAdapter.cardFocusVisualValues(true, 2f);
        assertEquals(1.06f, focused[0], 0.001f);
        assertEquals(-6f, focused[1], 0.001f);
        assertEquals(16f, focused[2], 0.001f);
        assertEquals(1f, focused[3], 0.001f);

        float[] resting = AppAdapter.cardFocusVisualValues(false, 2f);
        assertEquals(1f, resting[0], 0.001f);
        assertEquals(0f, resting[1], 0.001f);
        assertEquals(0f, resting[2], 0.001f);
        assertEquals(0.94f, resting[3], 0.001f);
    }

    @Test
    public void disneyWordmarkGetsASlightlyLargerIconWithoutChangingTheCard() {
        assertEquals(1.06f, AppIconHelper.iconScaleForPackage("com.disney.disneyplus"), 0.001f);
        assertEquals(1f, AppIconHelper.iconScaleForPackage("org.jellyfin.androidtv"), 0.001f);
    }

    @Test
    public void universalAppPresetsAndUnknownHueFallbackWorkCleanly() {
        String[] globalApps = {
                "com.google.android.youtube.tv",
                "com.netflix.ninja",
                "com.disney.disneyplus",
                "com.wbd.stream",
                "com.android.mgstv",
                "com.plexapp.android",
                "org.xbmc.kodi",
                "org.jellyfin.androidtv",
                "tv.twitch.android.app",
                "com.spotify.tv.android",
                "com.stremio.one",
                "ar.tvplayer.tv",
                "com.example.unknown.regionaltv"
        };
        for (String pkg : globalApps) {
            AppAdapter.BrandStyle style = AppIconHelper.peekStyle(pkg);
            assertTrue("Missing translucent metallic style for " + pkg, style != null);
            int topAlpha = (style.bgTop >>> 24) & 0xFF;
            int strokeFocusAlpha = (style.strokeFocus >>> 24) & 0xFF;
            assertTrue("Top fill should stay translucent (" + topAlpha + ") for " + pkg,
                    topAlpha >= 90 && topAlpha <= 165);
            assertEquals("Focus rim should stay crisp opaque for " + pkg, 255, strokeFocusAlpha);
        }
    }

    @Test
    public void weatherCodesCoverDrizzleSnowShowersAndThunderstorms() {
        assertEquals("clear", WeatherCode.conditionKey(0));
        assertEquals("freezing_drizzle", WeatherCode.conditionKey(56));
        assertEquals("rain", WeatherCode.conditionKey(63));
        assertEquals("snow_showers", WeatherCode.conditionKey(86));
        assertEquals("thunderstorm", WeatherCode.conditionKey(99));
        assertEquals("unknown", WeatherCode.conditionKey(100));
    }

    @Test
    public void selectedWeatherCityHasAnUnambiguousDisplayLabel() {
        WeatherLocation.City city = new WeatherLocation.City("Puerto Montt", "Chile",
                "America/Santiago", -41.4693, -72.9424);
        assertEquals("Puerto Montt, Chile", city.label());
        assertEquals("Somewhere", new WeatherLocation.City("Somewhere", "", "auto", 0, 0).label());
    }

    @Test
    public void colorButtonsResolveStandardFunctionAndLinuxScancodes() {
        assertEquals("red", GlassContextMenu.colorSlotForCodes(KeyEvent.KEYCODE_PROG_RED, 0));
        assertEquals("green", GlassContextMenu.colorSlotForCodes(KeyEvent.KEYCODE_PROG_GREEN, 0));
        assertEquals("yellow", GlassContextMenu.colorSlotForCodes(KeyEvent.KEYCODE_PROG_YELLOW, 0));
        assertEquals("blue", GlassContextMenu.colorSlotForCodes(KeyEvent.KEYCODE_PROG_BLUE, 0));

        assertEquals("red", GlassContextMenu.colorSlotForCodes(KeyEvent.KEYCODE_F1, 0));
        assertEquals("green", GlassContextMenu.colorSlotForCodes(KeyEvent.KEYCODE_F2, 0));
        assertEquals("yellow", GlassContextMenu.colorSlotForCodes(KeyEvent.KEYCODE_F3, 0));
        assertEquals("blue", GlassContextMenu.colorSlotForCodes(KeyEvent.KEYCODE_F4, 0));

        assertEquals("red", GlassContextMenu.colorSlotForCodes(0, 398));
        assertEquals("green", GlassContextMenu.colorSlotForCodes(0, 399));
        assertEquals("yellow", GlassContextMenu.colorSlotForCodes(0, 400));
        assertEquals("blue", GlassContextMenu.colorSlotForCodes(0, 401));

        assertNull(GlassContextMenu.colorSlotForCodes(KeyEvent.KEYCODE_DPAD_RIGHT, 106));
    }
}
