package com.mrgregles.bsp_teleport.api.event;

import java.util.function.Function;

/** Internal: lets the mod install how {@link TeleportStartEvent#defer()} makes a hold. Other mods never call this. */
public final class HeldMoveSetter {
    private HeldMoveSetter() {
    }

    public static void set(Function<TeleportStartEvent, HeldMove> factory) {
        HeldMoveFactory.factory = factory;
    }
}
