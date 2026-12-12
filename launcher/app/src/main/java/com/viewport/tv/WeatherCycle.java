package com.viewport.tv;

/** Counts completed automatic gallery changes. Manual visits have no return deadline. */
final class WeatherCycle {
    private final int every;
    private final long duration;
    private int changes;

    WeatherCycle(int every, int pictures, int seconds) {
        this.every = every;
        duration = pictures * seconds * 1000L;
    }

    /** A missed visit starts another full interval so an absent provider is not polled on every picture. */
    boolean changed() {
        if (++changes < every) return false;
        reset();
        return true;
    }

    void reset() {
        changes = 0;
    }

    long stayMillis(boolean automatic) {
        return automatic ? duration : 0;
    }
}
