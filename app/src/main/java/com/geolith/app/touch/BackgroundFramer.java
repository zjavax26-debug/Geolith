package com.geolith.app.touch;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * Preview with the shape of the screen: drag to move the picture, pinch to
 * zoom. What is visible is what {@link #result} saves.
 */
final class BackgroundFramer extends View {
    private final Bitmap image;
    private final int screenWidth;
    private final int screenHeight;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector pinch;
    /** Zoom over "just covering", and the pan as a fraction of the screen. */
    private float zoom = 1f;
    private float panX;
    private float panY;
    private float lastX;
    private float lastY;
    private int lastPointer = -1;

    BackgroundFramer(Context context, Bitmap image, int screenWidth, int screenHeight) {
        super(context);
        this.image = image;
        this.screenWidth = Math.max(1, screenWidth);
        this.screenHeight = Math.max(1, screenHeight);
        pinch = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        zoom = ControlLayout.clamp(zoom * detector.getScaleFactor(), 1f, 4f);
                        invalidate();
                        return true;
                    }
                });
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int height = width * screenHeight / screenWidth;
        int limit = getResources().getDisplayMetrics().heightPixels / 2;
        if (height > limit) {
            height = limit;
            width = height * screenWidth / screenHeight;
        }
        setMeasuredDimension(width, height);
    }

    private Matrix matrix(float width, float height) {
        float scale = Math.max(width / image.getWidth(), height / image.getHeight()) * zoom;
        float spareX = (image.getWidth() * scale - width) / 2f;
        float spareY = (image.getHeight() * scale - height) / 2f;
        // The picture always covers the whole screen.
        float x = ControlLayout.clamp(panX * width, -spareX, spareX);
        float y = ControlLayout.clamp(panY * height, -spareY, spareY);
        panX = x / width;
        panY = y / height;
        Matrix matrix = new Matrix();
        matrix.postScale(scale, scale);
        matrix.postTranslate(x - spareX, y - spareY);
        return matrix;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawBitmap(image, matrix(getWidth(), getHeight()), paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        getParent().requestDisallowInterceptTouchEvent(true);
        pinch.onTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            lastPointer = event.getPointerId(0);
            lastX = event.getX();
            lastY = event.getY();
        } else if (action == MotionEvent.ACTION_MOVE) {
            int index = event.findPointerIndex(lastPointer);
            if (index < 0) return true;
            if (!pinch.isInProgress() && getWidth() > 0 && getHeight() > 0) {
                panX += (event.getX(index) - lastX) / getWidth();
                panY += (event.getY(index) - lastY) / getHeight();
                invalidate();
            }
            lastX = event.getX(index);
            lastY = event.getY(index);
        } else if (action == MotionEvent.ACTION_POINTER_UP
                && event.getPointerId(event.getActionIndex()) == lastPointer) {
            int other = event.getActionIndex() == 0 ? 1 : 0;
            lastPointer = event.getPointerId(other);
            lastX = event.getX(other);
            lastY = event.getY(other);
        }
        return true;
    }

    Bitmap result() {
        Bitmap out = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888);
        new Canvas(out).drawBitmap(image, matrix(screenWidth, screenHeight), paint);
        return out;
    }
}
