package com.gathin.tvhome;

/** Shared earth framing for the image layers and the particle occlusion mask. */
final class SpaceSceneGeometry {
    static final float EARTH_SCALE = 0.89f;
    private static final float EARTH_CENTER_X_FRACTION = 0.503f;
    private static final float EARTH_CENTER_Y_FRACTION = 0.5f;
    private static final float EARTH_RADIUS_HEIGHT_FRACTION = 0.467f;

    private SpaceSceneGeometry() { }

    static float centerX(int width) { return width * EARTH_CENTER_X_FRACTION; }
    static float centerY(int height) { return height * EARTH_CENTER_Y_FRACTION; }
    static float radius(int height) { return height * EARTH_RADIUS_HEIGHT_FRACTION * EARTH_SCALE; }
}
