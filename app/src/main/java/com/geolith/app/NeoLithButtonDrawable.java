package com.geolith.app;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * LAUNCH / IMPORT / EXIT button of the NeoRAGEx PC interface: flat blue with a
 * light blue line along the top and a dark one along the bottom. Pressing it
 * swaps the two lines so it looks pushed in.
 */
final class NeoLithButtonDrawable extends Drawable {
    private static final int FILL = 0xff0301eb;
    private static final int FILL_PRESSED = 0xff1a28f5;
    private static final int LIGHT = 0xff3260f3;
    private static final int DARK = 0xff010171;

    private final Paint paint = new Paint();
    private final float edge;
    private boolean pressed;

    NeoLithButtonDrawable(float density) {
        edge = Math.max(1f, Math.round(2 * density));
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean nowPressed = false;
        for (int attribute : state) {
            if (attribute == android.R.attr.state_pressed) {
                nowPressed = true;
                break;
            }
        }
        if (nowPressed == pressed) return false;
        pressed = nowPressed;
        invalidateSelf();
        return true;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(pressed ? FILL_PRESSED : FILL);
        canvas.drawRect(b, paint);
        paint.setColor(pressed ? DARK : LIGHT);
        canvas.drawRect(b.left, b.top, b.right, b.top + edge, paint);
        paint.setColor(pressed ? LIGHT : DARK);
        canvas.drawRect(b.left, b.bottom - edge * 1.5f, b.right, b.bottom, paint);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
