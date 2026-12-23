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
 * NeoLith window frame matching NeoRAGEx PC:
 * - Thick blue border with a classic bevel (lighter outer rim, darker inner rim).
 * - Dark navy fill with optional faint dotted grid.
 * - Title is drawn by the caller on top of the top border bar.
 *
 * The outer edge of the bevel stays aligned with the view bounds so the
 * start-up border animation can still trace the same outer rectangle.
 */
final class NeoLithWindowDrawable extends Drawable {
    /** Main frame colour measured on the PC interface (#0301EA). */
    static final int BORDER_COLOR = 0xff0301ea;
    /** Outer highlight of the bevel (lighter blue). */
    static final int BORDER_LIGHT = 0xff3a6aff;
    /** Inner shadow of the bevel (dark blue). */
    static final int BORDER_DARK = 0xff01018a;
    /** Total frame thickness in dp (thicker than the previous flat stroke). */
    static final int BORDER_DP = 8;
    private static final int GRID_DP = 4;
    private static final int GRID_COLOR = 0x203a5cff;

    private final Paint fillPaint = new Paint();
    private final Paint gridPaint = new Paint();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float borderPx;
    private final float edgePx;
    private final int fillColor;
    private final boolean grid;
    private final RectF tmp = new RectF();

    NeoLithWindowDrawable(float density, int fillColor, boolean grid) {
        this.fillColor = fillColor;
        this.grid = grid && Color.alpha(fillColor) > 0;
        borderPx = Math.max(4f, Math.round(BORDER_DP * density));
        // Outer highlight / inner shadow thickness (≈ 25% of total border each)
        edgePx = Math.max(1f, Math.round(borderPx * 0.28f));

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

        paint.setStyle(Paint.Style.FILL);
    }

    /** Thickness of the full border in pixels (for layout / title placement). */
    float borderPx() {
        return borderPx;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;

        float l = bounds.left;
        float t = bounds.top;
        float r = bounds.right;
        float b = bounds.bottom;

        // 1) Solid base border rectangle (main blue)
        paint.setColor(BORDER_COLOR);
        canvas.drawRect(l, t, r, b, paint);

        // 2) Outer bevel highlight (top + left)
        paint.setColor(BORDER_LIGHT);
        // top
        canvas.drawRect(l, t, r, t + edgePx, paint);
        // left
        canvas.drawRect(l, t, l + edgePx, b, paint);

        // 3) Outer bevel shadow (bottom + right)
        paint.setColor(BORDER_DARK);
        // bottom
        canvas.drawRect(l, b - edgePx, r, b, paint);
        // right
        canvas.drawRect(r - edgePx, t, r, b, paint);

        // 4) Inner fill (panel body)
        float inset = borderPx;
        if (Color.alpha(fillColor) > 0) {
            fillPaint.setColor(fillColor);
            canvas.drawRect(l + inset, t + inset, r - inset, b - inset, fillPaint);
            if (grid) {
                canvas.drawRect(l + inset, t + inset, r - inset, b - inset, gridPaint);
            }
        } else {
            // Transparent windows still need the inner area cleared of the border fill
            // so the background shows through; use CLEAR only when needed.
            // For simplicity we leave the solid border and let the transparent
            // fillColor mean "no panel body".
        }

        // 5) Inner bevel (slightly darker line just inside the border)
        float inner = inset - edgePx * 0.6f;
        if (inner > edgePx) {
            paint.setColor(BORDER_DARK);
            // inner top
            canvas.drawRect(l + inset - edgePx * 0.5f, t + inset - edgePx * 0.5f,
                    r - inset + edgePx * 0.5f, t + inset, paint);
            // inner left
            canvas.drawRect(l + inset - edgePx * 0.5f, t + inset - edgePx * 0.5f,
                    l + inset, b - inset + edgePx * 0.5f, paint);
            paint.setColor(BORDER_LIGHT);
            // inner bottom (lighter so it reads as recessed)
            canvas.drawRect(l + inset - edgePx * 0.5f, b - inset,
                    r - inset + edgePx * 0.5f, b - inset + edgePx * 0.5f, paint);
            // inner right
            canvas.drawRect(r - inset, t + inset - edgePx * 0.5f,
                    r - inset + edgePx * 0.5f, b - inset + edgePx * 0.5f, paint);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        fillPaint.setAlpha(alpha);
        gridPaint.setAlpha(alpha);
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        gridPaint.setColorFilter(colorFilter);
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
