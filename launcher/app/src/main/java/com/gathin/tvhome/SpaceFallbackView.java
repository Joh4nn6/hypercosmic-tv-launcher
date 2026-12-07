package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.Random;

/** Static, low-cost star field used only when the device cannot create the animated EGL surface. */
public final class SpaceFallbackView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int starCount;
    private final float[] points;

    public SpaceFallbackView(Context context) { super(context); starCount = profile(context); points = new float[starCount * 4]; initialize(); }
    public SpaceFallbackView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        starCount = profile(context);
        points = new float[starCount * 4];
        initialize();
    }

    private static int profile(Context context) {
        android.app.ActivityManager manager = (android.app.ActivityManager)
                context.getSystemService(Context.ACTIVITY_SERVICE);
        android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
        return SpaceRenderQuality.forDisplay(dm.widthPixels, dm.heightPixels,
                manager != null && manager.isLowRamDevice()).stars;
    }

    private void initialize() {
        setLayerType(View.LAYER_TYPE_NONE, null);
        Random random = new Random(0x5A17L);
        for (int i = 0; i < points.length; i += 4) {
            points[i] = random.nextFloat();
            points[i + 1] = random.nextFloat();
            points[i + 2] = 0.6f + random.nextFloat() * 1.2f;
            points[i + 3] = random.nextFloat() < 0.14f ? 1f : 0f;
        }
        paint.setColor(0x99CDEBFF);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        float cx = SpaceSceneGeometry.centerX((int) width);
        float cy = SpaceSceneGeometry.centerY((int) height);
        float radius = SpaceSceneGeometry.radius((int) height);
        for (int i = 0; i < points.length; i += 4) {
            float x = points[i] * width;
            float y = points[i + 1] * height;
            if (points[i + 3] < 0.5f && Math.hypot(x - cx, y - cy) < radius) continue;
            canvas.drawCircle(x, y, points[i + 2], paint);
        }
    }
}
