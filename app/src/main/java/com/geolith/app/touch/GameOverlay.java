package com.geolith.app.touch;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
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

import java.io.IOException;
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
        /** Rewinds for as long as any source holds it. */
        void holdRewind(String source, boolean held);
        boolean isRecording();
        void toggleRecording();
        /** True while this screen is showing a Replay instead of a game. */
        boolean isReplay();
        int player();
        void setPlayer(int player);
        void onTouchMask(int mask);
        void saveState();
        void loadState();
        void togglePause();
        void pauseForOverlay();
        void resumeFromOverlay();
        void onDisplayChanged();
        void setHudVisible(boolean visible);
        void minimize();
        boolean isPictureInPictureSupported();
        /** The running game's CPU clock in percent; 100 is normal. */
        int overclock();
        /** Changes the running game's CPU clock; false when it cannot change now. */
        boolean setOverclock(int percent);
        void exit();
        /** Restarts the emulated machine. */
        void reset();
        /** MVS only: presses the cabinet's test (service) button. */
        void pressService();
        void pickImage();
        GamepadInput gamepad();
    }

    private static final String MACROS_KEY = "touch_macros";
    private static final String[] MOTORS = {"Auto", "Básico", "Sistema"};
    private static final String[] MULTITOUCH = {"Off", "Bajo", "Medio", "Alto"};
    private static final String[] SCREEN_MODES = {"Ajustar", "4:3", "Estirar", "Píxel entero"};
    private static final String[] EXTRA_IDS = {TouchSettings.EXTRA_LOAD, TouchSettings.EXTRA_SAVE,
            TouchSettings.EXTRA_PLAYER, TouchSettings.EXTRA_PAUSE, TouchSettings.EXTRA_REWIND,
            TouchSettings.EXTRA_RECORD, TouchSettings.EXTRA_NONE};
    private static final String[] EXTRA_NAMES =
            {"Load", "Save", "Cambiar J1 / J2", "Pause", "Rewind", "Grabar (REC)", "Ninguno"};
    private static final String[] EFFECTS = {"Ninguno", "Scanlines suaves", "Scanlines"};
    private static final String[] AUTOSAVE_IDS = {TouchSettings.AUTOSAVE_ASK,
            TouchSettings.AUTOSAVE_ALWAYS, TouchSettings.AUTOSAVE_OFF};
    private static final String[] AUTOSAVE_NAMES = {"Preguntar", "Siempre", "No"};
    private static final String BACKGROUND_TARGET_KEY = "display_background_target";
    private static final int DIALOG_THEME = android.R.style.Theme_Material_Dialog_Alert;

    private final Activity activity;
    private final Game game;
    private final TouchSettings settings;
    private final TouchControlsView controls;
    private final InGameMenu menu;
    private final LayoutEditorPanel editor;
    private final Vibrator vibrator;
    private String editingKey;
    private String recordLabel = "REC";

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
        FrameLayout.LayoutParams editorParams = new FrameLayout.LayoutParams(
                Math.round(360 * density), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        editorParams.bottomMargin = Math.round(48 * density);
        root.addView(editor, editorParams);

        menu = new InGameMenu(material, this);
        menu.setVisibility(View.GONE);
        root.addView(menu, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        loadEffectiveLayout();
        InputMappingDialog.loadEffective(settings, game.gamepad(),
                game.systemType(), game.gameId());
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

    public boolean isMenuOpen() {
        return menu.getVisibility() == View.VISIBLE;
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

        List<String> macros = macros();
        controls.setMacroOrder(macros);
        // A Replay plays by itself: only the menu button stays.
        boolean live = !game.isReplay() || isEditing();
        boolean pad = live && (!usesController() || isEditing());
        for (ControlLayout.Spec spec : ControlLayout.specs()) {
            if (spec.kind != ControlLayout.Kind.ACTION) controls.setElementVisible(spec.id, pad);
        }
        for (String id : ControlLayout.MACRO_IDS) {
            controls.setElementVisible(id, pad && macros.contains(id));
        }
        applyExtra(1, ControlLayout.EXTRA, live);
        applyExtra(2, ControlLayout.EXTRA2, live);
        controls.setElementHold(ControlLayout.REWIND, true);
        controls.setElementVisible(ControlLayout.REWIND, live && game.isRewindEnabled());
        controls.setElementVisible(ControlLayout.RECORD,
                live && settings.getBoolean(TouchSettings.Flag.RECORD_BUTTON));
        controls.setElementLabel(ControlLayout.RECORD, recordLabel);
    }

    private void applyExtra(int button, String id, boolean live) {
        String extra = settings.extraAction(button);
        controls.setElementVisible(id, live && !TouchSettings.EXTRA_NONE.equals(extra));
        controls.setElementHold(id,
                TouchSettings.EXTRA_REWIND.equals(extra) && game.isRewindEnabled());
        String label = extra.toUpperCase(Locale.ROOT);
        // The player button shows who is being controlled right now.
        if (TouchSettings.EXTRA_PLAYER.equals(extra)) label = "P" + game.player();
        if (TouchSettings.EXTRA_RECORD.equals(extra)) label = recordLabel;
        controls.setElementLabel(id, label);
    }

    /** "REC" when idle, the elapsed time while recording. */
    public void setRecordLabel(String label) {
        recordLabel = label;
        controls.setElementLabel(ControlLayout.RECORD, label);
        for (int button = 1; button <= 2; button++) {
            if (TouchSettings.EXTRA_RECORD.equals(settings.extraAction(button))) {
                controls.setElementLabel(
                        button == 1 ? ControlLayout.EXTRA : ControlLayout.EXTRA2, label);
            }
        }
    }

    private void runExtra(int button) {
        String extra = settings.extraAction(button);
        if (TouchSettings.EXTRA_LOAD.equals(extra)) game.loadState();
        else if (TouchSettings.EXTRA_SAVE.equals(extra)) game.saveState();
        else if (TouchSettings.EXTRA_PLAYER.equals(extra)) swapPlayer();
        else if (TouchSettings.EXTRA_PAUSE.equals(extra)) game.togglePause();
        else if (TouchSettings.EXTRA_RECORD.equals(extra)) game.toggleRecording();
        // With Rewind on the button is held (see onHold); only "off" gets here.
        else if (TouchSettings.EXTRA_REWIND.equals(extra)) toast("Activa Rewind en System.");
    }

    private void swapPlayer() {
        int before = game.player();
        game.setPlayer(before == 1 ? 2 : 1);
        if (game.player() == before) {
            toast("No se puede cambiar de jugador durante un Replay.");
            return;
        }
        controls.releaseAll();
        apply();
        toast("Ahora controlas al Jugador " + game.player());
    }

    /** A command key of a physical controller. */
    public void onCommand(HardwareMap.Action action) {
        if (action == HardwareMap.Action.MENU) {
            if (isMenuOpen()) onDismiss();
            else openMenu();
            return;
        }
        if (isOpen()) return;
        if (action == HardwareMap.Action.SWAP) swapPlayer();
        else if (action == HardwareMap.Action.REWIND) {
            if (game.isRewindEnabled()) game.holdRewind("pad", true);
            else toast("Activa Rewind en System.");
        } else if (action == HardwareMap.Action.RECORD) game.toggleRecording();
        else if (action == HardwareMap.Action.SAVE) game.saveState();
        else if (action == HardwareMap.Action.LOAD) game.loadState();
        else if (action == HardwareMap.Action.EXIT) {
            dialog().setTitle("¿Salir del juego?")
                    .setPositiveButton("Salir", (d, which) -> game.exit())
                    .setNegativeButton("Cancelar", null)
                    .show();
        }
    }

    public void onCommandReleased(HardwareMap.Action action) {
        if (action == HardwareMap.Action.REWIND) game.holdRewind("pad", false);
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
            runExtra(1);
        } else if (ControlLayout.EXTRA2.equals(id)) {
            runExtra(2);
        } else if (ControlLayout.RECORD.equals(id)) {
            game.toggleRecording();
        }
    }

    @Override
    public void onHold(String id, boolean held) {
        game.holdRewind(id, held);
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
        // Leave the game as the Home button finds it: running, with no menu on top.
        onDismiss();
        game.minimize();
    }

    /** Closes the menu or editor, e.g. before the game shrinks or is replaced. */
    public void closeAll() {
        if (isEditing()) onDone();
        else if (isMenuOpen()) onDismiss();
    }

    /** Another game was loaded into the same screen. */
    public void onGameChanged() {
        controls.releaseAll();
        loadEffectiveLayout();
        InputMappingDialog.loadEffective(settings, game.gamepad(),
                game.systemType(), game.gameId());
        apply();
    }

    @Override
    public void onExit() {
        game.exit();
    }

    @Override
    public void fill(InGameMenu view, InGameMenu.Tab tab) {
        if (tab == InGameMenu.Tab.CONTROLS) fillControls();
        else if (tab == InGameMenu.Tab.DISPLAY) fillDisplay();
        else if (tab == InGameMenu.Tab.SYSTEM) fillSystem();
        else fillMoveList();
    }

    private void fillControls() {
        toggle("Usar controlador", TouchSettings.Flag.USE_CONTROLLER);
        menu.header("MAPPING");
        if (usesController()) {
            menu.action("Controles: Hardware", null, this::mapController);
            return;
        }
        menu.action("Controles: Táctil", null, this::askEditTarget);
        menu.action("Software Macro", macroSummary(), this::pickMacro);
        menu.action("Jugador", "P" + game.player(), () -> {
            swapPlayer();
            menu.refresh();
        });
        menu.header("TOUCH");
        toggle("Vibrar", TouchSettings.Flag.VIBRATE);
        choosePercent("Vibration Power", TouchSettings.Number.VIBRATION_POWER);
        chooseIndex("Vibration Motor", TouchSettings.Number.VIBRATION_MOTOR, MOTORS);
        toggle("Palo Suave", TouchSettings.Flag.SOFT_STICK);
        toggle("Stick Trail", TouchSettings.Flag.STICK_TRAIL);
        toggle("Thumb Slide", TouchSettings.Flag.THUMB_SLIDE);
        int style = TouchMath.stickStyle(
                settings.getInt(TouchSettings.Number.STICK_SENSITIVITY));
        // Each tap moves on, so the change is seen on the stick right away.
        menu.action("Sensibilidad del Stick", TouchMath.stickStyleName(style), () -> {
            settings.setInt(TouchSettings.Number.STICK_SENSITIVITY,
                    TouchMath.nextStickStyle(style));
            changed();
            menu.refresh();
        });
        chooseIndex("Buttons Multitouch", TouchSettings.Number.MULTITOUCH, MULTITOUCH);
        chooseExtra("Extra Button", 1);
        chooseExtra("Extra Button2", 2);
    }

    private void chooseExtra(String title, int button) {
        int current = Math.max(0,
                Arrays.asList(EXTRA_IDS).indexOf(settings.extraAction(button)));
        menu.action(title, EXTRA_NAMES[current], () ->
                choose(title, EXTRA_NAMES, current, which ->
                        settings.setExtraAction(button, EXTRA_IDS[which])));
    }

    private void mapController() {
        new InputMappingDialog(activity, settings, game.gamepad(),
                game.systemType(), game.gameId(), menu::refresh).show();
    }

    private void fillDisplay() {
        menu.header("PANTALLA");
        chooseIndex("Escala", TouchSettings.Number.SCREEN_MODE, SCREEN_MODES);
        chooseIndex("Efectos", TouchSettings.Number.EFFECT, EFFECTS);
        toggle("Imagen suavizada", TouchSettings.Flag.SMOOTH_VIDEO);
        toggle("Auto Rotate", TouchSettings.Flag.AUTO_ROTATE);
        toggle("Show Chrono", TouchSettings.Flag.SHOW_CHRONO);
        menu.action("Background", null, this::chooseBackground);
        menu.header("CONTROLES");
        choosePercent("Opacidad de controles", TouchSettings.Number.CONTROLS_OPACITY);
        toggle("Mensajes en pantalla", TouchSettings.Flag.SHOW_MESSAGES);
    }

    private void fillSystem() {
        toggle("Silenciar", TouchSettings.Flag.MUTE);
        toggle("Frame Skip", TouchSettings.Flag.FRAME_SKIP);
        if (game.isPictureInPictureSupported()) {
            toggle("Picture in Picture", TouchSettings.Flag.PICTURE_IN_PICTURE);
        }
        int overclock = game.overclock();
        menu.action("Overclock CPU (solo este juego)",
                TouchSettings.overclockName(overclock), () -> {
            if (game.setOverclock(TouchSettings.nextOverclock(overclock))) {
                menu.refresh();
            } else {
                toast("No se puede cambiar durante un Replay.");
            }
        });
        menu.header("SAVE STATES");
        menu.action("Guardar estado", null, game::saveState);
        menu.action("Cargar estado", null, game::loadState);
        int mode = Math.max(0, Arrays.asList(AUTOSAVE_IDS).indexOf(settings.autoSave()));
        menu.action("Auto-save", AUTOSAVE_NAMES[mode], () ->
                choose("Auto-save", AUTOSAVE_NAMES, mode, which ->
                        settings.setAutoSave(AUTOSAVE_IDS[which])));
        menu.header("REPLAY");
        if (!game.isReplay()) {
            menu.action(game.isRecording() ? "Detener y guardar" : "Grabar ahora",
                    null, () -> {
                onDismiss();
                game.toggleRecording();
            });
        }
        toggle("Grabar al empezar cada partida", TouchSettings.Flag.AUTO_RECORD);
        toggle("Botón REC en pantalla", TouchSettings.Flag.RECORD_BUTTON);
        menu.header("INTERRUPTORES");
        menu.toggle("Rewind (mantener pulsado)", game.isRewindEnabled(), value -> {
            game.setRewindEnabled(value);
            apply();
        });
        if ("mvs".equalsIgnoreCase(game.systemType())) {
            menu.action("Servicio", null, () -> {
                onDismiss();
                game.pressService();
            });
        }
        menu.action("Reiniciar", null, () -> dialog()
                .setTitle("¿Reiniciar el juego?")
                .setMessage("Se perderá el progreso que no esté guardado.")
                .setPositiveButton("Reiniciar", (d, which) -> {
                    onDismiss();
                    game.reset();
                })
                .setNegativeButton("Cancelar", null)
                .show());
    }

    // ----- Background -----

    private void chooseBackground() {
        String gameName = "game-" + game.gameId();
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        names.add("Elegir imagen (todos los juegos)");
        actions.add(() -> pickBackground(BackgroundImages.GENERAL));
        names.add("Elegir imagen (solo " + game.gameId().toUpperCase(Locale.ROOT) + ")");
        actions.add(() -> pickBackground(gameName));
        if (BackgroundImages.exists(activity, BackgroundImages.GENERAL)) {
            names.add("Quitar la general");
            actions.add(() -> removeBackground(BackgroundImages.GENERAL));
        }
        if (BackgroundImages.exists(activity, gameName)) {
            names.add("Quitar la de este juego");
            actions.add(() -> removeBackground(gameName));
        }
        dialog().setTitle("Background — landscape")
                .setItems(names.toArray(new String[0]),
                        (d, which) -> actions.get(which).run())
                .show();
    }

    private void pickBackground(String target) {
        settings.setString(BACKGROUND_TARGET_KEY, target);
        game.pickImage();
    }

    private void removeBackground(String target) {
        BackgroundImages.remove(activity, target);
        game.onDisplayChanged();
    }

    /** The system picker returned an image: let the user frame it. */
    public void onImagePicked(Uri uri) {
        String target = settings.getString(BACKGROUND_TARGET_KEY, BackgroundImages.GENERAL);
        Bitmap image;
        try {
            image = BackgroundImages.decode(activity, uri);
        } catch (IOException | RuntimeException exception) {
            toast("No se pudo abrir esa imagen.");
            return;
        }
        BackgroundFramer framer = new BackgroundFramer(activity, image,
                controls.getWidth() > 0 ? controls.getWidth() : 1612,
                controls.getHeight() > 0 ? controls.getHeight() : 720);
        FrameLayout holder = new FrameLayout(activity);
        holder.addView(framer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL));
        dialog().setTitle("Arrastra y pellizca para encuadrar")
                .setView(holder)
                .setPositiveButton("Guardar", (d, which) -> {
                    try {
                        BackgroundImages.save(activity, target, framer.result());
                        game.onDisplayChanged();
                    } catch (IOException exception) {
                        toast(exception.getMessage());
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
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
            // The Controles tab lists different options with a controller.
            if (flag == TouchSettings.Flag.USE_CONTROLLER) menu.refresh();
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
                    boolean removed = active.remove(id);
                    if (!removed) active.add(id);
                    settings.setString(MACROS_KEY, String.join(",", active));
                    apply();
                    menu.refresh();
                    toast("Macro " + id.toUpperCase(Locale.ROOT)
                            + (removed ? " borrada" : " añadida"));
                })
                .setNeutralButton("Borrar", (d, which) -> {
                    settings.remove(MACROS_KEY);
                    apply();
                    menu.refresh();
                    toast("Macros borradas");
                })
                .show();
    }

    // ----- Layout editor -----

    private String systemKey() {
        return "layout2_system_" + game.systemType();
    }

    private String gameKey() {
        return "layout2_game_" + game.gameId();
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
        // The game keeps running behind the grid.
        game.resumeFromOverlay();
        toast("Toca botones para seleccionarlos y arrástralos para moverlos.");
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
