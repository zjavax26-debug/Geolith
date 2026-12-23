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
 * NeoLith window background.
 *
 * The frame uses the original 23x1 barrita.png asset. Its alpha gradient is
 * stretched along each edge, and the same bitmap is rotated for the vertical
 * sides. The drawable keeps the panel fill and subtle grid independent from
 * the frame, including transparent preview windows.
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
    private final Bitmap horizontalBarrita;
    private final Bitmap verticalBarrita;

    NeoLithWindowDrawable(float density, int fillColor, boolean grid,
                          Bitmap horizontalBarrita, Bitmap verticalBarrita) {
        if (horizontalBarrita == null || horizontalBarrita.isRecycled()
                || verticalBarrita == null || verticalBarrita.isRecycled()) {
            throw new IllegalArgumentException("NeoLith barrita bitmaps must be valid.");
        }
        this.fillColor = fillColor;
        this.grid = grid && Color.alpha(fillColor) > 0;
        this.horizontalBarrita = horizontalBarrita;
        this.verticalBarrita = verticalBarrita;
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

        // Stretch the complete 23-pixel strip along horizontal edges.
        edgeBounds.set(left, top, right, top + borderPx);
        canvas.drawBitmap(horizontalBarrita, null, edgeBounds, borderPaint);
        edgeBounds.set(left, bottom - borderPx, right, bottom);
        canvas.drawBitmap(horizontalBarrita, null, edgeBounds, borderPaint);

        // Draw vertical strips last. Their overlap closes all four corners.
        edgeBounds.set(left, top, left + borderPx, bottom);
        canvas.drawBitmap(verticalBarrita, null, edgeBounds, borderPaint);
        edgeBounds.set(right - borderPx, top, right, bottom);
        canvas.drawBitmap(verticalBarrita, null, edgeBounds, borderPaint);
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
