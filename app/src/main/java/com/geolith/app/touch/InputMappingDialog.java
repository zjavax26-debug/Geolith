package com.geolith.app.touch;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The "Input Mapping" window: per port (P1/P2) and per system or game, which
 * gamepad key does what. Keys are captured by pressing them on the controller.
 */
final class InputMappingDialog {
    private static final int THEME = android.R.style.Theme_Material_Dialog_Alert;
    private static final int ACCENT = 0xff03dac5;
    private static final int UNSET = 0xffff5252;

    private final Activity activity;
    private final TouchSettings settings;
    private final GamepadInput gamepad;
    private final String systemScope;
    private final String systemName;
    private final String gameId;
    private final Runnable onClosed;
    private final HardwareMap map = new HardwareMap();
    private LinearLayout rows;
    private ScrollView scroll;
    private int port;
    private boolean gameScope;

    InputMappingDialog(Activity activity, TouchSettings settings, GamepadInput gamepad,
                       String systemType, String gameId, Runnable onClosed) {
        this.activity = activity;
        this.settings = settings;
        this.gamepad = gamepad;
        this.systemScope = systemType;
        this.systemName = "NEO GEO " + systemType.toUpperCase(java.util.Locale.ROOT);
        this.gameId = gameId;
        this.onClosed = onClosed;
        gameScope = settings.contains(key(true, 0)) || settings.contains(key(true, 1));
    }

    private static String key(String scope, int port) {
        return "pad_map_" + scope + "_p" + (port + 1);
    }

    private String key(boolean game, int which) {
        return key(game ? "game_" + gameId : "system_" + systemScope, which);
    }

    /** Loads the maps a game plays with: its own, or else the system's. */
    static void loadEffective(TouchSettings settings, GamepadInput gamepad,
                              String systemType, String gameId) {
        for (int port = 0; port < GamepadInput.PORTS; port++) {
            String game = key("game_" + gameId, port);
            gamepad.map(port).load(settings.getString(settings.contains(game)
                    ? game : key("system_" + systemType, port), null));
        }
    }

    private void read() {
        String stored = settings.getString(key(gameScope, port), null);
        if (stored == null) stored = settings.getString(key(false, port), null);
        map.load(stored);
    }

    private void write() {
        settings.setString(key(gameScope, port), map.serialize());
        refresh();
    }

    void show() {
        rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(16), dp(4), dp(16), dp(8));
        scroll = new ScrollView(activity);
        scroll.addView(rows);
        refresh();
        AlertDialog dialog = new AlertDialog.Builder(activity, THEME)
                .setTitle("Input Mapping")
                .setView(scroll)
                .setPositiveButton("Cerrar", null)
                .create();
        dialog.setOnDismissListener(d -> {
            loadEffective(settings, gamepad, systemScope, gameId);
            onClosed.run();
        });
        dialog.show();
    }

    private void refresh() {
        read();
        int position = scroll.getScrollY();
        rows.removeAllViews();

        LinearLayout ports = line();
        chip(ports, "P1", port == 0, () -> { port = 0; refresh(); });
        chip(ports, "P2", port == 1, () -> { port = 1; refresh(); });
        rows.addView(ports);

        InputDevice device = gamepad.deviceId(port) < 0
                ? null : InputDevice.getDevice(gamepad.deviceId(port));
        TextView status = text("Port " + port + ": "
                + (device != null ? device.getName() : unassigned()), 12, 0xffaaaaaa);
        status.setPadding(0, dp(8), 0, dp(8));
        rows.addView(status);

        LinearLayout scopes = line();
        chip(scopes, systemName, !gameScope, () -> {
            gameScope = false;
            refresh();
        });
        chip(scopes, gameId.toUpperCase(java.util.Locale.ROOT), gameScope, () -> {
            gameScope = true;
            refresh();
        });
        rows.addView(scopes);
        if (settings.contains(key(true, port))) {
            TextView own = text("Este juego usa su propio mapeo en P" + (port + 1)
                    + ". Toca aquí para quitarlo.", 12, ACCENT);
            own.setPadding(0, dp(6), 0, dp(2));
            own.setOnClickListener(view -> {
                settings.remove(key(true, port));
                gameScope = false;
                refresh();
            });
            rows.addView(own);
        }

        section("CONTROLS", HardwareMap.Group.CONTROLS, false);
        section("MACROS", HardwareMap.Group.MACROS, true);
        section("ADVANCED", HardwareMap.Group.ADVANCED, false);

        TextView reset = text("RESET TO DEFAULTS", 14, UNSET);
        reset.setGravity(Gravity.CENTER);
        reset.setPadding(0, dp(16), 0, dp(12));
        reset.setOnClickListener(view -> {
            map.reset();
            write();
        });
        rows.addView(reset);
        scroll.post(() -> scroll.scrollTo(0, position));
    }

    /** Ports are taken in the order the controllers are first used. */
    private static String unassigned() {
        StringBuilder names = new StringBuilder();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device == null || device.isVirtual()) continue;
            if ((device.getSources() & InputDevice.SOURCE_GAMEPAD)
                    != InputDevice.SOURCE_GAMEPAD) continue;
            if (names.length() > 0) names.append(", ");
            names.append(device.getName());
        }
        return names.length() == 0 ? "No controller"
                : "sin usar todavía (conectado: " + names + ")";
    }

    private void section(String title, HardwareMap.Group group, boolean clearable) {
        LinearLayout header = line();
        header.setPadding(0, dp(14), 0, dp(4));
        header.addView(text(title, 11, 0xff999999), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView action = text(clearable ? "BORRAR" : "MAP ALL", 13, ACCENT);
        action.setPadding(dp(12), dp(4), dp(4), dp(4));
        action.setOnClickListener(view -> {
            if (clearable) {
                for (HardwareMap.Action each : HardwareMap.Action.values()) {
                    if (each.group == group) map.assign(each, HardwareMap.NONE);
                }
                write();
            } else {
                capture(group, 0);
            }
        });
        header.addView(action);
        rows.addView(header);
        for (HardwareMap.Action each : HardwareMap.Action.values()) {
            if (each.group != group) continue;
            LinearLayout row = line();
            row.setMinimumHeight(dp(42));
            row.addView(text(each.label, 15, 0xffffffff), new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            int code = map.key(each);
            row.addView(text(keyName(code), 13, code == HardwareMap.NONE ? UNSET : 0xffaaaaaa));
            row.setOnClickListener(view -> capture(each, null));
            rows.addView(row);
        }
    }

    /** MAP ALL: captures the actions of a group one after another. */
    private void capture(HardwareMap.Group group, int from) {
        HardwareMap.Action[] all = HardwareMap.Action.values();
        for (int i = from; i < all.length; i++) {
            if (all[i].group != group) continue;
            int next = i + 1;
            capture(all[i], () -> capture(group, next));
            return;
        }
    }

    private void capture(HardwareMap.Action action, Runnable then) {
        AlertDialog dialog = new AlertDialog.Builder(activity, THEME)
                .setTitle(action.label)
                .setMessage("Presiona un botón en el control\n\nActual: "
                        + keyName(map.key(action)))
                .setNegativeButton("Cancelar", null)
                .setNeutralButton("Quitar", (d, which) -> {
                    map.assign(action, HardwareMap.NONE);
                    write();
                    if (then != null) then.run();
                })
                .create();
        dialog.setOnKeyListener((d, keyCode, event) -> {
            // The phone's own Back still cancels.
            if (!GamepadInput.isGamepad(event.getSource())) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                map.assign(action, keyCode);
                d.dismiss();
                write();
                if (then != null) then.run();
            }
            return true;
        });
        dialog.show();
    }

    private static String keyName(int code) {
        if (code == HardwareMap.NONE) return "Sin asignar";
        return KeyEvent.keyCodeToString(code).replace("KEYCODE_", "") + " (" + code + ")";
    }

    private LinearLayout line() {
        LinearLayout line = new LinearLayout(activity);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }

    private void chip(LinearLayout parent, String label, boolean active, Runnable onClick) {
        TextView chip = text(label, 14, active ? 0xff000000 : 0xffffffff);
        chip.setGravity(Gravity.CENTER);
        GradientDrawable background = new GradientDrawable();
        background.setColor(active ? ACCENT : 0xff2a2a2a);
        background.setCornerRadius(dp(8));
        chip.setBackground(background);
        chip.setOnClickListener(view -> onClick.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(38), 1f);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        parent.addView(chip, params);
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
