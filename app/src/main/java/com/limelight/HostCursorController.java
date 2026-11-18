package com.limelight;

import com.limelight.nvstream.input.KeyboardPacket;

/** Sunshine/Apollo expose a host-wide toggle, rather than a cursor visibility query. */
public final class HostCursorController {
    public interface Store {
        boolean isHidden();
        boolean setHidden(boolean hidden);
    }

    public interface Link {
        boolean isSupportedAndConnected();
        void sendKey(short key, byte direction, byte modifiers);
    }

    private boolean hide;
    private final Store store;
    private final Link link;
    private boolean stopped;
    private boolean hidden;
    private boolean restorePending;

    public HostCursorController(boolean hide, Store store, Link link) {
        this.hide = hide;
        this.store = store;
        this.link = link;
    }

    public synchronized void onConnected() {
        if (stopped || !link.isSupportedAndConnected()) {
            return;
        }
        hidden = store.isHidden();
        if (hide != hidden) {
            // Persist before hiding, so a force-stop can be reconciled on reconnect.
            if (hide && !store.setHidden(true)) {
                return;
            }
            toggle();
            hidden = hide;
            if (!hide) {
                store.setHidden(false);
            }
        }
    }

    public synchronized boolean isVisible() {
        return !hidden;
    }

    public synchronized boolean setVisible(boolean visible) {
        if (stopped || !link.isSupportedAndConnected()) {
            return false;
        }
        hide = !visible;
        onConnected();
        return hidden == !visible;
    }

    /** Caller gives the queued key events time to leave before closing the connection. */
    public synchronized boolean onStopping() {
        if (stopped) {
            return false;
        }
        stopped = true;
        if (hidden && link.isSupportedAndConnected()) {
            toggle();
            hidden = false;
            restorePending = true;
            return true;
        }
        return false;
    }

    public synchronized void onRestoreSent() {
        if (restorePending) {
            store.setHidden(false);
            restorePending = false;
        }
    }

    public synchronized void onConnectionLost() {
        // The host may still have its cursor hidden. Keep the per-PC record for
        // the next stream; never inject a restoration shortcut into a dead link.
        stopped = true;
        restorePending = false;
    }

    private void toggle() {
        short[] keys = { 0xA2, 0xA4, 0xA0, 0x4E }; // left Ctrl, Alt, Shift, N
        byte[] masks = { KeyboardPacket.MODIFIER_CTRL, KeyboardPacket.MODIFIER_ALT,
                KeyboardPacket.MODIFIER_SHIFT, 0 };
        byte modifiers = 0;
        for (int i = 0; i < keys.length; i++) {
            link.sendKey(keys[i], KeyboardPacket.KEY_DOWN, modifiers);
            modifiers |= masks[i];
        }
        for (int i = keys.length - 1; i >= 0; i--) {
            modifiers &= (byte) ~masks[i];
            link.sendKey(keys[i], KeyboardPacket.KEY_UP, modifiers);
        }
    }
}
