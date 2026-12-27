package com.geolith.app.touch;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.geolith.app.combo.ComboSequence;

/** Translates a physical gamepad into Neo Geo button bits. */
public final class GamepadInput {
    private int keys;
    private int axes;

    public static boolean isGamepad(int source) {
        return (source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (source & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                || (source & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD;
    }

    /** Returns false for keys that are not mapped, so Android can handle them. */
    public boolean onKey(KeyEvent event) {
        if (!isGamepad(event.getSource())) return false;
        int bit = bitFor(event.getKeyCode());
        if (bit == 0) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) keys |= bit;
        else if (event.getAction() == KeyEvent.ACTION_UP) keys &= ~bit;
        return true;
    }

    /** Left stick and hat. */
    public boolean onMotion(MotionEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK
                || event.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
        float x = strongest(event.getAxisValue(MotionEvent.AXIS_X),
                event.getAxisValue(MotionEvent.AXIS_HAT_X));
        float y = strongest(event.getAxisValue(MotionEvent.AXIS_Y),
                event.getAxisValue(MotionEvent.AXIS_HAT_Y));
        int mask = 0;
        if (x < -0.5f) mask |= ComboSequence.LEFT;
        if (x > 0.5f) mask |= ComboSequence.RIGHT;
        if (y < -0.5f) mask |= ComboSequence.UP;
        if (y > 0.5f) mask |= ComboSequence.DOWN;
        axes = mask;
        return true;
    }

    public int mask() {
        return keys | axes;
    }

    public void clear() {
        keys = 0;
        axes = 0;
    }

    private static float strongest(float first, float second) {
        return Math.abs(first) >= Math.abs(second) ? first : second;
    }

    private static int bitFor(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A: return ComboSequence.A;
            case KeyEvent.KEYCODE_BUTTON_B: return ComboSequence.B;
            case KeyEvent.KEYCODE_BUTTON_X: return ComboSequence.C;
            case KeyEvent.KEYCODE_BUTTON_Y: return ComboSequence.D;
            case KeyEvent.KEYCODE_BUTTON_START: return ComboSequence.START;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return ComboSequence.SELECT;
            case KeyEvent.KEYCODE_BUTTON_MODE: return ComboSequence.COIN;
            case KeyEvent.KEYCODE_DPAD_UP: return ComboSequence.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return ComboSequence.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return ComboSequence.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return ComboSequence.RIGHT;
            default: return 0;
        }
    }
}
