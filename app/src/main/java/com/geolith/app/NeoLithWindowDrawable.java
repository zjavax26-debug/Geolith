package com.geolith.app;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Background of a NeoLith window as the NeoRAGEx PC interface draws it: a dark
 * navy panel with a very faint dotted grid and a flat, square, bright blue
 * frame. The frame is a stroke centred {@value #BORDER_DP} dp / 2 inside the
 * bounds, so the start-up animation can trace exactly the same line.
 */
final class NeoLithWindowDrawable extends Drawable {
    /** Frame colour measured on the PC interface (#0301EA). */
    static final int BORDER_COLOR = 0xff0301ea;
    /** Frame thickness. */
    static final int BORDER_DP = 6;
    private static final int GRID_DP = 4;
    private static final int GRID_COLOR = 0x203a5cff;

    private final Paint fillPaint = new Paint();
    private final Paint gridPaint = new Paint();
    private final Paint borderPaint = new Paint();
    private final float borderPx;
    private final int fillColor;
    private final boolean grid;

    NeoLithWindowDrawable(float density, int fillColor, boolean grid) {
        this.fillColor = fillColor;
        this.grid = grid && Color.alpha(fillColor) > 0;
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

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(borderPx);
        borderPaint.setStrokeJoin(Paint.Join.MITER);
        borderPaint.setColor(BORDER_COLOR);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        if (Color.alpha(fillColor) > 0) canvas.drawRect(bounds, fillPaint);
        if (grid) canvas.drawRect(bounds, gridPaint);
        float half = borderPx / 2f;
        canvas.drawRect(bounds.left + half, bounds.top + half,
                bounds.right - half, bounds.bottom - half, borderPaint);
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
