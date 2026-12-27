package com.geolith.app.touch;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Everything drawn over the game: touch controls, the in-game menu and the
 * layout editor. Emulator behaviour stays in the Activity, reached through
 * {@link Game}.
 */
public final class GameOverlay
        implements TouchControlsView.Listener, InGameMenu.Host, LayoutEditorPanel.Host {
    public interface Game {
        String gameId();
        String systemType();
        boolean isRewindEnabled();
        void setRewindEnabled(boolean enabled);
        boolean isTasEnabled();
        void setTasEnabled(boolean enabled);
        int player();
        void setPlayer(int player);
        void onTouchMask(int mask);
        /** A REWIND, CONTINUE or TAS control was tapped. */
        void onControl(String id);
        void saveState();
        void loadState();
        void togglePause();
        void pauseForOverlay();
        void resumeFromOverlay();
        void onDisplayChanged();
        void setHudVisible(boolean visible);
        void minimize();
        void exit();
    }

    private static final String MACROS_KEY = "touch_macros";
    private static final String[] MOTORS = {"Auto", "Básico", "Sistema"};
    private static final String[] MULTITOUCH = {"Off", "Bajo", "Medio", "Alto"};
    private static final String[] SCREEN_MODES = {"Ajustar", "4:3", "Estirar", "Píxel entero"};
    private static final String[] EXTRA_IDS = {TouchSettings.EXTRA_LOAD, TouchSettings.EXTRA_SAVE,
            TouchSettings.EXTRA_PAUSE, TouchSettings.EXTRA_REWIND, TouchSettings.EXTRA_NONE};
    private static final String[] EXTRA_NAMES = {"Load", "Save", "Pause", "Rewind", "Ninguno"};
    private static final int DIALOG_THEME = android.R.style.Theme_Material_Dialog_Alert;

    private final Activity activity;
    private final Game game;
    private final TouchSettings settings;
    private final TouchControlsView controls;
    private final InGameMenu menu;
    private final LayoutEditorPanel editor;
    private final Vibrator vibrator;
    private String editingKey;

    public GameOverlay(Activity activity, FrameLayout root, TouchSettings settings, Game game) {
        this.activity = activity;
        this.settings = settings;
        this.game = game;
        vibrator = (Vibrator) activity.getSystemService(Context.VIBRATOR_SERVICE);

        controls = new TouchControlsView(activity);
        controls.setListener(this);
        root.addView(controls, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // The emulator activity uses a legacy theme without Switch/SeekBar styles.
        Context material = new android.view.ContextThemeWrapper(
                activity, android.R.style.Theme_Material_NoActionBar);
        editor = new LayoutEditorPanel(material, controls, this);
        editor.setGrid(settings.getInt(TouchSettings.Number.GRID));
        editor.setVisibility(View.GONE);
        float density = activity.getResources().getDisplayMetrics().density;
        root.addView(editor, new FrameLayout.LayoutParams(
                Math.round(360 * density), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        menu = new InGameMenu(material, this);
        menu.setVisibility(View.GONE);
        root.addView(menu, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        loadEffectiveLayout();
        apply();
    }

    public TouchControlsView controls() {
        return controls;
    }

    /** True while the menu or the editor covers the game. */
    public boolean isOpen() {
        return menu.getVisibility() == View.VISIBLE || isEditing();
    }

    public boolean isEditing() {
        return editingKey != null;
    }

    public boolean usesController() {
        return settings.getBoolean(TouchSettings.Flag.USE_CONTROLLER);
    }

    public void openMenu() {
        if (isOpen()) return;
        game.pauseForOverlay();
        controls.releaseAll();
        menu.setVisibility(View.VISIBLE);
        menu.show(InGameMenu.Tab.CONTROLS);
    }

    public void onBack() {
        if (isEditing()) onDone();
        else if (menu.getVisibility() == View.VISIBLE) onDismiss();
        else openMenu();
    }

    /** Pushes the saved options to the controls. */
    public void apply() {
        controls.configure(
                settings.getBoolean(TouchSettings.Flag.SOFT_STICK),
                settings.getBoolean(TouchSettings.Flag.STICK_TRAIL),
                settings.getBoolean(TouchSettings.Flag.THUMB_SLIDE),
                settings.getInt(TouchSettings.Number.STICK_SENSITIVITY),
                settings.getInt(TouchSettings.Number.MULTITOUCH),
                settings.getInt(TouchSettings.Number.CONTROLS_OPACITY));

        boolean pad = !usesController() || isEditing();
        for (ControlLayout.Spec spec : ControlLayout.specs()) {
            if (spec.kind != ControlLayout.Kind.ACTION) controls.setElementVisible(spec.id, pad);
        }
        List<String> macros = macros();
        for (String id : ControlLayout.MACRO_IDS) {
            controls.setElementVisible(id, pad && macros.contains(id));
        }
        String extra = settings.extraAction();
        controls.setElementVisible(ControlLayout.EXTRA, !TouchSettings.EXTRA_NONE.equals(extra));
        controls.setElementLabel(ControlLayout.EXTRA, extra.toUpperCase(Locale.ROOT));
        controls.setElementVisible(ControlLayout.REWIND, game.isRewindEnabled());
        controls.setElementVisible(ControlLayout.CONTINUE, game.isRewindEnabled());
        for (String id : ControlLayout.TAS_IDS) {
            controls.setElementVisible(id, game.isTasEnabled());
        }
    }

    // ----- Touch controls -----

    @Override
    public void onGameMask(int mask) {
        game.onTouchMask(mask);
    }

    @Override
    public void onAction(String id) {
        if (ControlLayout.MENU.equals(id)) {
            openMenu();
        } else if (ControlLayout.EXTRA.equals(id)) {
            String extra = settings.extraAction();
            if (TouchSettings.EXTRA_LOAD.equals(extra)) game.loadState();
            else if (TouchSettings.EXTRA_SAVE.equals(extra)) game.saveState();
            else if (TouchSettings.EXTRA_PAUSE.equals(extra)) game.togglePause();
            else if (TouchSettings.EXTRA_REWIND.equals(extra)) {
                if (game.isRewindEnabled()) game.onControl(ControlLayout.REWIND);
                else toast("Activa Rewind en el menú.");
            }
        } else {
            game.onControl(id);
        }
    }

    @Override
    public void onPress() {
        if (!settings.getBoolean(TouchSettings.Flag.VIBRATE)) return;
        int motor = settings.getInt(TouchSettings.Number.VIBRATION_MOTOR);
        int power = settings.getInt(TouchSettings.Number.VIBRATION_POWER);
        if (motor == 2) {
            controls.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            return;
        }
        if (vibrator == null || !vibrator.hasVibrator()) return;
        if (motor == 0 && vibrator.hasAmplitudeControl()) {
            vibrator.vibrate(VibrationEffect.createOneShot(18, Math.max(1, power * 255 / 100)));
        } else {
            vibrator.vibrate(VibrationEffect.createOneShot(
                    Math.max(5, power / 4), VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }

    @Override
    public void onEditChanged() {
        editor.sync();
    }

    // ----- Menu -----

    @Override
    public void onDismiss() {
        menu.setVisibility(View.GONE);
        game.resumeFromOverlay();
    }

    @Override
    public void onMinimize() {
        game.minimize();
    }

    @Override
    public void onExit() {
        game.exit();
    }

    @Override
    public void fill(InGameMenu view, InGameMenu.Tab tab) {
        if (tab == InGameMenu.Tab.CONTROLS) fillControls();
        else if (tab == InGameMenu.Tab.DISPLAY) fillDisplay();
        else fillMoveList();
    }

    private void fillControls() {
        toggle("Usar controlador", TouchSettings.Flag.USE_CONTROLLER);
        menu.header("MAPPING");
        menu.action("Controles: Táctil", null, this::askEditTarget);
        menu.action("Software Macro", macroSummary(), this::pickMacro);
        menu.action("Jugador", "P" + game.player(), () -> {
            game.setPlayer(game.player() == 1 ? 2 : 1);
            menu.refresh();
        });
        menu.header("PARTIDA");
        menu.toggle("Rewind", game.isRewindEnabled(), value -> {
            game.setRewindEnabled(value);
            apply();
        });
        menu.toggle("TAS Buttons", game.isTasEnabled(), value -> {
            game.setTasEnabled(value);
            apply();
        });
        menu.action("Guardar estado", null, game::saveState);
        menu.action("Cargar estado", null, game::loadState);
        menu.header("TOUCH");
        toggle("Vibrar", TouchSettings.Flag.VIBRATE);
        choosePercent("Vibration Power", TouchSettings.Number.VIBRATION_POWER);
        chooseIndex("Vibration Motor", TouchSettings.Number.VIBRATION_MOTOR, MOTORS);
        toggle("Palo Suave", TouchSettings.Flag.SOFT_STICK);
        toggle("Stick Trail", TouchSettings.Flag.STICK_TRAIL);
        toggle("Thumb Slide", TouchSettings.Flag.THUMB_SLIDE);
        int sensitivity = settings.getInt(TouchSettings.Number.STICK_SENSITIVITY);
        String[] levels = {"Stick 1", "Stick 2", "Stick 3", "Stick 4", "Stick 5"};
        menu.action("Sensibilidad del Stick", "Stick " + sensitivity, () ->
                choose("Sensibilidad del Stick", levels, sensitivity - 1, which ->
                        settings.setInt(TouchSettings.Number.STICK_SENSITIVITY, which + 1)));
        chooseIndex("Buttons Multitouch", TouchSettings.Number.MULTITOUCH, MULTITOUCH);
        int extra = Math.max(0, Arrays.asList(EXTRA_IDS).indexOf(settings.extraAction()));
        menu.action("Extra Button", EXTRA_NAMES[extra], () ->
                choose("Extra Button", EXTRA_NAMES, extra, which ->
                        settings.setExtraAction(EXTRA_IDS[which])));
    }

    private void fillDisplay() {
        menu.header("PANTALLA");
        chooseIndex("Tamaño de imagen", TouchSettings.Number.SCREEN_MODE, SCREEN_MODES);
        toggle("Suavizado", TouchSettings.Flag.SMOOTH_VIDEO);
        choosePercent("Opacidad de controles", TouchSettings.Number.CONTROLS_OPACITY);
        toggle("Mensajes en pantalla", TouchSettings.Flag.SHOW_MESSAGES);
    }

    private void fillMoveList() {
        String key = "moves_" + game.gameId();
        String moves = settings.getString(key, "");
        menu.header("MOVE LIST • " + game.gameId().toUpperCase(Locale.ROOT));
        menu.action("Editar / pegar lista", null, () -> editMoves(key));
        menu.paragraph(moves.isEmpty()
                ? "Todavía no hay movimientos guardados para este juego." : moves);
    }

    private void editMoves(String key) {
        EditText input = new EditText(new android.view.ContextThemeWrapper(activity, DIALOG_THEME));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(5);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setText(settings.getString(key, ""));
        dialog().setTitle("Move List")
                .setView(input)
                .setPositiveButton("Guardar", (d, which) -> {
                    settings.setString(key, input.getText().toString().trim());
                    menu.refresh();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void toggle(String title, TouchSettings.Flag flag) {
        menu.toggle(title, settings.getBoolean(flag), value -> {
            settings.setBoolean(flag, value);
            changed();
        });
    }

    private void chooseIndex(String title, TouchSettings.Number number, String[] names) {
        int current = Math.max(0, Math.min(names.length - 1, settings.getInt(number)));
        menu.action(title, names[current], () ->
                choose(title, names, current, which -> settings.setInt(number, which)));
    }

    private void choosePercent(String title, TouchSettings.Number number) {
        int current = settings.getInt(number);
        String[] names = new String[10];
        for (int i = 0; i < names.length; i++) names[i] = (i + 1) * 10 + "%";
        menu.action(title, current + "%", () ->
                choose(title, names, current / 10 - 1, which ->
                        settings.setInt(number, (which + 1) * 10)));
    }

    private interface Choice {
        void pick(int which);
    }

    private void choose(String title, String[] names, int current, Choice choice) {
        dialog().setTitle(title)
                .setSingleChoiceItems(names, current, (d, which) -> {
                    choice.pick(which);
                    d.dismiss();
                    changed();
                    menu.refresh();
                })
                .show();
    }

    private void changed() {
        apply();
        game.onDisplayChanged();
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(activity, DIALOG_THEME);
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }

    // ----- Software macros -----

    private List<String> macros() {
        List<String> result = new ArrayList<>();
        for (String id : settings.getString(MACROS_KEY, "").split(",")) {
            if (!id.isEmpty()) result.add(id);
        }
        return result;
    }

    private String macroSummary() {
        String stored = String.join(" ", macros()).toUpperCase(Locale.ROOT);
        return stored.isEmpty() ? null : stored;
    }

    private void pickMacro() {
        List<String> active = macros();
        String[] names = new String[ControlLayout.MACRO_IDS.length];
        for (int i = 0; i < names.length; i++) {
            String id = ControlLayout.MACRO_IDS[i];
            names[i] = id.toUpperCase(Locale.ROOT) + (active.contains(id) ? "   ✓" : "");
        }
        dialog().setTitle("Software Macro")
                .setItems(names, (d, which) -> {
                    String id = ControlLayout.MACRO_IDS[which];
                    if (!active.remove(id)) active.add(id);
                    settings.setString(MACROS_KEY, String.join(",", active));
                    apply();
                    menu.refresh();
                })
                .setNeutralButton("Borrar", (d, which) -> {
                    settings.remove(MACROS_KEY);
                    apply();
                    menu.refresh();
                })
                .show();
    }

    // ----- Layout editor -----

    private String systemKey() {
        return "layout_system_" + game.systemType();
    }

    private String gameKey() {
        return "layout_game_" + game.gameId();
    }

    private void loadEffectiveLayout() {
        String key = settings.contains(gameKey()) ? gameKey() : systemKey();
        controls.getControlLayout().load(settings.getString(key, null));
        controls.invalidate();
    }

    private void askEditTarget() {
        AlertDialog.Builder builder = dialog()
                .setTitle("Editar diseño")
                .setMessage("Editar diseño para:")
                .setNegativeButton("NEO GEO " + game.systemType().toUpperCase(Locale.ROOT),
                        (d, which) -> startEditing(systemKey()))
                .setPositiveButton("SOLO " + game.gameId().toUpperCase(Locale.ROOT),
                        (d, which) -> startEditing(gameKey()));
        if (settings.contains(gameKey())) {
            builder.setNeutralButton("Quitar el del juego", (d, which) -> {
                settings.remove(gameKey());
                loadEffectiveLayout();
                toast("Este juego vuelve a usar el diseño general.");
            });
        }
        builder.show();
    }

    private void startEditing(String key) {
        editingKey = key;
        menu.setVisibility(View.GONE);
        game.setHudVisible(false);
        controls.getControlLayout().load(settings.getString(key,
                settings.getString(systemKey(), null)));
        controls.setEditing(true);
        apply();
        editor.setTranslationX(0);
        editor.setTranslationY(0);
        editor.setVisibility(View.VISIBLE);
        editor.sync();
    }

    @Override
    public void onGridChanged(int grid) {
        settings.setInt(TouchSettings.Number.GRID, grid);
    }

    @Override
    public void onDone() {
        if (editingKey == null) return;
        settings.setString(editingKey, controls.getControlLayout().serialize());
        if (editingKey.equals(systemKey()) && settings.contains(gameKey())) {
            toast("Guardado. Este juego sigue usando su propio diseño.");
        }
        editingKey = null;
        editor.setVisibility(View.GONE);
        controls.setEditing(false);
        loadEffectiveLayout();
        apply();
        game.setHudVisible(true);
        game.resumeFromOverlay();
    }
}
