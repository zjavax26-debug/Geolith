package com.geolith.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import com.geolith.app.emu.GeolithActivity;

/**
 * Procedural NeoLith menu sounds, written directly as PCM to an AudioTrack.
 *
 * <p>No WAV files are generated or decoded. Playback runs on a dedicated
 * background thread, uses the GAME audio usage (the system media-volume
 * stream), and keeps the click/tick samples in memory.
 */
final class NeoLithSounds {
    private static final String TAG = "NeoLithSounds";

    static final String PREF_ENABLED = "neolith_menu_sounds_enabled";
    static final String PREF_VOLUME = "neolith_menu_sounds_volume";

    private final SharedPreferences preferences;
    private final short[] clickSamples;
    private final short[] tickSamples;
    private final HandlerThread audioThread;
    private final Handler audioHandler;

    private volatile AudioTrack audioTrack;
    private volatile String outputStatus = "STARTING";
    private volatile boolean enabled;
    private volatile int volumePercent;
    private volatile boolean released;

    NeoLithSounds(Context context) {
        Context appContext = context.getApplicationContext();
        preferences = appContext.getSharedPreferences(
                GeolithActivity.PREFS_NAME, Context.MODE_PRIVATE);
        enabled = preferences.getBoolean(PREF_ENABLED, true);
        volumePercent = preferences.getInt(PREF_VOLUME, 100);

        // Render the very short samples once. They are reused for every tap.
        clickSamples = NeoLithSynth.render(NeoLithSynth.Kind.CLICK, 1f);
        tickSamples = NeoLithSynth.render(NeoLithSynth.Kind.TICK, 1f);

        audioThread = new HandlerThread("NeoLith-AudioTrack");
        audioThread.start();
        audioHandler = new Handler(audioThread.getLooper());
        audioHandler.post(this::initializeOutput);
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
        return audioTrack != null
                && audioTrack.getState() == AudioTrack.STATE_INITIALIZED;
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
        if (released || !enabled || volumePercent <= 0) return;

        final short[] samples = kind == NeoLithSynth.Kind.TICK
                ? tickSamples : clickSamples;
        final float volume = volumePercent / 100f;

        // AudioTrack writes can block while its small output buffer drains;
        // never perform them on the Android UI thread.
        audioHandler.post(() -> playOnAudioThread(samples, volume));
    }

    void release() {
        if (released) return;
        released = true;
        audioHandler.post(() -> {
            AudioTrack current = audioTrack;
            audioTrack = null;
            if (current != null) {
                try {
                    if (current.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
                        current.pause();
                    }
                    current.flush();
                } catch (RuntimeException exception) {
                    Log.w(TAG, "Could not stop the audio output cleanly.", exception);
                } finally {
                    current.release();
                }
            }
            outputStatus = "RELEASED";
            audioThread.quitSafely();
        });
    }

    private void initializeOutput() {
        AudioTrack created = null;
        try {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    // Route SFX through the media/game volume, not the
                    // device's optional touch/system-sounds volume.
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            AudioFormat format = new AudioFormat.Builder()
                    .setSampleRate(NeoLithSynth.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build();

            int minimumBuffer = AudioTrack.getMinBufferSize(
                    NeoLithSynth.SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (minimumBuffer <= 0) {
                throw new IllegalStateException(
                        "AudioTrack.getMinBufferSize returned " + minimumBuffer);
            }

            created = new AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(Math.max(minimumBuffer, 4096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();

            if (created.getState() != AudioTrack.STATE_INITIALIZED) {
                throw new IllegalStateException(
                        "AudioTrack state is " + created.getState());
            }

            audioTrack = created;
            outputStatus = "READY (GAME/MEDIA VOLUME)";
            Log.i(TAG, "Procedural PCM audio output initialized.");
        } catch (RuntimeException exception) {
            if (created != null) created.release();
            audioTrack = null;
            outputStatus = "UNAVAILABLE: " + exception.getClass().getSimpleName()
                    + (exception.getMessage() == null ? "" : " - " + exception.getMessage());
            Log.e(TAG, "Could not initialize NeoLith audio output.", exception);
        }
    }

    private void playOnAudioThread(short[] samples, float volume) {
        AudioTrack current = audioTrack;
        if (current == null || current.getState() != AudioTrack.STATE_INITIALIZED) {
            Log.w(TAG, "Sound requested while audio output is not ready: " + outputStatus);
            return;
        }

        try {
            current.setVolume(volume);
            if (current.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                current.play();
            }

            int offset = 0;
            while (offset < samples.length) {
                int written = current.write(
                        samples, offset, samples.length - offset, AudioTrack.WRITE_BLOCKING);
                if (written < 0) {
                    throw new IllegalStateException("AudioTrack.write returned " + written);
                }
                if (written == 0) {
                    throw new IllegalStateException("AudioTrack.write returned zero samples");
                }
                offset += written;
            }
        } catch (RuntimeException exception) {
            outputStatus = "PLAYBACK ERROR: " + exception.getClass().getSimpleName()
                    + (exception.getMessage() == null ? "" : " - " + exception.getMessage());
            Log.e(TAG, "NeoLith PCM playback failed.", exception);
        }
    }
}
