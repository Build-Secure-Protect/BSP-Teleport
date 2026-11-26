package com.mrgregles.bsp_teleport.compat;

import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.TeleportConfig;
import com.mrgregles.bsp_teleport.api.BspTeleportApi;
import com.mrgregles.bsp_teleport.api.Destination;
import com.mrgregles.bsp_teleport.teleport.PendingLandings;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * The only class that touches BSP Region Guard, which is optional at runtime.
 *
 * <p>Every Region Guard class is referenced from the nested {@link Impl} only, which is never loaded unless the mod is
 * present. Without Region Guard every check allows, and there is no shared message store.
 */
public final class RegionGuard {
    public static final String MODID = "bsp_region_guard";
    /** Message kind this mod publishes through Region Guard's store: payload is the player's uuid and a destination. */
    public static final String KIND_LANDING = "bsp_teleport.landing";

    private static final boolean PRESENT = ModList.get().isLoaded(MODID);

    private RegionGuard() {
    }

    public static boolean isPresent() {
        return PRESENT;
    }

    /** Registers the trigger and message listeners; call once from the mod constructor. */
    public static void init() {
        if (PRESENT) {
            Impl.register();
            BSPTeleport.LOGGER.info("Region Guard found: region flags and triggers are on");
        }
    }

    public static boolean canTeleportFrom(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        return !PRESENT || Impl.allowsTeleportOut(level, pos, player);
    }

    public static boolean canTeleportTo(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        return !PRESENT || Impl.allowsTeleportIn(level, pos, player);
    }

    public static boolean canSetHome(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        return !PRESENT || Impl.allowsSetHome(level, pos, player);
    }

    /** Seconds of arrival protection for a Region Guard trigger landing (edge travel lands at a guessed height). */
    public static final int TRIGGER_PROTECT_SECONDS = 3;

    /**
     * B51: what Region Guard says about the mine holding a player.
     *
     * @param backWarp the mine's back warp as the admin typed it, or empty
     * @param spawn    where the mine's reset sends players, as a place on this server, or null
     */
    public record MineHold(String mineId, String backWarp, @Nullable com.mrgregles.bsp_teleport.data.Position spawn) {
    }

    /** GameTests only: stands in for Region Guard, which is compileOnly here and absent from the test server. */
    @Nullable
    private static java.util.function.Function<ServerPlayer, MineHold> testMines;

    public static void mineLookupForTest(@Nullable java.util.function.Function<ServerPlayer, MineHold> lookup) {
        testMines = lookup;
    }

    /**
     * B51 (D226 to D229, D233): the /back spot for a player whose body is in a Region Guard mine, which may have
     * refilled by the time they come back: the mine's back warp (matched ignoring capitals), else, with none set or one
     * that no longer exists, the mine's reset spawn. Null when the player is in no mine, or Region Guard is absent or
     * older than 0.9.0 (API 11): the caller keeps the spot where they stand.
     */
    @Nullable
    public static com.mrgregles.bsp_teleport.data.Position mineBackSpot(ServerPlayer player) {
        MineHold hold = testMines != null ? testMines.apply(player) : PRESENT ? mineHold(player) : null;
        return hold == null ? null : backSpot(hold, name -> com.mrgregles.bsp_teleport.data.TeleportData.get(player.server).warp(name));
    }

    /** Set once Region Guard turns out older than API 11 (or its mines class cannot load), so later moves do not ask again. */
    private static boolean noMines;

    /**
     * B51 audit: the mine calls live in their own class ({@link MineImpl}), not in {@link Impl}, so a Region Guard
     * without {@code MineSpot} can never stop the flags and triggers in {@code Impl} from loading; a failure to load
     * {@code MineImpl} itself is caught here.
     */
    @Nullable
    private static MineHold mineHold(ServerPlayer player) {
        if (noMines) {
            return null;
        }
        try {
            return MineImpl.mineHold(player);
        } catch (LinkageError e) {
            // Region Guard before 0.9.0 (API 11): no mines api; /back keeps the spot where the player stood (D233).
            noMines = true;
            BSPTeleport.LOGGER.info("Region Guard has no mines api (older than 0.9.0): /back spots in mines are not moved");
            return null;
        }
    }

    /** Region Guard 0.9.0's mines api (TR7); loaded only when a /back spot is recorded with Region Guard present. */
    private static final class MineImpl {
        @Nullable
        static MineHold mineHold(ServerPlayer player) {
            try {
                com.mrgregles.bsp_region_guard.api.MineService mines = com.mrgregles.bsp_region_guard.api.RegionGuardApi.get().mines();
                java.util.Optional<String> id = mines.mineHolding(player);
                if (id.isEmpty()) {
                    return null;
                }
                ServerLevel level = player.serverLevel();
                com.mrgregles.bsp_teleport.data.Position spawn = mines.spawn(level, id.get())
                        .map(s -> new com.mrgregles.bsp_teleport.data.Position(TeleportConfig.serverName(), s.dimension(), s.x(), s.y(), s.z(), s.yaw(), s.pitch()))
                        .orElse(null);
                return new MineHold(id.get(), mines.backWarp(level, id.get()), spawn);
            } catch (RuntimeException e) {
                BSPTeleport.LOGGER.warn("Region Guard mine check failed, keeping the /back spot: {}", e.toString());
                return null;
            }
        }
    }

    /** The choice itself: the warp's position when it exists, else the mine's spawn (null only when Region Guard gave none). */
    @Nullable
    public static com.mrgregles.bsp_teleport.data.Position backSpot(MineHold hold,
                                                                  java.util.function.Function<String, com.mrgregles.bsp_teleport.data.Warp> warps) {
        if (!hold.backWarp().isEmpty()) {
            com.mrgregles.bsp_teleport.data.Warp warp = warps.apply(hold.backWarp());
            if (warp != null) {
                return warp.position();
            }
        }
        return hold.spawn();
    }

    /**
     * A Region Guard trigger moving a player to another server ({@code cause} ENTER, EXIT, TIMER, EDGE or SHUTDOWN).
     * D186: access is checked first, so a player without it stays here and gets the pop-up; USE NOW carries on with this
     * same move (D187). T90 (D210, D211): then, except for SHUTDOWN, {@code TeleportStartEvent} with kind REGION and the
     * cause; cancelled, the player stays where they are (Region Guard has already kept them inside the border at an
     * edge), and held, a listener may carry it on. Then the forced move.
     */
    public static void triggerMove(ServerPlayer player, Destination destination, String cause, boolean resumed) {
        boolean shutdown = "SHUTDOWN".equals(cause);
        if (!shutdown) {
            com.mrgregles.bsp_teleport.teleport.HeldMoves.newMove(player); // D216
        }
        if (!com.mrgregles.bsp_teleport.access.AccessService.mayEnter(player, destination.server())) {
            com.mrgregles.bsp_teleport.access.AccessService.deny(player, com.mrgregles.bsp_teleport.access.AccessGrant.Kind.SERVER, destination.server(),
                    () -> triggerMove(player, destination, cause, resumed));
            return;
        }
        if (!shutdown) {
            com.mrgregles.bsp_teleport.api.event.TeleportStartEvent event = new com.mrgregles.bsp_teleport.api.event.TeleportStartEvent(player, destination,
                    com.mrgregles.bsp_teleport.teleport.TeleportKind.REGION.name(), cause, resumed);
            com.mrgregles.bsp_teleport.teleport.HeldMoves.Outcome outcome = com.mrgregles.bsp_teleport.teleport.HeldMoves.post(event,
                    () -> triggerMove(player, destination, cause, true), null);
            if (outcome == com.mrgregles.bsp_teleport.teleport.HeldMoves.Outcome.HELD) {
                return;
            }
            if (outcome == com.mrgregles.bsp_teleport.teleport.HeldMoves.Outcome.REFUSED) {
                if (!event.reason().isEmpty()) {
                    player.displayClientMessage(net.minecraft.network.chat.Component.literal(event.reason()), false);
                }
                return;
            }
        }
        BspTeleportApi.get().teleport(player, destination);
    }

    /** This world's Region Guard border as {minX, minZ, maxX, maxZ}, or null when it has none or Region Guard is absent or older. */
    @Nullable
    public static double[] border(ServerLevel level) {
        return PRESENT ? Impl.border(level) : null;
    }

    /**
     * D201: every server's overworld with its border and the edge links its admin made, for the band's MAP tab (Region
     * Guard 0.7.0, API version 9, request TR6). Each link appears once, on the world whose admin made it; MapLayout joins
     * them from both ends. Empty without Region Guard, with an older one, or with its shared storage off; the MAP tab
     * then shows every server off the grid. Server thread only.
     */
    public static java.util.List<com.mrgregles.bsp_teleport.map.MapLayout.World> edgeWorlds() {
        return PRESENT ? Impl.edgeWorlds() : java.util.List.of();
    }

    /** Region Guard's {@code storage.serverId} on this server, or null when unknown. */
    @Nullable
    public static String serverId() {
        return PRESENT ? Impl.serverId() : null;
    }

    /** At start: both mods must call this server by the same name, or edge travel and cross-server triggers go astray. */
    public static void checkServerName() {
        String theirs = serverId();
        String ours = TeleportConfig.serverName();
        if (theirs != null && !theirs.equals(ours)) {
            BSPTeleport.LOGGER.warn("BSP-Teleport's network.serverName is '{}' but Region Guard's storage.serverId is '{}'. "
                    + "They must be equal on every server (and equal to the Velocity server name), or Region Guard's cross-server triggers and edge links will send players to the wrong place.", ours, theirs);
        }
    }

    /** Tells the destination server to land this player on arrival. False when there is no store to tell it through. */
    public static boolean announceLanding(UUID player, Destination destination) {
        return PRESENT && Impl.publish(KIND_LANDING, player + Destination.SEPARATOR + destination.serialize());
    }

    /** Lets players with bought region access through a region whose entry is denied (D83). Call once the server is up. */
    public static void registerAccessExemption() {
        if (PRESENT) {
            Impl.registerAccessExemption();
        }
    }

    /** Only this class names Region Guard's types, so the outer class loads without the mod. */
    private static final class Impl {
        static void register() {
            MinecraftForge.EVENT_BUS.addListener(Impl::onTrigger);
            MinecraftForge.EVENT_BUS.addListener(Impl::onRemoteMessage);
        }

        static void registerAccessExemption() {
            try {
                com.mrgregles.bsp_region_guard.api.RegionGuardApi.get().regions().addExemption((level, pos, flag, player) ->
                        flag == com.mrgregles.bsp_region_guard.flag.Flags.ENTRY && player instanceof ServerPlayer sp
                                && com.mrgregles.bsp_teleport.access.AccessService.hasRegionAccess(sp, com.mrgregles.bsp_region_guard.api.RegionGuardApi.get().regions().regionIdsAt(level, pos)));
            } catch (LinkageError | RuntimeException e) {
                BSPTeleport.LOGGER.warn("Could not register the access exemption with Region Guard: {}", e.toString());
            }
        }

        static boolean allowsTeleportOut(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
            return allows(level, pos, com.mrgregles.bsp_region_guard.flag.Flags.TELEPORT_OUT, player);
        }

        static boolean allowsTeleportIn(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
            return allows(level, pos, com.mrgregles.bsp_region_guard.flag.Flags.TELEPORT_IN, player);
        }

        static boolean allowsSetHome(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
            return allows(level, pos, com.mrgregles.bsp_region_guard.flag.Flags.SET_HOME, player);
        }

        private static boolean allows(ServerLevel level, BlockPos pos, com.mrgregles.bsp_region_guard.flag.StateFlag flag, @Nullable ServerPlayer player) {
            try {
                return com.mrgregles.bsp_region_guard.api.RegionGuardApi.get().regions().allows(level, pos, flag, player);
            } catch (RuntimeException e) {
                BSPTeleport.LOGGER.warn("Region Guard check failed, allowing: {}", e.toString());
                return true;
            }
        }

        @Nullable
        /**
         * An older Region Guard has no {@code edgeWorlds()} (AbstractMethodError) or no {@code EdgeWorld} class
         * (NoClassDefFoundError): both are LinkageErrors, so it reads as no links. RegionGuardApi.API_VERSION is not
         * checked: it is a compile-time constant, so this class would carry 9 whatever Region Guard is installed.
         */
        static java.util.List<com.mrgregles.bsp_teleport.map.MapLayout.World> edgeWorlds() {
            try {
                java.util.List<com.mrgregles.bsp_teleport.map.MapLayout.World> out = new java.util.ArrayList<>();
                for (com.mrgregles.bsp_region_guard.api.EdgeWorld w : com.mrgregles.bsp_region_guard.api.RegionGuardApi.get().regions().edgeWorlds()) {
                    java.util.Map<String, String[]> links = new java.util.LinkedHashMap<>();
                    w.links().forEach((side, t) -> links.put(side, t == null ? null : new String[] {t.server(), t.dimension(), t.side()}));
                    com.mrgregles.bsp_teleport.map.MapLayout.World world = com.mrgregles.bsp_teleport.map.MapLayout.fromEdges(w.server(), w.dimension(),
                            w.border() == null ? 0 : w.border().size(), links);
                    if (world != null) {
                        out.add(world);
                    }
                }
                return out;
            } catch (LinkageError | RuntimeException e) {
                return java.util.List.of();
            }
        }

        static double[] border(ServerLevel level) {
            try {
                com.mrgregles.bsp_region_guard.api.Border b = com.mrgregles.bsp_region_guard.api.RegionGuardApi.get().regions().border(level);
                return b == null ? null : new double[] {b.minX(), b.minZ(), b.maxX(), b.maxZ()};
            } catch (LinkageError | RuntimeException e) {
                // Region Guard before API version 2 has no border(): treat as no border.
                return null;
            }
        }

        /** Region Guard's {@code storage.serverId} (API version 5, TR4); null on an older Region Guard. */
        @Nullable
        static String serverId() {
            try {
                return com.mrgregles.bsp_region_guard.api.RegionGuardApi.get().serverId();
            } catch (LinkageError | RuntimeException e) {
                return null;
            }
        }

        static boolean publish(String kind, String payload) {
            try {
                return com.mrgregles.bsp_region_guard.api.RegionGuardApi.get().publish(kind, "", "", payload);
            } catch (RuntimeException e) {
                BSPTeleport.LOGGER.warn("Region Guard publish failed: {}", e.toString());
                return false;
            }
        }

        /**
         * A region trigger with a cross-server destination is ours, whatever its cause (ENTER, EXIT, TIMER, SHUTDOWN,
         * EDGE, or anything added later): take it over and move the player to exactly the x/z given. Region Guard on the
         * arriving server fixes the height for edge travel, so the landing gets a few seconds of protection.
         */
        static void onTrigger(com.mrgregles.bsp_region_guard.api.event.RegionTriggerEvent event) {
            if (!event.crossServer()) {
                return;
            }
            event.setCanceled(true);
            Destination destination = new Destination(event.destinationServer(), event.destinationWorld(),
                    event.x(), event.y(), event.z(), event.message()).withProtect(TRIGGER_PROTECT_SECONDS);
            // D186 (B46) and T90: access first, then the start event, then the move; see triggerMove.
            triggerMove(event.player(), destination, event.cause().name(), false);
        }

        /** A landing announced by another server for a player heading here. */
        static void onRemoteMessage(com.mrgregles.bsp_region_guard.api.event.RemoteMessageEvent event) {
            if (!KIND_LANDING.equals(event.kind())) {
                return;
            }
            String[] parts = event.payload().split(Destination.SEPARATOR, 2);
            if (parts.length < 2) {
                return;
            }
            Destination destination;
            UUID uuid;
            try {
                uuid = UUID.fromString(parts[0]);
                destination = Destination.parse(parts[1]);
            } catch (IllegalArgumentException e) {
                BSPTeleport.LOGGER.warn("Bad landing message from {}: {}", event.source(), event.payload());
                return;
            }
            if (destination.server().equals(BspTeleportApi.get().serverName())) {
                PendingLandings.expect(uuid, destination);
            }
        }
    }
}
