package com.limelight.ui;

/** Stable persisted IDs; the existing trackpad preference remains the legacy default. */
public enum TouchMode {
    MULTI_TOUCH, DIRECT, TRACKPAD, TRACKPAD_NATURAL, DISABLED, DIRECT_SWAPPED;

    public boolean isTrackpad() {
        return this == TRACKPAD || this == TRACKPAD_NATURAL;
    }

    public static TouchMode read(String saved, boolean trackpad) {
        if (saved != null) {
            try {
                return valueOf(saved);
            } catch (IllegalArgumentException ignored) {
                // Older clients or restored preferences may contain an unknown mode.
            }
        }
        return trackpad ? TRACKPAD : DIRECT;
    }
}
