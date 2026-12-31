package com.geolith.app.emu;

/**
 * Native interface for the Geolith emulator and Lithogen ROM converter.
 *
 * The converter must only be called after the selected ZIP archive has passed
 * strict recipe checks first, then a silent CRC-only compatibility retry.
 */
public final class GeolithNative {
    private static volatile boolean loaded;

    private GeolithNative() {
    }

    public static synchronized boolean load() {
        if (loaded) return true;
        try {
            System.loadLibrary("retro");
            System.loadLibrary("geolith_native");
            loaded = true;
            return true;
        } catch (UnsatisfiedLinkError error) {
            return false;
        }
    }

    public static String getLithogenVersion() {
        requireLoaded();
        return nativeGetLithogenVersion();
    }

    public static int getLithogenGameCount() {
        requireLoaded();
        return nativeGetLithogenGameCount();
    }

    /** Returns {set ID, real game title, parent set ID} from Lithogen's catalog. */
    public static String[] getLithogenGameInfo(int index) {
        requireLoaded();
        return nativeGetLithogenGameInfo(index);
    }

    public static int findLithogenGame(String setId) {
        requireLoaded();
        return nativeFindLithogenGame(setId);
    }

    public static String getLithogenParent(String setId) {
        requireLoaded();
        return nativeGetLithogenParent(setId);
    }

    public static int getGeolithApiVersion() {
        requireLoaded();
        return nativeGetGeolithApiVersion();
    }

    public static String getGeolithVersion() {
        requireLoaded();
        return nativeGetGeolithVersion();
    }

    /**
     * Converts a supported Neo Geo ROM ZIP into a separate .NEO file.
     * Lithogen first checks exact CRCs, then quietly retries CRC-only mismatches.
     * Original ZIP data is never modified.
     */
    public static String convertRomZipToNeo(
            int zipFileDescriptor, int[] auxiliaryFileDescriptors,
            String outputPath, String setId) {
        requireLoaded();
        return nativeConvertRomZipToNeo(
                zipFileDescriptor, auxiliaryFileDescriptors, outputPath, setId);
    }

    private static void requireLoaded() {
        if (!load()) {
            throw new IllegalStateException(
                    "Geolith native libraries are not present in this build.");
        }
    }

    private static native String nativeGetLithogenVersion();
    private static native int nativeGetLithogenGameCount();
    private static native String[] nativeGetLithogenGameInfo(int index);
    private static native int nativeFindLithogenGame(String setName);
    private static native String nativeGetLithogenParent(String setName);
    private static native int nativeGetGeolithApiVersion();
    private static native String nativeGetGeolithVersion();
    public static boolean startGame(
            String neoPath, String systemDirectory, String saveDirectory,
            String systemType, String region, int biosFileDescriptor) {
        requireLoaded();
        return nativeStartGame(neoPath, systemDirectory, saveDirectory,
                systemType, region, biosFileDescriptor);
    }

    /**
     * Runs one emulated frame with immutable P1/P2 input snapshots.
     *
     * @return the zero-based index of the frame just executed, or -1 if no game is loaded.
     */
    public static long runFrame(int playerOneMask, int playerTwoMask) {
        if (!loaded) requireLoaded();
        return nativeRunFrame(playerOneMask, playerTwoMask);
    }

    public static int readVideo(int[] pixels) {
        return nativeReadVideo(pixels);
    }

    public static int getVideoWidth() {
        return nativeGetVideoWidth();
    }

    public static int getVideoHeight() {
        return nativeGetVideoHeight();
    }

    public static int readAudio(short[] samples) {
        return nativeReadAudio(samples);
    }

    public static int getAudioSampleRate() {
        return nativeGetAudioSampleRate();
    }

    public static float getFrameRate() {
        return nativeGetFrameRate();
    }

    /** Capture the core state at a controlled emulation-thread boundary. */
    public static byte[] serializeState() {
        if (!loaded) requireLoaded();
        return nativeSerializeState();
    }

    /** Restore a core state at a controlled emulation-thread boundary. */
    public static boolean unserializeState(byte[] state) {
        if (!loaded) requireLoaded();
        if (state == null) return false;
        return nativeUnserializeState(state);
    }

    /** Doubles the emulated 68000 clock; applies within a frame of the running game. */
    public static void setOverclock(boolean enabled) {
        requireLoaded();
        nativeSetOverclock(enabled);
    }

    public static void reset() {
        nativeReset();
    }

    public static String getLastError() {
        return nativeGetLastError();
    }

    public static void stopGame() {
        if (loaded) nativeStopGame();
    }

    private static native String nativeConvertRomZipToNeo(
            int zipFileDescriptor, int[] auxiliaryFileDescriptors,
            String outputPath, String setName);
    private static native boolean nativeStartGame(
            String neoPath, String systemDirectory, String saveDirectory,
            String systemType, String region, int biosFileDescriptor);
    private static native long nativeRunFrame(int playerOneMask, int playerTwoMask);
    private static native void nativeSetOverclock(boolean enabled);
    private static native int nativeReadVideo(int[] pixels);
    private static native int nativeGetVideoWidth();
    private static native int nativeGetVideoHeight();
    private static native int nativeReadAudio(short[] samples);
    private static native int nativeGetAudioSampleRate();
    private static native float nativeGetFrameRate();
    private static native byte[] nativeSerializeState();
    private static native boolean nativeUnserializeState(byte[] state);
    private static native void nativeReset();
    private static native String nativeGetLastError();
    private static native void nativeStopGame();
}
