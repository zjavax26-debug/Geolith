package com.geolith.app.touch;

import android.content.SharedPreferences;

/** In-game control and display options, saved as soon as they change. */
public final class TouchSettings {
    public static final String EXTRA_LOAD = "load";
    public static final String EXTRA_SAVE = "save";
    public static final String EXTRA_PAUSE = "pause";
    public static final String EXTRA_REWIND = "rewind";
    public static final String EXTRA_RECORD = "record";
    public static final String EXTRA_PLAYER = "player";
    public static final String EXTRA_NONE = "none";
    public static final String AUTOSAVE_ASK = "ask";
    public static final String AUTOSAVE_ALWAYS = "always";
    public static final String AUTOSAVE_OFF = "off";

    private final SharedPreferences preferences;

    public TouchSettings(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    public boolean getBoolean(Flag flag) {
        return preferences.getBoolean(flag.key, flag.fallback);
    }

    public void setBoolean(Flag flag, boolean value) {
        preferences.edit().putBoolean(flag.key, value).apply();
    }

    public int getInt(Number number) {
        return preferences.getInt(number.key, number.fallback);
    }

    public void setInt(Number number, int value) {
        preferences.edit().putInt(number.key, value).apply();
    }

    public String getString(String key, String fallback) {
        return preferences.getString(key, fallback);
    }

    public void setString(String key, String value) {
        preferences.edit().putString(key, value).apply();
    }

    public void remove(String key) {
        preferences.edit().remove(key).apply();
    }

    public boolean contains(String key) {
        return preferences.contains(key);
    }

    /** Action of the first (1) or second (2) extra button. */
    public String extraAction(int button) {
        return getString(extraKey(button), button == 1 ? EXTRA_LOAD : EXTRA_NONE);
    }

    public void setExtraAction(int button, String action) {
        setString(extraKey(button), action);
    }

    private static String extraKey(int button) {
        return button == 1 ? "touch_extra_button" : "touch_extra_button2";
    }

    /** CPU clock levels, in percent of the console's 68000 clock. */
    private static final int[] OVERCLOCK_LEVELS = {100, 125, 150, 175, 200};

    /** The level after this one: 100% to 200%, then 100% again. */
    public static int nextOverclock(int percent) {
        for (int level : OVERCLOCK_LEVELS) {
            if (level > percent) return level;
        }
        return OVERCLOCK_LEVELS[0];
    }

    public static String overclockName(int percent) {
        return percent <= OVERCLOCK_LEVELS[0] ? "Apagado" : percent + "%";
    }

    /** CPU overclock is remembered for each game separately. */
    public int overclock(String gameId) {
        String key = "system_overclock_percent_" + gameId;
        if (preferences.contains(key)) return preferences.getInt(key, 100);
        // The former on/off switch meant double speed.
        return preferences.getBoolean("system_overclock_" + gameId, false) ? 200 : 100;
    }

    public void setOverclock(String gameId, int percent) {
        preferences.edit().putInt("system_overclock_percent_" + gameId, percent).apply();
    }

    public String autoSave() {
        return getString("system_autosave", AUTOSAVE_ASK);
    }

    public void setAutoSave(String mode) {
        setString("system_autosave", mode);
    }

    public enum Flag {
        USE_CONTROLLER("touch_use_controller", false),
        VIBRATE("touch_vibrate", false),
        SOFT_STICK("touch_soft_stick", true),
        STICK_TRAIL("touch_stick_trail", false),
        THUMB_SLIDE("touch_thumb_slide", false),
        SMOOTH_VIDEO("display_smooth", false),
        SHOW_MESSAGES("display_messages", true),
        AUTO_ROTATE("display_auto_rotate", false),
        SHOW_CHRONO("display_chrono", false),
        MUTE("system_mute", false),
        FRAME_SKIP("system_frame_skip", true),
        PICTURE_IN_PICTURE("system_picture_in_picture", false),
        AUTO_RECORD("replay_auto_record", false),
        RECORD_BUTTON("replay_record_button", true);

        final String key;
        final boolean fallback;

        Flag(String key, boolean fallback) {
            this.key = key;
            this.fallback = fallback;
        }
    }

    public enum Number {
        VIBRATION_POWER("touch_vibration_power", 90),
        VIBRATION_MOTOR("touch_vibration_motor", 0),
        STICK_SENSITIVITY("touch_stick_sensitivity", 4),
        MULTITOUCH("touch_multitouch", 0),
        GRID("touch_editor_grid", 30),
        SCREEN_MODE("display_screen_mode", 0),
        EFFECT("display_effect", 0),
        CONTROLS_OPACITY("display_controls_opacity", 100);

        final String key;
        final int fallback;

        Number(String key, int fallback) {
            this.key = key;
            this.fallback = fallback;
        }
    }
}
