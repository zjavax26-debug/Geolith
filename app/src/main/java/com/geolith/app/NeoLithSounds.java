package com.geolith.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.SoundPool;

import com.geolith.app.emu.GeolithActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Button sounds for the NeoLith theme (SoundPool, so playback is immediate and
 * presses can overlap).
 *
 * <p>By default the sounds are synthesized by {@link NeoLithSynth}: nothing is
 * shipped in the APK. If the app contains a raw resource called
 * {@code neolith_click} (and optionally {@code neolith_tick}), that file is used
 * instead, so you can drop in your own sample without touching the code.
 *
 * <p>Sounds use the "sonification" usage, so Android mutes them in silent mode
 * and the user can turn them off from NeoLith's AUDIO OPTIONS menu.
 */
final class NeoLithSounds {
    static final String PREF_ENABLED = "neolith_menu_sounds_enabled";
    static final String PREF_VOLUME = "neolith_menu_sounds_volume";

    private static final String SOUND_DIR = "neolith-sfx";
    // Bump when NeoLithSynth changes so cached WAV files are regenerated.
    private static final String SOUND_VERSION = "v1";

    private final Context context;
    private final SharedPreferences preferences;
    private SoundPool pool;
    private int clickId;
    private int tickId;
    // Sample ids SoundPool has finished decoding. Filled from its own thread,
    // possibly before load() has stored the ids above, hence a set of ids.
    private final Set<Integer> ready = Collections.synchronizedSet(new HashSet<>());
    private volatile boolean enabled;
    private volatile int volumePercent;

    NeoLithSounds(Context context) {
        this.context = context.getApplicationContext();
        this.preferences = this.context.getSharedPreferences(
                GeolithActivity.PREFS_NAME, Context.MODE_PRIVATE);
        this.enabled = preferences.getBoolean(PREF_ENABLED, true);
        this.volumePercent = preferences.getInt(PREF_VOLUME, 100);
        load();
    }

    boolean isEnabled() {
        return enabled;
    }

    int volumePercent() {
        return volumePercent;
    }

    void setEnabled(boolean value) {
        enabled = value;
        preferences.edit().putBoolean(PREF_ENABLED, value).apply();
    }

    void setVolumePercent(int percent) {
        volumePercent = Math.max(0, Math.min(100, percent));
        preferences.edit().putInt(PREF_VOLUME, volumePercent).apply();
    }

    void play(NeoLithSynth.Kind kind) {
        SoundPool current = pool;
        if (current == null || !enabled || volumePercent <= 0) return;
        float volume = volumePercent / 100f;
        boolean clickReady = ready.contains(clickId);
        if (kind == NeoLithSynth.Kind.TICK) {
            if (ready.contains(tickId)) current.play(tickId, volume, volume, 1, 0, 1f);
            else if (clickReady) current.play(clickId, volume * 0.6f, volume * 0.6f, 1, 0, 1f);
        } else if (clickReady) {
            current.play(clickId, volume, volume, 1, 0, 1f);
        }
    }

    void release() {
        SoundPool current = pool;
        pool = null;
        ready.clear();
        if (current != null) current.release();
    }

    private void load() {
        try {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            SoundPool created = new SoundPool.Builder()
                    .setMaxStreams(4)
                    .setAudioAttributes(attributes)
                    .build();
            created.setOnLoadCompleteListener((soundPool, sampleId, status) -> {
                if (status == 0) ready.add(sampleId);
            });
            pool = created;

            clickId = loadSound(created, "neolith_click", NeoLithSynth.Kind.CLICK);
            tickId = loadSound(created, "neolith_tick", NeoLithSynth.Kind.TICK);
        } catch (RuntimeException | IOException exception) {
            // Sounds are decoration: if anything fails the menu stays silent.
            release();
        }
    }

    private int loadSound(SoundPool target, String rawName, NeoLithSynth.Kind kind)
            throws IOException {
        int resourceId = context.getResources().getIdentifier(
                rawName, "raw", context.getPackageName());
        if (resourceId != 0) {
            return target.load(context, resourceId, 1);
        }
        File directory = new File(context.getCacheDir(), SOUND_DIR);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create " + directory);
        }
        File file = new File(directory, kind.name().toLowerCase(java.util.Locale.ROOT)
                + "-" + SOUND_VERSION + ".wav");
        if (!file.isFile() || file.length() < 64) {
            byte[] wav = NeoLithSynth.toWav(NeoLithSynth.render(kind, 1f),
                    NeoLithSynth.SAMPLE_RATE);
            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(wav);
            }
        }
        return target.load(file.getAbsolutePath(), 1);
    }
}
