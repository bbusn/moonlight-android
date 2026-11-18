package com.limelight;

import com.limelight.nvstream.input.KeyboardPacket;

/** Ordered key presses and reverse releases keep synthetic modifiers off the host. */
public final class HostShortcuts {
    private HostShortcuts() {}

    public static void taskManager(HostCursorController.Link link, boolean nativeShortcut) {
        if (nativeShortcut) {
            send(link, new short[] {0xA2, 0xA4, 0xA0, 0x54});
        } else {
            send(link, new short[] {0xA2, 0xA0, 0x1B});
        }
    }

    public static void send(HostCursorController.Link link, short[] keys) {
        byte modifiers = 0;
        for (short key : keys) {
            link.sendKey(key, KeyboardPacket.KEY_DOWN, modifiers);
            modifiers |= mask(key);
        }
        for (int i = keys.length - 1; i >= 0; i--) {
            modifiers &= (byte) ~mask(keys[i]);
            link.sendKey(keys[i], KeyboardPacket.KEY_UP, modifiers);
        }
    }

    private static byte mask(short key) {
        switch (key) {
            case 0xA2: return KeyboardPacket.MODIFIER_CTRL;
            case 0xA4: return KeyboardPacket.MODIFIER_ALT;
            case 0xA0: return KeyboardPacket.MODIFIER_SHIFT;
            default: return 0;
        }
    }
}
