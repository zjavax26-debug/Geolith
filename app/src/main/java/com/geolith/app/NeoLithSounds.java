package com.geolith.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.util.Base64;
import android.util.Log;

import com.geolith.app.emu.GeolithActivity;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Plays the short menu sample supplied for NeoLith.
 *
 * <p>The source sample is stored as Base64 text in res/raw. It is decoded once
 * to a small PCM WAV in the app cache and loaded into SoundPool. Requests made
 * before SoundPool finishes decoding are queued, so the first tap is not lost.
 */
final class NeoLithSounds {
    private static final String TAG = "NeoLithSounds";
    private static final String CACHE_FILE = "neolith-click-user-v2.wav";

    static final String PREF_ENABLED = "neolith_menu_sounds_enabled";
    static final String PREF_VOLUME = "neolith_menu_sounds_volume";

    private final Object lock = new Object();
    private final SharedPreferences preferences;
    private final ArrayDeque<NeoLithSynth.Kind> pendingSounds = new ArrayDeque<>();

    private volatile SoundPool pool;
    private volatile int soundId;
    private volatile boolean sampleReady;
    private volatile boolean enabled;
    private volatile int volumePercent;
    private volatile boolean released;
    private volatile String outputStatus = "STARTING";

    private int earlySampleId;
    private int earlyLoadStatus;

    NeoLithSounds(Context context) {
        Context appContext = context.getApplicationContext();
        preferences = appContext.getSharedPreferences(
                GeolithActivity.PREFS_NAME, Context.MODE_PRIVATE);
        enabled = preferences.getBoolean(PREF_ENABLED, true);
        volumePercent = preferences.getInt(PREF_VOLUME, 100);
        load(appContext);
    }

    boolean isEnabled() {
        return enabled;
    }

    int volumePercent() {
        return volumePercent;
    }

    String getOutputStatus() {
        return outputStatus;
    }

    boolean isOutputReady() {
        return sampleReady && pool != null;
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
        synchronized (lock) {
            if (released || !enabled || volumePercent <= 0) return;
            if (!sampleReady) {
                // Keep a short queue while SoundPool decodes the imported WAV.
                if (pendingSounds.size() < 12) pendingSounds.addLast(kind);
                return;
            }
        }
        playLoaded(kind);
    }

    void release() {
        SoundPool current;
        synchronized (lock) {
            if (released) return;
            released = true;
            sampleReady = false;
            pendingSounds.clear();
            current = pool;
            pool = null;
            outputStatus = "RELEASED";
        }
        if (current != null) {
            try {
                current.release();
            } catch (RuntimeException exception) {
                Log.w(TAG, "Could not release SoundPool cleanly.", exception);
            }
        }
    }

    private void load(Context context) {
        SoundPool created = null;
        try {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            created = new SoundPool.Builder()
                    .setMaxStreams(8)
                    .setAudioAttributes(attributes)
                    .build();
            pool = created;
            created.setOnLoadCompleteListener(this::onLoadComplete);

            File sample = ensureUserSoundFile(context);
            int loadedId = created.load(sample.getAbsolutePath(), 1);
            if (loadedId == 0) {
                throw new IOException("SoundPool rejected the imported menu sound.");
            }

            int pendingStatus = Integer.MIN_VALUE;
            synchronized (lock) {
                soundId = loadedId;
                if (earlySampleId == loadedId) pendingStatus = earlyLoadStatus;
                earlySampleId = 0;
            }
            outputStatus = "LOADING IMPORTED MENU SOUND";
            if (pendingStatus != Integer.MIN_VALUE) {
                finishSampleLoad(loadedId, pendingStatus);
            }
        } catch (Exception exception) {
            outputStatus = "LOAD ERROR: " + exception.getClass().getSimpleName()
                    + (exception.getMessage() == null ? "" : " - " + exception.getMessage());
            Log.e(TAG, "Could not load the imported NeoLith menu sound.", exception);
            if (created != null) {
                try {
                    created.release();
                } catch (RuntimeException ignored) {
                }
            }
            pool = null;
            synchronized (lock) {
                pendingSounds.clear();
            }
        }
    }

    private void onLoadComplete(SoundPool source, int sampleId, int status) {
        synchronized (lock) {
            if (released || source != pool) return;
            if (soundId == 0) {
                // Defensive handling in case the native load callback wins the
                // race with SoundPool.load() returning its sample id.
                earlySampleId = sampleId;
                earlyLoadStatus = status;
                return;
            }
            if (sampleId != soundId) return;
        }
        finishSampleLoad(sampleId, status);
    }

    private void finishSampleLoad(int sampleId, int status) {
        List<NeoLithSynth.Kind> queued = new ArrayList<>();
        synchronized (lock) {
            if (released || sampleId != soundId) return;
            if (status == 0) {
                sampleReady = true;
                outputStatus = "READY (IMPORTED MENU SOUND)";
                queued.addAll(pendingSounds);
            } else {
                sampleReady = false;
                outputStatus = "SOUND DECODE ERROR (" + status + ")";
                Log.e(TAG, "SoundPool failed to decode the imported sample: " + status);
            }
            pendingSounds.clear();
        }
        for (NeoLithSynth.Kind kind : queued) play(kind);
        Log.i(TAG, outputStatus);
    }

    private void playLoaded(NeoLithSynth.Kind kind) {
        SoundPool current = pool;
        int currentSoundId = soundId;
        if (released || !sampleReady || current == null || currentSoundId == 0) return;

        float volume = Math.max(0, Math.min(100, volumePercent)) / 100f;
        if (kind == NeoLithSynth.Kind.TICK) volume *= 0.68f;
        try {
            int streamId = current.play(currentSoundId, volume, volume, 1, 0, 1f);
            if (streamId == 0) {
                Log.w(TAG, "SoundPool.play returned 0; the sample did not start.");
            }
        } catch (RuntimeException exception) {
            outputStatus = "PLAY ERROR: " + exception.getClass().getSimpleName();
            Log.e(TAG, "Could not play the imported NeoLith menu sound.", exception);
        }
    }

    private File ensureUserSoundFile(Context context) throws IOException {
        File directory = new File(context.getCacheDir(), "neolith-sfx");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create the NeoLith sound cache.");
        }
        File destination = new File(directory, CACHE_FILE);
        if (destination.isFile() && destination.length() > 44) return destination;

        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (InputStream input = context.getResources().openRawResource(
                R.raw.neolith_click_b64)) {
            byte[] buffer = new byte[4096];
            int amount;
            while ((amount = input.read(buffer)) != -1) {
                encoded.write(buffer, 0, amount);
            }
        }

        byte[] wav = Base64.decode(
                new String(encoded.toByteArray(), StandardCharsets.US_ASCII),
                Base64.DEFAULT);
        if (wav.length < 44
                || wav[0] != 'R' || wav[1] != 'I' || wav[2] != 'F' || wav[3] != 'F'
                || wav[8] != 'W' || wav[9] != 'A' || wav[10] != 'V' || wav[11] != 'E') {
            throw new IOException("The bundled menu sound is not a valid PCM WAV.");
        }

        File temporary = new File(directory, CACHE_FILE + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(wav);
            output.flush();
        }
        if (!temporary.renameTo(destination)) {
            if (destination.exists() && !destination.delete()) {
                temporary.delete();
                throw new IOException("Could not replace the cached menu sound.");
            }
            if (!temporary.renameTo(destination)) {
                temporary.delete();
                throw new IOException("Could not save the imported menu sound in cache.");
            }
        }
        return destination;
    }
}
