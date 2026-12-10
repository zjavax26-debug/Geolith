package com.geolith.app.emu;

/** Engine-neutral frame/input interface consumed by the common combo controller. */
public interface NeoGeoRuntimeBackend {
    String getEngineId();
    String getGameId();
    double getFrameRateHz();
    long getEmulatedFrame();
    /** Returns physical and touch controls only, excluding programmatic combo output. */
    int getPhysicalButtons(int player);
    /** Applies the macro state for the next emulated frame. */
    void setPlaybackButtons(int player, int buttons);
}
