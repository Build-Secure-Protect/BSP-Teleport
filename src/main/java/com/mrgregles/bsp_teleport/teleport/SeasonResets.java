package com.mrgregles.bsp_teleport.teleport;

import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.access.AccessChecks;
import com.mrgregles.bsp_teleport.access.AccessService;
import com.mrgregles.bsp_teleport.data.Position;
import com.mrgregles.bsp_teleport.data.TeleportData;
import com.mrgregles.bsp_teleport.request.TeleportRequests;
import com.mrgregles.bsp_teleport.storage.Storage;
import com.mrgregles.bsp_teleport.util.Scheduler;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * SR15: BSP-Core's {@code /bsp season reset} starts every player over, and this mod forgets every player's homes,
 * access grants, /back spots, logout spots and cooldowns, so everyone starts the new season at the network spawn.
 *
 * <p>BSP-Core posts {@code SeasonEvent.Ended} with {@code isSeasonReset()} on every server once that server's own
 * records are cleared ({@link com.mrgregles.bsp_teleport.compat.BspCore} reads the flags and {@code getResetMs()} by
 * reflection and calls {@link #apply}). The server it was typed on ({@code isOrigin()}) runs the shared wipe at once.
 * The wipe is bounded by the reset time and done once per reset (a marker row), so the other servers run it as a
 * fallback {@link #FALLBACK_TICKS} later: it does nothing when it is done, and wipes when the origin's attempt was lost
 * (a failure, a crash). Every server forgets its own copies, each step on its own so one failing does not skip the others.
 *
 * <p>Right after the event BSP-Core sends every player here off the network: their logout leaves no logout spot. On the
 * other servers the proxy usually sends them off first, before this server heard: the logout spots this server wrote
 * since the reset are emptied when it hears. Each player is wiped by BSP-Core at their next login
 * ({@code SeasonEvent.Wiped}), and then placed at the network spawn here ({@link #onWiped}), again at their next login
 * here should they leave first. Warps, portals, token assignments, restricted servers, names and the tpa ignore stay.
 */
public final class SeasonResets {
    /** How long after BSP-Core's wipe at login the player is moved to the network spawn (the login's reads are back by then). */
    static final int PLACE_DELAY_TICKS = 20;
    /** A mark for a player who was sent off is dropped if they do not log out within this long (the kick failed). */
    static final long SENT_OFF_MS = 60_000L;
    /** How long a placement still to do waits for the player to log in here again. */
    static final long PLACE_DUE_MS = 3_600_000L;
    /** Logouts here are remembered this long, for a reset heard late. */
    static final long LOGOUT_MEMORY_MS = 3_600_000L;
    /** A landing this recent at the wipe is an arrival (BSP-Core's stamp is per server without an inventory sync mod): not undone. */
    static final long ARRIVAL_MS = 60_000L;
    /** How long after hearing of the reset a server that did not type it runs the shared wipe as a fallback. */
    static final int FALLBACK_TICKS = 1_200;

    /** Players online here at a season reset, until when their logout counts as the reset's. */
    private static final Map<UUID, Long> SENT_OFF = new ConcurrentHashMap<>();
    /** Players to place at the network spawn here, until when. */
    private static final Map<UUID, Long> PLACE_DUE = new ConcurrentHashMap<>();
    /** When each player last logged out here. */
    private static final Map<UUID, Long> LOGOUTS = new ConcurrentHashMap<>();

    /** The shared wipe, as {@link Storage#seasonReset}. */
    @FunctionalInterface
    public interface SharedWipe {
        void run(int endedSeason, long cutoffMs, Runnable done, Consumer<Exception> failed);
    }

    /** GameTests only may swap these (and must put them back). */
    public static volatile SharedWipe sharedWipe = Storage::seasonReset;
    public static volatile Consumer<ServerPlayer> placer = PlayerResets::placeNew;
    public static volatile Consumer<Runnable> fallbackLater = r -> Scheduler.later(FALLBACK_TICKS, r);
    public static volatile BiConsumer<UUID, Long> offlineClear = Storage::clearOffline;

    /**
     * What one call did: whether the shared wipe ran now ({@code sharedWipe}) or was left for later ({@code fallback}),
     * the local counts, and how many logout spots written here since the reset were emptied ({@code lateSpots}).
     */
    public record Result(boolean sharedWipe, boolean fallback, int homes, int grants, int offline, int online, int lateSpots) {
    }

    private SeasonResets() {
    }

    /** Called on the server thread when BSP-Core's season reset reaches this server; {@code resetMs} 0 when BSP-Core does not say. */
    public static Result apply(MinecraftServer server, int endedNumber, boolean origin, long resetMs) {
        return apply(server, endedNumber, origin, resetMs, server.getPlayerList().getPlayers());
    }

    /** {@link #apply(MinecraftServer, int, boolean, long)} with the players online here given (the GameTests' are not in the player list). */
    public static Result apply(MinecraftServer server, int endedNumber, boolean origin, long resetMs, List<ServerPlayer> playersHere) {
        String where = origin ? " (typed here)" : "";
        long now = System.currentTimeMillis();
        long cutoff = (resetMs > 0 && resetMs <= now ? resetMs : now) + PlayerResets.GRACE_MS;
        Runnable wipe = () -> sharedWipe.run(endedNumber, cutoff,
                () -> BSPTeleport.LOGGER.info("Season reset (season {} ended): every home, access grant and landing from before it deleted from the database", endedNumber),
                e -> BSPTeleport.LOGGER.error("Season reset (season {} ended): wiping the database failed ({}). Every other server tries again a minute after "
                        + "it hears of the reset, and this one at its next start.", endedNumber, e.toString()));
        boolean wipedNow = false;
        boolean fallback = false;
        if (origin) {
            // The shared rows first, so every database read queued after this one sees them gone.
            wipedNow = step(endedNumber, "the shared rows", wipe);
        } else {
            fallback = step(endedNumber, "the shared rows (fallback)", () -> fallbackLater.accept(() -> step(endedNumber, "the shared rows (fallback)", wipe)));
        }
        // Logout spots this server wrote since the reset (the proxy sent the players off before this server heard).
        int[] late = {0};
        if (resetMs > 0) {
            step(endedNumber, "logout spots written since", () -> LOGOUTS.forEach((id, at) -> {
                if (at >= resetMs) {
                    offlineClear.accept(id, at + 5_000L);
                    late[0]++;
                }
            }));
        }
        int[] local = {0, 0, 0};
        step(endedNumber, "the saved data", () -> System.arraycopy(TeleportData.get(server).seasonReset(), 0, local, 0, 3));
        long until = now + SENT_OFF_MS;
        ArrayList<ServerPlayer> online = new ArrayList<>(playersHere);
        for (ServerPlayer p : online) {
            UUID id = p.getUUID();
            SENT_OFF.put(id, until);
            // moves in progress: none carries on into the new season, and nothing paid for them goes back
            step(endedNumber, "moves in progress", () -> PlayerResets.forgetMoves(id));
        }
        step(endedNumber, "items owed", AccessChecks::forgetAllOwed);
        step(endedNumber, "cooldowns and /back", Teleports::forgetAll);
        step(endedNumber, "tpa requests", TeleportRequests::forgetAll);
        step(endedNumber, "landings", PendingLandings::forgetAll);
        step(endedNumber, "access", () -> AccessService.forgetAll(server));
        PLACE_DUE.clear();
        BSPTeleport.LOGGER.info("Season reset (season {} ended){}: {} home(s), {} access grant(s), {} logout spot(s), every cooldown and /back spot "
                + "forgotten here; {} player(s) online; {} logout spot(s) written since emptied", endedNumber, where, local[0], local[1], local[2], online.size(), late[0]);
        return new Result(wipedNow, fallback, local[0], local[1], local[2], online.size(), late[0]);
    }

    /** One step; a failure is logged and the next step still runs. True when it ran through. */
    private static boolean step(int endedNumber, String what, Runnable r) {
        try {
            r.run();
            return true;
        } catch (RuntimeException e) {
            BSPTeleport.LOGGER.error("Season reset (season {} ended): forgetting {} failed: {}", endedNumber, what, e.toString());
            return false;
        }
    }

    /**
     * Called at each logout here (alive players). Remembers it, and answers whether it must leave no logout spot: the
     * logout a season reset sent them off with (that mark is used up), or one before their placement for the new season.
     */
    public static boolean loggedOut(UUID id) {
        long now = System.currentTimeMillis();
        LOGOUTS.put(id, now);
        LOGOUTS.values().removeIf(at -> now - at > LOGOUT_MEMORY_MS);
        Long sent = SENT_OFF.remove(id);
        return (sent != null && sent >= now) || placeDue(id);
    }

    /** Whether the player is still to be placed at the network spawn here for the new season. */
    public static boolean placeDue(UUID id) {
        Long until = PLACE_DUE.get(id);
        if (until != null && until < System.currentTimeMillis()) {
            PLACE_DUE.remove(id);
            return false;
        }
        return until != null;
    }

    /** The proxy switch of the player has begun (the placement's move to another server, or any other): nothing more to place. */
    public static void leaving(UUID id) {
        PLACE_DUE.remove(id);
    }

    /**
     * BSP-Core wiped the player for a season reset at their first login since it (for a player who never played too,
     * {@code newPlayer}: nothing was taken, they were only marked). They are placed at the network spawn (else this
     * server's own spot) {@link #PLACE_DELAY_TICKS} later, as a new player would be, unless this login was an arrival
     * by a landing (they come from a server where the new season had already started).
     */
    public static void onWiped(ServerPlayer player, boolean newPlayer) {
        UUID id = player.getUUID();
        String name = player.getGameProfile().getName() + (newPlayer ? " (never played)" : "");
        SENT_OFF.remove(id);
        if (PendingLandings.landedWithin(id, ARRIVAL_MS)) {
            BSPTeleport.LOGGER.info("Season reset: {} arrived by a landing; left where they landed", name);
            return;
        }
        PLACE_DUE.put(id, System.currentTimeMillis() + PLACE_DUE_MS);
        Teleports.forget(id);
        Scheduler.later(PLACE_DELAY_TICKS, () -> settle(player));
        BSPTeleport.LOGGER.info("Season reset: {} starts the new season at the network spawn", name);
    }

    /** A player still to be placed logs in here again (they left before the move): placed now. */
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && placeDue(player.getUUID())) {
            BSPTeleport.LOGGER.info("Season reset: {} left before they were placed; placing them now", player.getGameProfile().getName());
            Scheduler.later(PLACE_DELAY_TICKS, () -> settle(player));
        }
    }

    /**
     * The placement: what this server read of the player at the login (a cooldown, /back spot, homes or grants, should
     * the shared wipe have come after the read) goes or is read again, then the move. Gone by now: the mark waits for
     * their next login here. A move to another server keeps the mark until its switch begins ({@link #leaving}).
     */
    static void settle(ServerPlayer player) {
        UUID id = player.getUUID();
        if (player.hasDisconnected() || player.isRemoved() || !placeDue(id)) {
            return;
        }
        Teleports.forget(id);
        Storage.reloadHomes(player);
        AccessService.onNotice(player.server, id.toString());
        @Nullable Position spot = NetworkSpawn.position(player.server);
        if (spot == null) {
            spot = NetworkSpawn.localSpot(player.server);
        }
        if (spot == null || spot.isLocal() || player.isDeadOrDying()) {
            PLACE_DUE.remove(id); // moved here, or after their respawn, or nowhere to go
        }
        if (spot == null) {
            BSPTeleport.LOGGER.warn("Season reset: no network spawn warp and no spawn point here; {} stays where they are", player.getGameProfile().getName());
        }
        placer.accept(player);
    }

    /** GameTests only: runs the placement now instead of {@link #PLACE_DELAY_TICKS} later. */
    public static void settleNow(ServerPlayer player) {
        settle(player);
    }
}
