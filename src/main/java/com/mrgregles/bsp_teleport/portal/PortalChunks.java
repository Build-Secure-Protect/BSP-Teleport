package com.mrgregles.bsp_teleport.portal;

import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.TeleportConfig;
import com.mrgregles.bsp_teleport.block.PortalCoreBlockEntity;
import com.mrgregles.bsp_teleport.data.PortalRow;
import com.mrgregles.bsp_teleport.network.PlayerDirectory;
import com.mrgregles.bsp_teleport.teleport.TeleportService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * B52: keeps this server's portal rows true while nobody is near them. A row is written only by a loaded core, so a
 * portal scanned at start-up, before the other servers' heartbeats, stayed "down, closed" on the admin list until a
 * player loaded its chunk. Two ways, chosen by {@code portals.keepLoaded} (D234):
 * <ul>
 *   <li><b>Keep loaded</b> (default): a ticket of this mod's own, at the lowest level that keeps a chunk loaded with its
 *   block entities (33: no ticking of any kind, and only that one chunk), keeps each portal's chunk in memory, so the
 *   core re-checks with the others every 5 s. Tickets are not saved: the first row check of each run loads every
 *   portal's chunk (D146) and the ticket is added then.</li>
 *   <li><b>Re-check</b>: chunks load as normal; when another server comes up or goes down, and every 5 minutes (D235),
 *   each unloaded portal is loaded for a moment, re-checked and its row written, one portal per tick.</li>
 * </ul>
 */
public final class PortalChunks {
    /** This mod's portal ticket: never expires, one per core (its position is the ticket's value). */
    private static final TicketType<BlockPos> TICKET = TicketType.create(BSPTeleport.MODID + ":portal", Comparator.<BlockPos>naturalOrder());
    /** Ticket level 33 - 0: loaded with block entities (FULL), nothing ticks, the chunks around stay as they are. */
    private static final int DISTANCE = 0;
    /** Core positions this mod holds a ticket for, per world. */
    private static final Map<ResourceKey<Level>, Set<BlockPos>> FORCED = new HashMap<>();
    /** Re-check mode: own rows waiting for their re-check, by row id. */
    private static final Set<String> QUEUE = new LinkedHashSet<>();
    /** The mode last applied; null before the first watch of a run. */
    private static Boolean applied;
    /** The servers seen up at the last watch. */
    private static Set<String> lastOnline = Set.of();
    private static int watches;
    /** Watches (5 s each) between the re-check mode's safety-net passes: 5 minutes. */
    static final int RECHECK_WATCHES = 60;

    private PortalChunks() {
    }

    public static boolean keepLoaded() {
        return TeleportConfig.getOr(TeleportConfig.PORTAL_KEEP_LOADED, true);
    }

    /** A core came into memory: in keep-loaded mode its chunk stays loaded from now on. */
    public static void coreLoaded(PortalCoreBlockEntity core) {
        if (keepLoaded() && core.getLevel() instanceof ServerLevel level) {
            force(level, core.getBlockPos());
        }
    }

    /** The core is gone (broken, or its row forgotten): its chunk goes back to loading as normal. */
    static void release(ServerLevel level, BlockPos pos) {
        Set<BlockPos> set = FORCED.get(level.dimension());
        if (set != null && set.remove(pos)) {
            level.getChunkSource().removeRegionTicket(TICKET, new ChunkPos(pos), DISTANCE, pos, false);
        }
    }

    private static void force(ServerLevel level, BlockPos pos) {
        BlockPos at = pos.immutable();
        if (FORCED.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(at)) {
            level.getChunkSource().addRegionTicket(TICKET, new ChunkPos(at), DISTANCE, at, false);
        }
    }

    /** Whether this mod keeps the chunk of the core at {@code pos} loaded (for the GameTests and the status line). */
    public static boolean isForced(ServerLevel level, BlockPos pos) {
        Set<BlockPos> set = FORCED.get(level.dimension());
        return set != null && set.contains(pos);
    }

    /** Every 5 s, from {@link Portals#onServerTick}: applies a mode change and, in re-check mode, queues the re-checks. */
    static void watch(MinecraftServer server) {
        boolean keep = keepLoaded();
        if (applied == null || applied != keep) {
            applyMode(server, keep);
            applied = keep;
        }
        Set<String> online = new TreeSet<>(PlayerDirectory.servers());
        boolean changed = !online.equals(lastOnline);
        lastOnline = online;
        if (keep) {
            return;
        }
        if (changed || ++watches >= RECHECK_WATCHES) {
            watches = 0;
            queueUnloaded(server);
        }
    }

    /** Every tick: one queued re-check at most, so a server with many portals is not loaded all at once. */
    static void tick(MinecraftServer server) {
        if (QUEUE.isEmpty()) {
            return;
        }
        String id = QUEUE.iterator().next();
        QUEUE.remove(id);
        PortalRow row = Portals.rowById(id);
        if (row != null) {
            Portals.recheck(server, row);
        }
    }

    /** Queues every row of this server whose core is not in memory now. */
    public static int queueUnloaded(MinecraftServer server) {
        int n = 0;
        for (PortalRow r : Portals.rows()) {
            if (r.server().equalsIgnoreCase(TeleportConfig.serverName()) && !Portals.isLoaded(r.id())) {
                QUEUE.add(r.id());
                n++;
            }
        }
        return n;
    }

    private static void applyMode(MinecraftServer server, boolean keep) {
        if (keep) {
            int n = 0;
            for (PortalCoreBlockEntity core : Portals.loadedCores()) {
                if (core.getLevel() instanceof ServerLevel level) {
                    force(level, core.getBlockPos());
                    n++;
                }
            }
            // Rows whose chunk is not loaded now: the ticket loads it, and the core re-checks once it is in memory.
            for (PortalRow r : Portals.rows()) {
                if (!r.server().equalsIgnoreCase(TeleportConfig.serverName()) || Portals.isLoaded(r.id())) {
                    continue;
                }
                ServerLevel level = TeleportService.levelOf(server, r.world());
                if (level != null) {
                    force(level, new BlockPos(r.x(), r.y(), r.z()));
                    n++;
                }
            }
            BSPTeleport.LOGGER.info("Portal chunks: keepLoaded on; {} portal chunks kept loaded", n);
            return;
        }
        int n = 0;
        for (ServerLevel level : server.getAllLevels()) {
            Set<BlockPos> set = FORCED.get(level.dimension());
            if (set == null) {
                continue;
            }
            for (BlockPos pos : new ArrayList<>(set)) {
                release(level, pos);
                n++;
            }
        }
        if (n > 0 || applied != null) {
            BSPTeleport.LOGGER.info("Portal chunks: keepLoaded off; {} portal chunks load as normal again, unloaded portals are re-checked instead", n);
        }
        queueUnloaded(server);
    }

    /** For the GameTests: the re-check queue's size, and a way to run it to the end. */
    public static int queued() {
        return QUEUE.size();
    }

    public static void runQueue(MinecraftServer server) {
        while (!QUEUE.isEmpty()) {
            tick(server);
        }
    }

    public static List<String> queuedIds() {
        return new ArrayList<>(QUEUE);
    }

    public static void clear() {
        FORCED.clear();
        QUEUE.clear();
        applied = null;
        lastOnline = Set.of();
        watches = 0;
    }
}
