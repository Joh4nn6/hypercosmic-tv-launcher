package com.gathin.tvhome;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EarthWallpaperRequestTest {

    @Test
    public void doesNotQueueTheSameHourTwiceWhileItIsDecodingOrFading() {
        assertFalse(Earth24HourWallpaper.shouldRequestHour(12, 12, 11, true, false));
    }

    @Test
    public void doesNotReloadAnAlreadyDisplayedHour() {
        assertFalse(Earth24HourWallpaper.shouldRequestHour(12, -1, 12, true, false));
    }

    @Test
    public void requestsTheNewHourWhenTheClockChanges() {
        assertTrue(Earth24HourWallpaper.shouldRequestHour(13, -1, 12, true, false));
    }

    @Test
    public void retriesWhenNoBitmapIsAvailable() {
        assertTrue(Earth24HourWallpaper.shouldRequestHour(12, -1, 12, false, false));
    }

    @Test
    public void forcedStartupRefreshStillLoadsTheCurrentHour() {
        assertTrue(Earth24HourWallpaper.shouldRequestHour(12, -1, 12, true, true));
    }
}
