package com.mrgregles.bsp_teleport.teleport;

import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.access.AccessChecks;
import com.mrgregles.bsp_teleport.access.AccessService;
import com.mrgregles.bsp_teleport.data.Position;
import com.mrgregles.bsp_teleport.data.TeleportData;
import com.mrgregles.bsp_teleport.portal.PortalChooser;
import com.mrgregles.bsp_teleport.portal.PortalWarmup;
import com.mrgregles.bsp_teleport.request.TeleportRequests;
import com.mrgregles.bsp_teleport.storage.Storage;
import com.mrgregles.bsp_teleport.team.AllyTeleports;
import com.mrgregles.bsp_teleport.team.TeamTeleports;
import com.mrgregles.bsp_teleport.util.Scheduler;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * PR20: BSP-Core's {@code /bsp player reset} made a player brand new, and this mod forgets them too. BSP-Core's
 * {@code PlayerResetEvent.Forgotten} reaches every server once per reset ({@link com.mrgregles.bsp_teleport.compat.BspCore}
 * listens for it by class name and calls {@link #forget}).
 *
 * <p>Every server, first, deletes the player's shared rows from before the reset (user, homes, access grants, pending
 * landing; bounded by time, so a server reached late never deletes what the new player made since). With no user row
 * their next login is new to the network and lands at the network spawn (D141). Then each server forgets its own
 * copies, each step on its own so one failing does not skip the others: homes and grants from before the reset, the
 * logout spot, ignore and name in the world save; warm-ups, cooldown, /back, moves in progress, tpa requests and
 * landings in memory. A player online here who logged in since the reset is the new player: only what is older than
 * the reset goes. A player online through the reset is placed at the network spawn (D221). Warps, portals and token
 * assignments are nobody's and stay.
 */
public final class PlayerResets {
    /**
     * Clock difference allowed between the servers: rows written up to this long after the reset time still count as
     * the old player's (the new player cannot make a home or buy access that fast).
     */
    public static final long GRACE_MS = 3_000;
    /** The move of a player online through the reset waits out the grace, so its landing row is not deleted as old. */
    static final int PLACE_DELAY_TICKS = 100;
    /** A player dead when they were to be placed is placed after their respawn, if it comes within this long. */
    static final long RESPAWN_WAIT_MS = 3_600_000L;

    /** The newest reset applied here per player, so a repeat (or an older one arriving late) does nothing. */
    private static final Map<UUID, Long> DONE = new ConcurrentHashMap<>();
    /** Players to place at the network spawn at their next respawn here, until when. */
    private static final Map<UUID, Long> PLACE_AT_RESPAWN = new ConcurrentHashMap<>();

    /** The shared delete, as {@link Storage#forgetPlayer}; GameTests swap it to count the calls. */
    @FunctionalInterface
    public interface SharedDelete {
        void run(UUID id, long cutoffMs, @Nullable String rejoinName, boolean fresh, Runnable done, Consumer<Exception> failed);
    }

    /** GameTests only may swap these (and must put them back). */
    public static volatile SharedDelete sharedDelete = Storage::forgetPlayer;
    public static volatile Consumer<ServerPlayer> placer = p -> Scheduler.later(PLACE_DELAY_TICKS, () -> placeNew(p));

    /**
     * What one call did: {@code applied} false for a repeat; {@code placing} when an online player is being moved to the
     * network spawn; {@code keptNew} when the player online here is the new one (logged in since the reset).
     */
    public record Result(boolean applied, boolean placing, boolean keptNew) {
        static final Result REPEAT = new Result(false, false, false);
    }

    private PlayerResets() {
    }

    /** Called on the server thread for each reset that reaches this server. */
    public static Result forget(MinecraftServer server, UUID id, String name, long resetMs, boolean origin) {
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        return forget(server, id, name, resetMs, origin, online, online == null ? null : TeleportService.loginAt(id));
    }

    /** {@link #forget(MinecraftServer, UUID, String, long, boolean)} with the player online here and their login time given. */
    public static Result forget(MinecraftServer server, UUID id, String name, long resetMs, boolean origin, @Nullable ServerPlayer online, @Nullable Long loginAt) {
        Long before = DONE.get(id);
        if (before != null && before >= resetMs) {
            return Result.REPEAT;
        }
        long cutoff = resetMs + GRACE_MS;
        boolean through = online != null && onlineThroughReset(loginAt, resetMs);
        boolean stillHere = online != null && !through;
        String where = origin ? " (typed here)" : "";
        // The shared rows first, so every database read queued after this one sees them gone.
        step(name, "the shared rows", () -> sharedDelete.run(id, cutoff, online == null ? null : online.getGameProfile().getName(), through, () -> {
            BSPTeleport.LOGGER.info("Player reset of {} ({}){}: their rows from before the reset deleted from the database", name, id, where);
            ServerPlayer now = server.getPlayerList().getPlayer(id);
            if (now != null) {
                // their homes and grants as the database holds them now: none, or the new player's
                Storage.reloadHomes(now);
                AccessService.onNotice(server, id.toString());
            }
        }, e -> BSPTeleport.LOGGER.error("Player reset of {} ({}): deleting their rows from the database failed ({}). Run the reset again.", name, id, e.toString())));
        TeleportData data = TeleportData.get(server);
        // The name BSP-Core looked up, and the one this server last saw, may differ (a rename).
        String known = data.nameOf(id);
        step(name, "the saved data", () -> data.forgetPlayer(id, cutoff, stillHere));
        if (!stillHere) {
            step(name, "cooldown and /back", () -> Teleports.forget(id));
            step(name, "moves in progress", () -> forgetMoves(id));
            step(name, "tpa requests", () -> {
                TeleportRequests.forget(name);
                if (known != null && !known.equalsIgnoreCase(name)) {
                    TeleportRequests.forget(known);
                }
            });
            step(name, "landings", () -> PendingLandings.forget(id));
        }
        step(name, "access", () -> AccessService.forget(server, id, stillHere));
        if (online != null) {
            step(name, "the name", () -> data.rememberName(id, online.getGameProfile().getName()));
        }
        if (through) {
            step(name, "the move to the network spawn", () -> placer.accept(online));
        }
        DONE.put(id, resetMs);
        BSPTeleport.LOGGER.info("Player reset of {} ({}){}: forgotten here{}{}", name, id, where,
                stillHere ? " (online since the reset: what they made since stays)" : "", through ? ", being placed at the network spawn" : "");
        return new Result(true, through, stillHere);
    }

    /** One step of the forgetting; a failure is logged and the next step still runs. */
    private static void step(String name, String what, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            BSPTeleport.LOGGER.error("Player reset of {}: forgetting {} failed: {}", name, what, e.toString());
        }
    }

    /** Moves in progress: none carries on into the new player, and nothing paid for them goes back. */
    private static void forgetMoves(UUID id) {
        HeldMoves.forget(id);
        TeleportService.forgetDeparture(id);
        PortalWarmup.forget(id);
        PortalChooser.forget(id);
        TeamTeleports.forget(id);
        AllyTeleports.forget(id);
        PaidTrips.forget(id);
        AccessChecks.forgetOwed(id);
    }

    /**
     * Whether a player online here was here when the reset was made (logged in before it): only they are moved, as a new
     * player would be at their first login. One who logged in since was already placed by that login, and has been
     * playing as the new player.
     */
    public static boolean onlineThroughReset(@Nullable Long loginAtMs, long resetMs) {
        return loginAtMs != null && loginAtMs < resetMs;
    }

    /** Places the player at the network spawn (else this server's own spot); dead, after their respawn. */
    public static void placeNew(ServerPlayer player) {
        if (player.hasDisconnected() || player.isRemoved()) {
            return;
        }
        if (player.isDeadOrDying()) {
            PLACE_AT_RESPAWN.put(player.getUUID(), System.currentTimeMillis() + RESPAWN_WAIT_MS);
            return;
        }
        Position spot = NetworkSpawn.position(player.server);
        if (spot == null) {
            spot = NetworkSpawn.localSpot(player.server);
        }
        if (spot != null) {
            BSPTeleport.LOGGER.info("{} was reset while online: sent to the network spawn ({})", player.getGameProfile().getName(), NetworkSpawn.warpName());
            TeleportService.INSTANCE.place(player, spot.toDestination(""));
        }
    }

    /** GameTests only: whether the player waits for a respawn to be placed. */
    public static boolean waitsForRespawn(UUID id) {
        return PLACE_AT_RESPAWN.containsKey(id);
    }

    /** A player dead when they were to be placed: placed once they respawn, after the bedless-respawn fix (D143). */
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Long until = PLACE_AT_RESPAWN.remove(player.getUUID());
        if (until != null && until > System.currentTimeMillis()) {
            Scheduler.later(5, () -> placeNew(player));
        }
    }
}
