package com.geolith.app.touch;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.geolith.app.combo.ComboSequence;

import java.util.HashMap;
import java.util.Map;

/**
 * Translates physical gamepads into Neo Geo button bits. The first controller
 * used takes port 0 and a second one port 1; each port has its own key map.
 */
public final class GamepadInput {
    public static final int PORTS = 2;

    public interface Listener {
        /** A command key (menu, save, swap player...) was pressed. */
        void onCommand(HardwareMap.Action action);

        /** The key of a command was let go; only commands that are held care. */
        default void onCommandReleased(HardwareMap.Action action) { }
    }

    private final int[] devices = {-1, -1};
    private final HardwareMap[] maps = {new HardwareMap(), new HardwareMap()};
    /** Key code to action for the keys currently down, per port. */
    private final Map<Integer, HardwareMap.Action> downOne = new HashMap<>();
    private final Map<Integer, HardwareMap.Action> downTwo = new HashMap<>();
    private final int[] axes = new int[PORTS];
    private final Listener listener;

    public GamepadInput(Listener listener) {
        this.listener = listener;
    }

    public static boolean isGamepad(int source) {
        return (source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (source & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                || (source & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD;
    }

    public HardwareMap map(int port) {
        return maps[port];
    }

    private Map<Integer, HardwareMap.Action> down(int port) {
        return port == 0 ? downOne : downTwo;
    }

    /** Port of a controller, taking a free one the first time it is used. */
    private int portOf(int deviceId) {
        for (int port = 0; port < PORTS; port++) {
            if (devices[port] == deviceId) return port;
        }
        for (int port = 0; port < PORTS; port++) {
            if (devices[port] == -1) {
                devices[port] = deviceId;
                return port;
            }
        }
        return 0;
    }

    /**
     * Only real controllers claim a port: a keyboard or remote that reports a
     * D-pad must not push the gamepad to player two.
     */
    private int portOf(KeyEvent event) {
        int source = event.getSource();
        boolean controller = (source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (source & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
        return controller ? portOf(event.getDeviceId()) : 0;
    }

    public void remove(int deviceId) {
        for (int port = 0; port < PORTS; port++) {
            if (devices[port] != deviceId) continue;
            devices[port] = -1;
            down(port).clear();
            axes[port] = 0;
        }
    }

    public int deviceId(int port) {
        return devices[port];
    }

    /** Returns false for keys that are not mapped, so Android can handle them. */
    public boolean onKey(KeyEvent event) {
        if (!isGamepad(event.getSource())) return false;
        int code = event.getKeyCode();
        int port = portOf(event);
        HardwareMap.Action action = maps[port].actionFor(code);
        if (event.getAction() == KeyEvent.ACTION_UP) {
            HardwareMap.Action released = down(port).remove(code);
            if (released != null && released.group == HardwareMap.Group.ADVANCED
                    && listener != null) {
                listener.onCommandReleased(released);
            }
            return released != null || action != null;
        }
        if (action == null) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            down(port).put(code, action);
            if (action.group == HardwareMap.Group.ADVANCED && listener != null) {
                listener.onCommand(action);
            }
        }
        return true;
    }

    /** A fresh press of the key mapped to Menu, used to close the menu. */
    public boolean isMenuPress(KeyEvent event) {
        return isGamepad(event.getSource())
                && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0
                && maps[portOf(event)].actionFor(event.getKeyCode())
                == HardwareMap.Action.MENU;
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
        axes[portOf(event.getDeviceId())] = mask;
        return true;
    }

    public int mask(int port) {
        int mask = axes[port];
        for (HardwareMap.Action action : down(port).values()) mask |= action.mask;
        return mask;
    }

    /** Releases everything held; controllers keep their ports. */
    public void clear() {
        downOne.clear();
        downTwo.clear();
        axes[0] = 0;
        axes[1] = 0;
    }

    private static float strongest(float first, float second) {
        return Math.abs(first) >= Math.abs(second) ? first : second;
    }
}
