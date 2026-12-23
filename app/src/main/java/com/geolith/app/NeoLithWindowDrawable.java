package com.geolith.app;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * NeoLith window background built from the original 23x1 barrita.png strip.
 *
 * The long 23-pixel axis is always perpendicular to each window edge and
 * points toward the window interior. The one-pixel axis is stretched along
 * the length of that edge. Four pre-oriented variants preserve that rule on
 * every side, including the two opposite edges.
 */
final class NeoLithWindowDrawable extends Drawable {
    /** Frame is intentionally slightly wider than the title label band. */
    static final int BORDER_DP = 18;
    /** The title sits centred over the top frame, not underneath it. */
    static final int TITLE_BAR_DP = 16;

    private static final int GRID_DP = 4;
    private static final int GRID_COLOR = 0x203a5cff;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final RectF edgeBounds = new RectF();
    private final float borderPx;
    private final int fillColor;
    private final boolean grid;

    private final Bitmap topBarrita;
    private final Bitmap bottomBarrita;
    private final Bitmap leftBarrita;
    private final Bitmap rightBarrita;

    NeoLithWindowDrawable(float density, int fillColor, boolean grid,
                          Bitmap topBarrita, Bitmap bottomBarrita,
                          Bitmap leftBarrita, Bitmap rightBarrita) {
        if (isInvalid(topBarrita) || isInvalid(bottomBarrita)
                || isInvalid(leftBarrita) || isInvalid(rightBarrita)) {
            throw new IllegalArgumentException("All four NeoLith barrita orientations must be valid.");
        }
        this.fillColor = fillColor;
        this.grid = grid && Color.alpha(fillColor) > 0;
        this.topBarrita = topBarrita;
        this.bottomBarrita = bottomBarrita;
        this.leftBarrita = leftBarrita;
        this.rightBarrita = rightBarrita;
        borderPx = Math.max(2f, Math.round(BORDER_DP * density));

        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(fillColor);

        if (this.grid) {
            int cell = Math.max(3, Math.round(GRID_DP * density));
            Bitmap tile = Bitmap.createBitmap(cell, cell, Bitmap.Config.ARGB_8888);
            for (int i = 0; i < cell; i++) {
                tile.setPixel(i, 0, GRID_COLOR);
                tile.setPixel(0, i, GRID_COLOR);
            }
            gridPaint.setShader(new BitmapShader(tile,
                    Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        }
        borderPaint.setFilterBitmap(true);
        borderPaint.setDither(true);
    }

    private static boolean isInvalid(Bitmap bitmap) {
        return bitmap == null || bitmap.isRecycled();
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;

        float left = bounds.left;
        float top = bounds.top;
        float right = bounds.right;
        float bottom = bounds.bottom;

        if (Color.alpha(fillColor) > 0) {
            canvas.drawRect(bounds, fillPaint);
        }
        if (grid) {
            canvas.drawRect(bounds, gridPaint);
        }

        // Every image is mapped with its 23px axis across the frame thickness.
        // The 1px axis stretches down the edge; adjacent strips overlap at corners.
        edgeBounds.set(left, top, right, top + borderPx);
        canvas.drawBitmap(topBarrita, null, edgeBounds, borderPaint);

        edgeBounds.set(left, bottom - borderPx, right, bottom);
        canvas.drawBitmap(bottomBarrita, null, edgeBounds, borderPaint);

        edgeBounds.set(left, top, left + borderPx, bottom);
        canvas.drawBitmap(leftBarrita, null, edgeBounds, borderPaint);

        edgeBounds.set(right - borderPx, top, right, bottom);
        canvas.drawBitmap(rightBarrita, null, edgeBounds, borderPaint);
    }

    @Override
    public void setAlpha(int alpha) {
        fillPaint.setAlpha(alpha);
        gridPaint.setAlpha(alpha);
        borderPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        gridPaint.setColorFilter(colorFilter);
        borderPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
