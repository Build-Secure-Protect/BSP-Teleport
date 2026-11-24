package com.mrgregles.bsp_teleport.teleport;

import com.mrgregles.bsp_teleport.api.event.HeldMove;
import com.mrgregles.bsp_teleport.api.event.HeldMoveSetter;
import com.mrgregles.bsp_teleport.api.event.TeleportStartEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * T90 (BSP-InventorySync's T2, D212 to D216): moves a {@link TeleportStartEvent} listener held with {@code defer()},
 * for example while the player answers a confirm screen. One per player; a newer move replaces it; it ends after
 * {@link HeldMove#HOLD_SECONDS} seconds, at a logout, or when the player dies (the entity is replaced).
 */
public final class HeldMoves {
    /** What a post of the start event came to. */
    public enum Outcome {
        /** No listener refused: carry on. */
        GO,
        /** A listener cancelled it: show its reason, if any. */
        REFUSED,
        /** A listener held it: say nothing; the hold carries it on or ends it. */
        HELD
    }

    /** What the poster gave for the event being posted: how to run the move again, and what to do when a hold ends unused. */
    private record Posting(Runnable again, @Nullable Runnable unused) {
    }

    private static final Map<TeleportStartEvent, Posting> POSTING = new IdentityHashMap<>();
    private static final Map<UUID, Hold> HELD = new HashMap<>();

    private HeldMoves() {
    }

    /** Installs the factory behind {@code TeleportStartEvent.defer()}; once, from the mod constructor. */
    public static void install() {
        HeldMoveSetter.set(HeldMoves::create);
    }

    /**
     * Posts the start event. {@code again} runs the whole move once more (with {@code resumed} set) when a hold is
     * resumed; {@code unused} runs when a hold ends any other way (a portal then waits until the player steps off).
     */
    public static Outcome post(TeleportStartEvent event, Runnable again, @Nullable Runnable unused) {
        POSTING.put(event, new Posting(again, unused));
        boolean cancelled;
        try {
            cancelled = MinecraftForge.EVENT_BUS.post(event);
        } finally {
            POSTING.remove(event);
        }
        if (event.deferred()) {
            return Outcome.HELD;
        }
        return cancelled ? Outcome.REFUSED : Outcome.GO;
    }

    /** D216: a new move by this player replaces the move they have held, if any. */
    public static void newMove(ServerPlayer player) {
        Hold h = HELD.get(player.getUUID());
        if (h != null) {
            h.end(false);
        }
    }

    /** Whether the player has a live held move (tests, and the band could show it). */
    public static boolean isHeld(ServerPlayer player) {
        Hold h = HELD.get(player.getUUID());
        return h != null && h.isLive();
    }

    private static HeldMove create(TeleportStartEvent event) {
        Posting p = POSTING.get(event);
        if (p == null) {
            // Not posted by BSP Teleport (or defer() called after the post): nothing to carry on.
            return new Hold(event.player(), () -> {}, null, 0L);
        }
        newMove(event.player());
        Hold h = new Hold(event.player(), p.again(), p.unused(), System.currentTimeMillis() + HeldMove.HOLD_SECONDS * 1000L);
        HELD.put(event.player().getUUID(), h);
        return h;
    }

    /** Ends every hold whose time is up at {@code now}; every second from the tick, and from the GameTests. */
    public static void expire(long now) {
        for (Hold h : new ArrayList<>(HELD.values())) {
            if (now >= h.until || !h.playerHere()) {
                h.end(false);
            }
        }
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && !HELD.isEmpty() && event.getServer().getTickCount() % 20 == 0) {
            expire(System.currentTimeMillis());
        }
    }

    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        Hold h = HELD.get(event.getEntity().getUUID());
        if (h != null) {
            h.end(false);
        }
    }

    /** PR20: drops the player's held move, as a new move would (the poster's clean-up runs; nothing is paid back). */
    public static void forget(UUID id) {
        Hold h = HELD.get(id);
        if (h != null) {
            h.end(false);
        }
    }

    /** When the server stops: nothing carries over to the next world. */
    public static void clear() {
        HELD.clear();
        POSTING.clear();
    }

    private static final class Hold implements HeldMove {
        private final ServerPlayer player;
        private final Runnable again;
        @Nullable
        private final Runnable unused;
        private final long until;
        /** Written on the server thread; volatile so a stray read from another thread sees an ended hold as ended. */
        private volatile boolean live;

        Hold(ServerPlayer player, Runnable again, @Nullable Runnable unused, long until) {
            this.player = player;
            this.again = again;
            this.unused = unused;
            this.until = until;
            this.live = until > 0;
        }

        boolean playerHere() {
            return !player.hasDisconnected() && !player.isRemoved() && !player.isDeadOrDying();
        }

        @Override
        public boolean isLive() {
            return live && System.currentTimeMillis() < until && playerHere();
        }

        @Override
        public boolean resume() {
            if (!isLive()) {
                if (live) {
                    end(false);
                }
                return false;
            }
            end(true);
            again.run();
            return true;
        }

        @Override
        public void drop() {
            if (live) {
                end(false);
            }
        }

        /** Ends the hold; {@code resumed} false runs the poster's clean-up. */
        void end(boolean resumed) {
            if (!live) {
                return;
            }
            live = false;
            HELD.remove(player.getUUID(), this);
            if (!resumed && unused != null) {
                unused.run();
            }
        }
    }
}
