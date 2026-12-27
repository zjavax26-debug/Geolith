package com.geolith.app.touch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import com.geolith.app.combo.ComboSequence;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Draws and handles every on-screen control, and lets the user move and resize
 * them in edit mode. A single view so fingers can slide between buttons.
 */
public final class TouchControlsView extends View {
    public interface Listener {
        /** Buttons and directions currently held by touch. */
        void onGameMask(int mask);
        void onAction(String id);
        void onPress();
        /** Edit mode: a control was selected or changed. */
        void onEditChanged();
    }

    private static final long TRAIL_MILLIS = 350L;
    private static final float STICK_REACH = 1.35f;
    private static final float KEY_REACH = 1.25f;

    private static final class Pointer {
        String element;
        int mask;
        boolean stick;
        boolean buttons;
        final Set<String> held = new HashSet<>();
    }

    private static final class TrailPoint {
        final float x;
        final float y;
        final long time;

        TrailPoint(float x, float y, long time) {
            this.x = x;
            this.y = y;
            this.time = time;
        }
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final Map<Integer, Pointer> pointers = new HashMap<>();
    private final Set<String> hidden = new HashSet<>();
    private final Set<String> disabled = new HashSet<>();
    private final Map<String, String> labels = new HashMap<>();
    private final ArrayDeque<TrailPoint> trail = new ArrayDeque<>();
    private final ArrayDeque<String> undo = new ArrayDeque<>();
    private final ControlLayout layout = new ControlLayout();
    private Listener listener;

    private float knobX;
    private float knobY;
    private int stickDirections;
    private int sentMask;

    private boolean softStick = true;
    private boolean stickTrail;
    private boolean thumbSlide;
    private int sensitivity = 4;
    private int multitouch;
    private float opacity = 1f;

    private boolean editing;
    private int grid = 30;
    private String selected;
    private int dragPointer = -1;
    private float dragOffsetX;
    private float dragOffsetY;
    private boolean dragSaved;

    public TouchControlsView(Context context) {
        super(context);
    }

    public void setListener(Listener value) {
        listener = value;
    }

    public ControlLayout getControlLayout() {
        return layout;
    }

    public void configure(boolean soft, boolean showTrail, boolean slide,
                          int stickSensitivity, int multitouchLevel, int opacityPercent) {
        softStick = soft;
        stickTrail = showTrail;
        thumbSlide = slide;
        sensitivity = stickSensitivity;
        multitouch = multitouchLevel;
        opacity = ControlLayout.clamp(opacityPercent / 100f, ControlLayout.MIN_ALPHA, 1f);
        if (!stickTrail) trail.clear();
        invalidate();
    }

    public void setElementVisible(String id, boolean visible) {
        boolean changed = visible ? hidden.remove(id) : hidden.add(id);
        if (!changed) return;
        if (!visible) releaseElement(id);
        invalidate();
    }

    public void setElementEnabled(String id, boolean enabled) {
        boolean changed = enabled ? disabled.remove(id) : disabled.add(id);
        if (changed) invalidate();
    }

    public void setElementLabel(String id, String label) {
        if (!label.equals(labels.put(id, label))) invalidate();
    }

    /** Lets go of every finger, e.g. when a menu covers the controls. */
    public void releaseAll() {
        pointers.clear();
        trail.clear();
        knobX = 0;
        knobY = 0;
        stickDirections = 0;
        publish();
        invalidate();
    }

    private void releaseElement(String id) {
        Iterator<Pointer> iterator = pointers.values().iterator();
        while (iterator.hasNext()) {
            Pointer pointer = iterator.next();
            if (id.equals(pointer.element) || pointer.held.contains(id)) {
                if (pointer.stick) {
                    stickDirections = 0;
                    knobX = 0;
                    knobY = 0;
                }
                iterator.remove();
            }
        }
        publish();
    }

    // ----- Edit mode -----

    public void setEditing(boolean value) {
        releaseAll();
        editing = value;
        selected = null;
        dragPointer = -1;
        undo.clear();
        invalidate();
    }

    public void setGrid(int value) {
        grid = value;
        invalidate();
    }

    public String getSelected() {
        return selected;
    }

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    /** Remembers the current layout so the next change can be undone. */
    public void saveUndoPoint() {
        String snapshot = layout.serialize();
        if (snapshot.equals(undo.peek())) return;
        undo.push(snapshot);
        while (undo.size() > 50) undo.removeLast();
    }

    public void undo() {
        if (undo.isEmpty()) return;
        layout.load(undo.pop());
        changed();
    }

    public void resetLayout() {
        saveUndoPoint();
        layout.reset();
        changed();
    }

    public void setSelectedScale(float scale) {
        if (selected == null) return;
        layout.get(selected).scale = ControlLayout.clamp(
                scale, ControlLayout.MIN_SCALE, ControlLayout.MAX_SCALE);
        invalidate();
    }

    public void setSelectedAlpha(float alpha) {
        if (selected == null) return;
        layout.get(selected).alpha = ControlLayout.clamp(alpha, ControlLayout.MIN_ALPHA, 1f);
        invalidate();
    }

    private void changed() {
        invalidate();
        if (listener != null) listener.onEditChanged();
    }

    // ----- Geometry -----

    private float unit() {
        return Math.min(getWidth() / ControlLayout.DESIGN_WIDTH,
                getHeight() / ControlLayout.DESIGN_HEIGHT);
    }

    private float centerX(String id) {
        return layout.get(id).x * getWidth();
    }

    private float centerY(String id) {
        return layout.get(id).y * getHeight();
    }

    private float halfWidth(ControlLayout.Spec spec) {
        return spec.width * unit() * layout.get(spec.id).scale / 2f;
    }

    private float halfHeight(ControlLayout.Spec spec) {
        return spec.height * unit() * layout.get(spec.id).scale / 2f;
    }

    private static boolean isRound(ControlLayout.Spec spec) {
        return spec.kind == ControlLayout.Kind.BUTTON || spec.kind == ControlLayout.Kind.STICK;
    }

    /** Topmost visible control under a point, with some slack for small keys. */
    private ControlLayout.Spec hit(float x, float y) {
        ControlLayout.Spec best = null;
        float bestDistance = Float.MAX_VALUE;
        for (ControlLayout.Spec spec : ControlLayout.specs()) {
            if (hidden.contains(spec.id)) continue;
            float dx = x - centerX(spec.id);
            float dy = y - centerY(spec.id);
            float distance;
            if (isRound(spec)) {
                float reach = spec.kind == ControlLayout.Kind.STICK && !editing ? STICK_REACH : 1f;
                distance = (float) Math.hypot(dx, dy) / (halfWidth(spec) * reach);
            } else {
                float reach = editing ? 1f : KEY_REACH;
                distance = Math.max(Math.abs(dx) / (halfWidth(spec) * reach),
                        Math.abs(dy) / (halfHeight(spec) * reach));
            }
            if (distance <= 1f && distance < bestDistance) {
                best = spec;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** Fills the set of round buttons a finger at this point is pressing. */
    private void buttonsAt(float x, float y, Set<String> out) {
        out.clear();
        ControlLayout.Spec primary = hit(x, y);
        if (primary != null && primary.kind == ControlLayout.Kind.BUTTON) out.add(primary.id);
        if (multitouch <= 0) return;
        float reach = TouchMath.multitouchReach(multitouch);
        for (ControlLayout.Spec spec : ControlLayout.specs()) {
            if (spec.kind != ControlLayout.Kind.BUTTON || hidden.contains(spec.id)) continue;
            if (Math.hypot(x - centerX(spec.id), y - centerY(spec.id))
                    <= halfWidth(spec) * reach) {
                out.add(spec.id);
            }
        }
    }

    private static int maskOf(Set<String> ids) {
        int mask = 0;
        for (String id : ids) mask |= ControlLayout.spec(id).mask;
        return mask;
    }

    // ----- Input -----

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (editing) return onEditTouch(event);
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                press(event.getPointerId(index), event.getX(index), event.getY(index));
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getPointerCount(); i++) {
                    move(event.getPointerId(i), event.getX(i), event.getY(i));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                release(event.getPointerId(index), event.getX(index), event.getY(index));
                break;
            case MotionEvent.ACTION_CANCEL:
                releaseAll();
                break;
            default:
                break;
        }
        return true;
    }

    private void press(int pointerId, float x, float y) {
        ControlLayout.Spec spec = hit(x, y);
        Pointer pointer = new Pointer();
        if (spec == null) {
            // May slide onto a button later, or sit between two of them.
            pointer.buttons = true;
            buttonsAt(x, y, pointer.held);
            pointer.mask = maskOf(pointer.held);
        } else if (spec.kind == ControlLayout.Kind.STICK) {
            pointer.stick = true;
            pointer.element = spec.id;
            updateStick(x, y);
        } else if (spec.kind == ControlLayout.Kind.BUTTON) {
            pointer.buttons = true;
            buttonsAt(x, y, pointer.held);
            pointer.mask = maskOf(pointer.held);
        } else {
            if (disabled.contains(spec.id)) return;
            pointer.element = spec.id;
            pointer.mask = spec.mask;
        }
        pointers.put(pointerId, pointer);
        if (listener != null && (pointer.element != null || !pointer.held.isEmpty())) {
            listener.onPress();
        }
        publish();
        invalidate();
    }

    private void move(int pointerId, float x, float y) {
        Pointer pointer = pointers.get(pointerId);
        if (pointer == null) return;
        if (pointer.stick) {
            updateStick(x, y);
        } else if (pointer.buttons && thumbSlide) {
            Set<String> now = new HashSet<>();
            buttonsAt(x, y, now);
            if (now.equals(pointer.held)) return;
            boolean added = !pointer.held.containsAll(now);
            pointer.held.clear();
            pointer.held.addAll(now);
            pointer.mask = maskOf(now);
            if (added && listener != null) listener.onPress();
        } else {
            return;
        }
        publish();
        invalidate();
    }

    private void release(int pointerId, float x, float y) {
        Pointer pointer = pointers.remove(pointerId);
        if (pointer == null) return;
        if (pointer.stick) {
            stickDirections = 0;
            knobX = 0;
            knobY = 0;
        }
        publish();
        invalidate();
        if (pointer.element == null) return;
        ControlLayout.Spec spec = ControlLayout.spec(pointer.element);
        if (spec.kind != ControlLayout.Kind.ACTION || disabled.contains(spec.id)) return;
        ControlLayout.Spec under = hit(x, y);
        if (under != null && under.id.equals(spec.id) && listener != null) {
            listener.onAction(spec.id);
        }
    }

    private void updateStick(float x, float y) {
        ControlLayout.Spec spec = ControlLayout.spec(ControlLayout.STICK);
        float radius = halfWidth(spec);
        float dx = x - centerX(spec.id);
        float dy = y - centerY(spec.id);
        stickDirections = TouchMath.stickMask(dx, dy, radius, sensitivity);
        float length = (float) Math.hypot(dx, dy);
        float limit = radius * 0.6f;
        float factor = length > limit ? limit / length : 1f;
        knobX = dx * factor;
        knobY = dy * factor;
        if (stickTrail) {
            trail.addLast(new TrailPoint(x, y, SystemClock.uptimeMillis()));
            while (trail.size() > 64) trail.removeFirst();
        }
    }

    private void publish() {
        int mask = stickDirections;
        for (Pointer pointer : pointers.values()) mask |= pointer.mask;
        // A held mask is resent because the activity may have cleared its copy (state load).
        if (mask == sentMask && mask == 0) return;
        sentMask = mask;
        if (listener != null) listener.onGameMask(mask);
    }

    private boolean onEditTouch(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            float x = event.getX();
            float y = event.getY();
            ControlLayout.Spec spec = hit(x, y);
            selected = spec == null ? null : spec.id;
            dragPointer = spec == null ? -1 : event.getPointerId(0);
            dragSaved = false;
            if (spec != null) {
                dragOffsetX = centerX(spec.id) - x;
                dragOffsetY = centerY(spec.id) - y;
            }
            changed();
        } else if (action == MotionEvent.ACTION_MOVE && dragPointer >= 0 && selected != null) {
            int index = event.findPointerIndex(dragPointer);
            if (index < 0) return true;
            float x = event.getX(index) + dragOffsetX;
            float y = event.getY(index) + dragOffsetY;
            ControlLayout.Placement placement = layout.get(selected);
            if (!dragSaved) {
                // Ignore the jitter of a plain selection tap.
                float slop = 6f * getResources().getDisplayMetrics().density;
                if (Math.hypot(x - centerX(selected), y - centerY(selected)) < slop) return true;
                saveUndoPoint();
                dragSaved = true;
            }
            placement.x = ControlLayout.clamp(TouchMath.snap(x, grid) / getWidth(), 0f, 1f);
            placement.y = ControlLayout.clamp(TouchMath.snap(y, grid) / getHeight(), 0f, 1f);
            changed();
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            dragPointer = -1;
        }
        return true;
    }

    // ----- Drawing -----

    @Override
    protected void onDraw(Canvas canvas) {
        if (editing) drawGrid(canvas);
        Set<String> pressed = new HashSet<>();
        for (Pointer pointer : pointers.values()) {
            pressed.addAll(pointer.held);
            if (pointer.element != null) pressed.add(pointer.element);
        }
        for (ControlLayout.Spec spec : ControlLayout.specs()) {
            if (hidden.contains(spec.id)) continue;
            ControlLayout.Placement placement = layout.get(spec.id);
            float alpha = placement.alpha * opacity
                    * (!editing && disabled.contains(spec.id) ? 0.35f : 1f);
            boolean down = pressed.contains(spec.id);
            switch (spec.kind) {
                case STICK:
                    if (softStick) drawStick(canvas, spec, alpha);
                    else drawCross(canvas, spec, alpha);
                    break;
                case BUTTON:
                    drawRound(canvas, spec, alpha, down);
                    break;
                default:
                    drawKey(canvas, spec, alpha, down);
                    break;
            }
        }
        if (stickTrail && !editing) drawTrail(canvas);
        if (editing && selected != null) drawSelection(canvas);
    }

    private void drawGrid(Canvas canvas) {
        canvas.drawColor(0xff000000);
        if (grid <= 0) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(0xff333333);
        for (int x = 0; x <= getWidth(); x += grid) canvas.drawLine(x, 0, x, getHeight(), paint);
        for (int y = 0; y <= getHeight(); y += grid) canvas.drawLine(0, y, getWidth(), y, paint);
    }

    private static int withAlpha(int color, float alpha) {
        int value = Math.round(((color >>> 24) & 0xff) * ControlLayout.clamp(alpha, 0f, 1f));
        return (value << 24) | (color & 0x00ffffff);
    }

    private static int colorOf(String id) {
        if (ControlLayout.A.equals(id)) return 0xff8b0000;
        if (ControlLayout.B.equals(id)) return 0xff7a7300;
        if (ControlLayout.C.equals(id)) return 0xff2a7d2a;
        if (ControlLayout.D.equals(id)) return 0xff1f4480;
        return 0xff707070;
    }

    private void text(Canvas canvas, String value, float x, float y, float size,
                      float maxWidth, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size);
        float measured = paint.measureText(value);
        if (measured > maxWidth) paint.setTextSize(size * maxWidth / measured);
        paint.setColor(color);
        canvas.drawText(value, x, y - (paint.ascent() + paint.descent()) / 2f, paint);
    }

    private void drawRound(Canvas canvas, ControlLayout.Spec spec, float alpha, boolean down) {
        float x = centerX(spec.id);
        float y = centerY(spec.id);
        float radius = halfWidth(spec);
        int color = colorOf(spec.id);
        if (down) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(color, alpha * 0.55f));
            canvas.drawCircle(x, y, radius, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * 0.14f);
        paint.setColor(withAlpha(color, alpha));
        canvas.drawCircle(x, y, radius * 0.93f, paint);
        text(canvas, spec.label, x, y, radius * 0.85f, radius * 1.45f,
                withAlpha(down ? 0xffffffff : color, alpha));
    }

    private void drawKey(Canvas canvas, ControlLayout.Spec spec, float alpha, boolean down) {
        float x = centerX(spec.id);
        float y = centerY(spec.id);
        float halfWidth = halfWidth(spec);
        float halfHeight = halfHeight(spec);
        rect.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight);
        float corner = halfHeight * 0.35f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(down ? 0x99ffffff : 0x66000000, alpha));
        canvas.drawRoundRect(rect, corner, corner, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(halfHeight * 0.14f);
        paint.setColor(withAlpha(0xff707070, alpha));
        canvas.drawRoundRect(rect, corner, corner, paint);
        String label = labels.containsKey(spec.id) ? labels.get(spec.id) : spec.label;
        text(canvas, label, x, y, halfHeight * 1.15f, halfWidth * 1.75f,
                withAlpha(0xffb0b0b0, alpha));
    }

    private void drawStick(Canvas canvas, ControlLayout.Spec spec, float alpha) {
        float x = centerX(spec.id);
        float y = centerY(spec.id);
        float radius = halfWidth(spec);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * 0.04f);
        paint.setColor(withAlpha(0xff777777, alpha));
        canvas.drawCircle(x, y, radius * 0.98f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(0xcc00336e, alpha));
        canvas.drawCircle(x + knobX, y + knobY, radius * 0.67f, paint);
    }

    private void drawCross(Canvas canvas, ControlLayout.Spec spec, float alpha) {
        float x = centerX(spec.id);
        float y = centerY(spec.id);
        float radius = halfWidth(spec);
        float arm = radius * 0.34f;
        int[] directions = {ComboSequence.UP, ComboSequence.RIGHT,
                ComboSequence.DOWN, ComboSequence.LEFT};
        for (int i = 0; i < directions.length; i++) {
            canvas.save();
            canvas.rotate(90f * i, x, y);
            path.reset();
            path.moveTo(x, y);
            path.lineTo(x - arm, y - arm);
            path.lineTo(x - arm, y - radius);
            path.lineTo(x + arm, y - radius);
            path.lineTo(x + arm, y - arm);
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(
                    (stickDirections & directions[i]) != 0 ? 0xff00488f : 0x88222222, alpha));
            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(radius * 0.03f);
            paint.setColor(withAlpha(0xff777777, alpha));
            canvas.drawPath(path, paint);
            canvas.restore();
        }
    }

    private void drawTrail(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        while (!trail.isEmpty() && now - trail.peekFirst().time > TRAIL_MILLIS) {
            trail.removeFirst();
        }
        if (trail.isEmpty()) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(10f * unit());
        paint.setStrokeCap(Paint.Cap.ROUND);
        TrailPoint previous = null;
        for (TrailPoint point : trail) {
            if (previous != null) {
                float age = 1f - (now - point.time) / (float) TRAIL_MILLIS;
                paint.setColor(withAlpha(0xff33aaff, age));
                canvas.drawLine(previous.x, previous.y, point.x, point.y, paint);
            }
            previous = point;
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        postInvalidateOnAnimation();
    }

    private void drawSelection(Canvas canvas) {
        if (hidden.contains(selected)) return;
        ControlLayout.Spec spec = ControlLayout.spec(selected);
        float margin = 16f * unit();
        float x = centerX(selected);
        float y = centerY(selected);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4f * unit());
        paint.setColor(0xffff5252);
        canvas.drawRect(x - halfWidth(spec) - margin, y - halfHeight(spec) - margin,
                x + halfWidth(spec) + margin, y + halfHeight(spec) + margin, paint);
    }
}
