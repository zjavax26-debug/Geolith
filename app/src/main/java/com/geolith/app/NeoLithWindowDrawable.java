package com.geolith.app;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * NeoLith window background built from the original 23x1 barrita.png strip.
 *
 * Each edge is clipped to a separate trapezoid. Adjacent trapezoids share a
 * 45-degree diagonal miter line, so no bar is painted over another at corners.
 * The 23-pixel axis stays perpendicular to each edge and points into the panel.
 */
final class NeoLithWindowDrawable extends Drawable {
    /** Frame is intentionally slightly wider than the title label band. */
    static final int BORDER_DP = 18;
    /** The title sits centred over the top frame, not underneath it. */
    static final int TITLE_BAR_DP = 16;

    // Segment/edge order must match NeoLithIntro: bottom, right, top, left.
    static final int EDGE_BOTTOM = 0;
    static final int EDGE_RIGHT = 1;
    static final int EDGE_TOP = 2;
    static final int EDGE_LEFT = 3;

    private static final int GRID_DP = 4;
    private static final int GRID_COLOR = 0x203a5cff;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final RectF edgeBounds = new RectF();
    private final Path edgeClipPath = new Path();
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

    /**
     * Reuses {@code path} to describe one side of a rectangular frame.
     * The diagonal from each outer corner to its matching inner corner is the
     * exact shared join: each adjoining edge owns one half of the corner square.
     */
    static void setEdgeClipPath(Path path, float left, float top,
                                float right, float bottom, float thickness, int edge) {
        float cut = Math.min(thickness,
                Math.min((right - left) * 0.5f, (bottom - top) * 0.5f));
        path.reset();

        switch (edge) {
            case EDGE_BOTTOM:
                path.moveTo(left, bottom);
                path.lineTo(right, bottom);
                path.lineTo(right - cut, bottom - cut);
                path.lineTo(left + cut, bottom - cut);
                break;
            case EDGE_RIGHT:
                path.moveTo(right, top);
                path.lineTo(right, bottom);
                path.lineTo(right - cut, bottom - cut);
                path.lineTo(right - cut, top + cut);
                break;
            case EDGE_TOP:
                path.moveTo(left, top);
                path.lineTo(right, top);
                path.lineTo(right - cut, top + cut);
                path.lineTo(left + cut, top + cut);
                break;
            case EDGE_LEFT:
                path.moveTo(left, top);
                path.lineTo(left + cut, top + cut);
                path.lineTo(left + cut, bottom - cut);
                path.lineTo(left, bottom);
                break;
            default:
                throw new IllegalArgumentException("Unknown NeoLith frame edge: " + edge);
        }
        path.close();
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

        // Four non-overlapping edge polygons. Their 45-degree diagonal cuts
        // meet exactly from each outer corner to the corresponding inner one.
        drawEdge(canvas, topBarrita, EDGE_TOP,
                left, top, right, bottom,
                new RectF(left, top, right, top + borderPx));

        drawEdge(canvas, rightBarrita, EDGE_RIGHT,
                left, top, right, bottom,
                new RectF(right - borderPx, top, right, bottom));

        drawEdge(canvas, bottomBarrita, EDGE_BOTTOM,
                left, top, right, bottom,
                new RectF(left, bottom - borderPx, right, bottom));

        drawEdge(canvas, leftBarrita, EDGE_LEFT,
                left, top, right, bottom,
                new RectF(left, top, left + borderPx, bottom));
    }

    private void drawEdge(Canvas canvas, Bitmap bitmap, int edge,
                          float left, float top, float right, float bottom,
                          RectF destination) {
        setEdgeClipPath(edgeClipPath, left, top, right, bottom, borderPx, edge);
        int save = canvas.save();
        canvas.clipPath(edgeClipPath);
        canvas.drawBitmap(bitmap, null, destination, borderPaint);
        canvas.restoreToCount(save);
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
