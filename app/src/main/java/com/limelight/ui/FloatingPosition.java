package com.limelight.ui;

/** Coordinates are fractions of the usable movement area, independent of screen density. */
public final class FloatingPosition {
    private FloatingPosition() {}

    public static float clamp(float position, float room) {
        return position > 0 ? Math.min(position, Math.max(0, room)) : 0;
    }

    public static float fraction(float position, float room) {
        return room > 0 ? clamp(position, room) / room : 0;
    }

    public static float pixels(float fraction, float room, float fallback) {
        float valid = fraction >= 0 && fraction <= 1 ? fraction : fallback;
        return clamp(valid * room, room);
    }
}
