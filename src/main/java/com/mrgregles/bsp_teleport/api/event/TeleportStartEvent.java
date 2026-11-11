package com.mrgregles.bsp_teleport.api.event;

import com.mrgregles.bsp_teleport.api.Destination;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

import javax.annotation.Nullable;

/**
 * Fired on the Forge bus (server thread) when a player asks for a teleport, after the cooldown and region checks and
 * before the warm-up. Cancel it to refuse; set {@link #setReason} to tell the player why (a plain sentence). Or hold
 * the move with {@link #defer()} and carry it on later (API 3).
 *
 * <p>Forced moves through {@code BspTeleportApi} do not fire this, nor do admin moves, the access bounce, Region
 * Guard's SHUTDOWN trigger or BSP-Core's Recall.
 */
@Cancelable
public class TeleportStartEvent extends Event {
    private final ServerPlayer player;
    private final Destination destination;
    private final String kind;
    private final String cause;
    private final boolean resumed;
    private String reason = "";
    @Nullable
    private HeldMove held;

    public TeleportStartEvent(ServerPlayer player, Destination destination, String kind) {
        this(player, destination, kind, "", false);
    }

    /** @since API 3 */
    public TeleportStartEvent(ServerPlayer player, Destination destination, String kind, String cause, boolean resumed) {
        this.player = player;
        this.destination = destination;
        this.kind = kind;
        this.cause = cause;
        this.resumed = resumed;
    }

    public ServerPlayer player() {
        return player;
    }

    public Destination destination() {
        return destination;
    }

    /**
     * HOME, WARP, SPAWN, BACK, RANDOM, REQUEST, PORTAL (a player stepped into a portal), TEAM, ALLY, REGION (a Region
     * Guard trigger moving the player to another server, API 3) or OTHER.
     */
    public String kind() {
        return kind;
    }

    /** For kind REGION, what fired the trigger: ENTER, EXIT, TIMER or EDGE (walking across a world's border). Empty for every other kind. API 3. */
    public String cause() {
        return cause;
    }

    /**
     * True when this post comes from {@link HeldMove#resume()}, and on every later post of the same move (a portal's
     * warm-up posts again at its end). A listener that asked the player first lets these through. API 3.
     */
    public boolean resumed() {
        return resumed;
    }

    public String reason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    /**
     * Holds the move instead of refusing it (API 3): the event is cancelled with no message, and the returned handle
     * carries the move on with {@link HeldMove#resume()} or ends it with {@link HeldMove#drop()} within
     * {@value HeldMove#HOLD_SECONDS} seconds. Calling it again returns the same handle. A newer move by the same player
     * replaces the hold. While a portal move is held, that portal does not try the player again.
     */
    public HeldMove defer() {
        if (held == null) {
            held = HeldMoveFactory.factory.apply(this);
        }
        setCanceled(true);
        return held;
    }

    /** Whether a listener called {@link #defer()} on this post. API 3. */
    public boolean deferred() {
        return held != null;
    }
}
