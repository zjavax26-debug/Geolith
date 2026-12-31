package com.geolith.app.touch;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Small line icons for the menu tabs, so no image files are needed. */
final class MenuIcon extends Drawable {
    private final InGameMenu.Tab tab;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    MenuIcon(InGameMenu.Tab tab, int size) {
        this.tab = tab;
        setBounds(0, 0, size, size);
    }

    @Override
    public void draw(Canvas canvas) {
        float u = getBounds().width() / 20f;
        paint.setColor(0xffffffff);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.8f * u);
        switch (tab) {
            case CONTROLS:
                box(canvas, u, 1, 5, 19, 15, 5);
                canvas.drawLine(4 * u, 10 * u, 9 * u, 10 * u, paint);
                canvas.drawLine(6.5f * u, 7.5f * u, 6.5f * u, 12.5f * u, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(13 * u, 11.5f * u, 1.4f * u, paint);
                canvas.drawCircle(15.5f * u, 8.5f * u, 1.4f * u, paint);
                break;
            case DISPLAY:
                box(canvas, u, 2, 3, 18, 17, 2);
                canvas.drawLine(6 * u, 7 * u, 10 * u, 7 * u, paint);
                canvas.drawLine(6 * u, 7 * u, 6 * u, 11 * u, paint);
                canvas.drawLine(10 * u, 13 * u, 14 * u, 13 * u, paint);
                canvas.drawLine(14 * u, 9 * u, 14 * u, 13 * u, paint);
                break;
            case MOVE_LIST:
                box(canvas, u, 5, 2, 17, 15, 1.5f);
                canvas.drawLine(2.5f * u, 6 * u, 2.5f * u, 18 * u, paint);
                canvas.drawLine(2.5f * u, 18 * u, 13 * u, 18 * u, paint);
                canvas.drawLine(8 * u, 6.5f * u, 14 * u, 6.5f * u, paint);
                canvas.drawLine(8 * u, 10.5f * u, 14 * u, 10.5f * u, paint);
                break;
            default:
                canvas.drawCircle(10 * u, 10 * u, 3 * u, paint);
                canvas.drawCircle(10 * u, 10 * u, 6.5f * u, paint);
                for (int i = 0; i < 8; i++) {
                    canvas.drawLine(10 * u, 1.5f * u, 10 * u, 4 * u, paint);
                    canvas.rotate(45, 10 * u, 10 * u);
                }
                break;
        }
    }

    private void box(Canvas canvas, float u, float left, float top,
                     float right, float bottom, float corner) {
        rect.set(left * u, top * u, right * u, bottom * u);
        canvas.drawRoundRect(rect, corner * u, corner * u, paint);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
