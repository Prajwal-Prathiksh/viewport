package com.viewport.tv;

/**
 * A single moving focus on a fixed row. The main thread tracks position in slots, including through wraparound,
 * so reversing a held direction preserves velocity and never sends focus across the whole screen.
 */
final class DockFocus {
    private static final float RATE = 26f; // 90% of a step in 150 ms
    private static final int FADE_OUT = 100, DWELL = 140, FADE_IN = 150;
    private final int count;
    private int goal;
    private float position, velocity, outgoing;
    private long last, changed;
    private boolean moving;
    private int label;
    private float opacity = 1;

    DockFocus(int count, int selected) {
        this.count = count;
        position = goal = label = selected;
    }

    int selected() {
        return Math.floorMod(goal, count);
    }

    float position() {
        return position;
    }

    int label() {
        return label;
    }

    float opacity() {
        return opacity;
    }

    /** Selection is immediate for OK. Only the outline and the caption lag the key. */
    void move(int direction, long now) {
        advance(now);
        goal += direction;
        last = changed = now;
        outgoing = opacity;
        moving = true;
    }

    /** Integrate the critically damped spring exactly, even when a key lands between display frames. */
    boolean advance(long now) {
        if (!moving) return false;
        float dt = (now - last) * .001f;
        last = now;
        float error = position - goal;
        float b = velocity + RATE * error;
        float decay = (float) Math.exp(-RATE * dt);
        position = goal + (error + b * dt) * decay;
        velocity = (velocity - RATE * b * dt) * decay;

        // Leave intermediate names invisible during the remote's 110 ms repeats.
        long age = now - changed;
        if (age < DWELL) {
            opacity = outgoing * (1 - smooth(age / (float) FADE_OUT));
        } else {
            label = selected();
            opacity = smooth((age - DWELL) / (float) FADE_IN);
        }
        if (opacity == 1 && Math.abs(position - goal) < .001f && Math.abs(velocity) < .025f) {
            position = goal = selected();
            velocity = 0;
            moving = false;
        }
        return moving;
    }

    private static float smooth(float t) {
        t = Math.min(1, t);
        return t * t * (3 - 2 * t);
    }
}
