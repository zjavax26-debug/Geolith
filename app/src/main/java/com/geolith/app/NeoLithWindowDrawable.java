package com.geolith.app;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * NeoLith window background.
 *
 * The blue frame is drawn in code, using the same 23-step alpha gradient as
 * the original 23x1 barrita.png strip. The PNG is not bundled in the APK.
 * The horizontal gradient is reused for the top/bottom edges and rotated in
 * coordinate space for the left/right edges. Overlapping edge rectangles
 * keep the four corners visually connected.
 */
final class NeoLithWindowDrawable extends Drawable {
    /** Reference blue from the NeoRAGEx/NeoLith border. */
    static final int BORDER_COLOR = 0xff0201ec;

    /** Frame is intentionally a little thicker than the title text band. */
    static final int BORDER_DP = 18;
    /** Header band height, vertically centred over the frame. */
    static final int TITLE_BAR_DP = 16;

    private static final int GRID_DP = 4;
    private static final int GRID_COLOR = 0x203a5cff;

    // Exact ARGB samples measured from barrita.png (23 x 1 pixels).
    private static final int[] GRADIENT_COLORS = {
            0x430000ec, 0x5f0000ec, 0x7d0000ed, 0x9b0200eb, 0xb70100eb,
            0xcf0100eb, 0xe20100ec, 0xef0100ec, 0xf70100eb, 0xff0100ec,
            0xff0100ec, 0xff0201ec, 0xff0201ec, 0xff0100ec, 0xf70100eb,
            0xef0100ec, 0xe30100ec, 0xd00100eb, 0xb80100ec, 0x9c0200eb,
            0x7e0000ed, 0x600000ec, 0x450000ed
    };
    private static final float[] GRADIENT_POSITIONS = {
            0f, 1f / 22f, 2f / 22f, 3f / 22f, 4f / 22f,
            5f / 22f, 6f / 22f, 7f / 22f, 8f / 22f, 9f / 22f,
            10f / 22f, 11f / 22f, 12f / 22f, 13f / 22f, 14f / 22f,
            15f / 22f, 16f / 22f, 17f / 22f, 18f / 22f, 19f / 22f,
            20f / 22f, 21f / 22f, 1f
    };

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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

        borderPaint.setStyle(Paint.Style.FILL);
    }

    /** Shader used by the static frame's top and bottom strips. */
    static Shader horizontalBorderShader(float left, float right, float y) {
        float start = left - 1f;
        float end = right + 1f;
        return new LinearGradient(start, y, end, y,
                GRADIENT_COLORS, GRADIENT_POSITIONS, Shader.TileMode.CLAMP);
    }

    /** Shader used by the static frame's left and right strips. */
    static Shader verticalBorderShader(float top, float bottom, float x) {
        float start = top - 1f;
        float end = bottom + 1f;
        return new LinearGradient(x, start, x, end,
                GRADIENT_COLORS, GRADIENT_POSITIONS, Shader.TileMode.CLAMP);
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

        // Draw top and bottom, then left and right. Each adjacent pair overlaps
        // by the full frame thickness, so the corners never have open gaps.
        borderPaint.setShader(horizontalBorderShader(left, right, top));
        canvas.drawRect(left, top, right, top + borderPx, borderPaint);
        canvas.drawRect(left, bottom - borderPx, right, bottom, borderPaint);

        borderPaint.setShader(verticalBorderShader(top, bottom, left));
        canvas.drawRect(left, top, left + borderPx, bottom, borderPaint);
        canvas.drawRect(right - borderPx, top, right, bottom, borderPaint);

        borderPaint.setShader(null);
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
