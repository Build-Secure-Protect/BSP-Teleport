package com.mrgregles.bsp_teleport.api.event;

import java.util.function.Function;

/** Holds the mod's factory for {@link HeldMove}s; set once by the mod. */
final class HeldMoveFactory {
    /** A hold that was never live: the event was not posted by BSP Teleport, or the mod is not set up. */
    static final HeldMove DEAD = new HeldMove() {
        @Override
        public boolean resume() {
            return false;
        }

        @Override
        public void drop() {
        }

        @Override
        public boolean isLive() {
            return false;
        }
    };

    static Function<TeleportStartEvent, HeldMove> factory = e -> DEAD;

    private HeldMoveFactory() {
    }
}
