package com.mrgregles.bsp_teleport.api.event;

/**
 * A move a listener held with {@link TeleportStartEvent#defer()} (API 3), for example to ask the player first. It lives
 * {@value #HOLD_SECONDS} seconds at most. Call its methods on the server thread, after the event has returned.
 */
public interface HeldMove {
    /** How long a held move waits for {@link #resume()} or {@link #drop()}. */
    int HOLD_SECONDS = 30;

    /**
     * Carries the move on: it runs again from the start, every check included, and posts {@link TeleportStartEvent}
     * again with {@link TeleportStartEvent#resumed()} set. A later check can still refuse it, with its own message.
     * Returns false, doing nothing, when the hold is no longer live.
     */
    boolean resume();

    /** Ends the hold without moving the player. Nothing was charged. Does nothing when the hold is no longer live. */
    void drop();

    /**
     * True until the move is resumed or dropped, the hold runs out, a newer move by the same player replaces it, or
     * the player leaves (logs out, dies). A screen shown for the hold should close once this turns false.
     */
    boolean isLive();
}
