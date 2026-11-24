package com.mrgregles.bsp_teleport.compat;

import com.mrgregles.bsp_core.BSPConfig;
import com.mrgregles.bsp_core.api.BspBank;
import com.mrgregles.bsp_core.api.BspBoards;
import com.mrgregles.bsp_core.api.BspPlayers;
import com.mrgregles.bsp_core.api.BspTeams;
import com.mrgregles.bsp_core.api.BspTotems;
import com.mrgregles.bsp_core.api.BspTransfer;
import com.mrgregles.bsp_core.api.BspZones;
import com.mrgregles.bsp_core.api.event.RecallEvent;
import com.mrgregles.bsp_core.api.event.SeasonEvent;
import com.mrgregles.bsp_core.api.event.TeamEvent;
import com.mrgregles.bsp_core.api.event.TotemEvent;
import com.mrgregles.bsp_core.totem.TotemUpgrades;
import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.TeleportConfig;
import com.mrgregles.bsp_teleport.api.BspTeleportApi;
import com.mrgregles.bsp_teleport.data.TeleportData;
import com.mrgregles.bsp_teleport.network.Messenger;
import com.mrgregles.bsp_teleport.storage.Storage;
import com.mrgregles.bsp_teleport.team.TeamTeleports;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The only class that touches BSP-Core, through its {@code api} package (BSP-Core 1.3.0 with requests R1 to R8 built).
 *
 * <p>Besides the lookups, this is where BSP-Core's events are answered: a full season reset wipes homes (D13), a
 * successful steal starts the thief's no-teleport window (D18), a cross-server Recall is carried out (R3), and a
 * team teleport asked for on BSP-Core's Team screen is run (T-1, D91). A player reset (PR20) and a season reset (SR15)
 * start players over. Team lookups for the band's TEAM tab are here too, with BSP-Core's server ids turned into proxy
 * names.
 */
public final class BspCore {
    /**
     * The MySQL driver inside BSP-Core's full jar, which relocates MySQL Connector/J so it never clashes with Mohist's
     * copy (RG-C4). On plain Forge it is the only driver there is (B8). Since BSP-Core 1.4.5 it is reached through
     * {@link #jdbcDriver()} (R9); this name stays as the fallback for an older BSP-Core.
     */
    public static final String MYSQL_DRIVER = "com.mrgregles.bsp_core.shaded.mysql.cj.jdbc.Driver";

    /**
     * R9: the JDBC driver BSP-Core ships, from its api ({@code BspStorage.jdbcDriver()}, BSP-Core 1.4.5), or null when
     * this BSP-Core has none (the slim jar) or is older than 1.4.5 (the caller then tries {@link #MYSQL_DRIVER} by name).
     */
    @Nullable
    public static java.sql.Driver jdbcDriver() {
        try {
            return StorageApi.driver();
        } catch (LinkageError e) {
            return null; // BSP-Core before 1.4.5: no BspStorage
        }
    }

    /** The only class naming {@code BspStorage}, loaded only when {@link #jdbcDriver()} runs, so an older BSP-Core never fails here. */
    private static final class StorageApi {
        static java.sql.Driver driver() {
            return com.mrgregles.bsp_core.api.BspStorage.jdbcDriver().orElse(null);
        }
    }

    /** Thieves who just took a totem, and when their invincibility (and teleport block) ends. */
    private static final Map<UUID, Long> THIEF_UNTIL = new ConcurrentHashMap<>();

    private BspCore() {
    }

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(BspCore::onSeasonEnded);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onStealEnded);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onRecall);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onTeamTeleport);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onTeamCreated);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onTeamJoined);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onTeamLeft);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onTeamLeaderChanged);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onTeamDisbanded);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onAllyTeleport);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onAllied);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onAllianceLeft);
        MinecraftForge.EVENT_BUS.addListener(BspCore::onAllianceBroken);
        // T-3: from now on BSP-Core's Team screen draws a TELEPORT key on every online teammate's row.
        BspTeams.teleportsHandledBy(BSPTeleport.MODID);
        // A-3: and on every online ally's row of its ALLIES page.
        BspTeams.allyTeleportsHandledBy(BSPTeleport.MODID);
        // PR20: BSP-Core's player reset, by class name (this mod builds against a BSP-Core without it).
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStartingEvent e) -> listenForResets(RESET_EVENT));
        // SR15: BSP-Core's season reset wipe at a player's login, by class name too.
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStartingEvent e) -> listenForWipes(WIPED_EVENT));
    }

    // Player reset (BSP-Core's /bsp player reset, PR20)

    /** BSP-Core's event for a player reset reaching this server; missing from BSP-Core jars before the reset. */
    public static final String RESET_EVENT = "com.mrgregles.bsp_core.api.event.PlayerResetEvent$Forgotten";
    /** The event classes listened for (each once per game, whatever the number of server starts). */
    private static final java.util.Set<String> RESET_LISTENING = ConcurrentHashMap.newKeySet();

    /** Whether BSP-Core's reset event is listened for. */
    public static boolean resetListening() {
        return resetListening(RESET_EVENT);
    }

    public static boolean resetListening(String className) {
        return RESET_LISTENING.contains(className);
    }

    /**
     * Listens for {@code className}, read through its {@code getServer}, {@code getPlayer}, {@code getName},
     * {@code getResetMs} and {@code isOrigin} getters, and forgets the player each time it fires. Nothing happens, and
     * false comes back, when the class or one of the getters is missing (an older BSP-Core). True once listening.
     */
    @SuppressWarnings("unchecked")
    public static synchronized boolean listenForResets(String className) {
        if (RESET_LISTENING.contains(className)) {
            return true;
        }
        java.lang.reflect.Method server, player, name, resetMs, origin;
        Class<? extends net.minecraftforge.eventbus.api.Event> type;
        try {
            Class<?> found = Class.forName(className, false, BspCore.class.getClassLoader());
            if (!net.minecraftforge.eventbus.api.Event.class.isAssignableFrom(found)) {
                return false;
            }
            type = (Class<? extends net.minecraftforge.eventbus.api.Event>) found;
            server = found.getMethod("getServer");
            player = found.getMethod("getPlayer");
            name = found.getMethod("getName");
            resetMs = found.getMethod("getResetMs");
            origin = found.getMethod("isOrigin");
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError e) {
            if (RESET_EVENT.equals(className)) {
                BSPTeleport.LOGGER.info("This BSP-Core has no player reset event: /bsp player reset will not reach BSP-Teleport");
            }
            return false;
        }
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false,
                (Class<net.minecraftforge.eventbus.api.Event>) type, e -> {
            try {
                com.mrgregles.bsp_teleport.teleport.PlayerResets.forget((net.minecraft.server.MinecraftServer) server.invoke(e), (UUID) player.invoke(e),
                        (String) name.invoke(e), (Long) resetMs.invoke(e), (Boolean) origin.invoke(e));
            } catch (ReflectiveOperationException | RuntimeException ex) {
                BSPTeleport.LOGGER.error("Could not forget a reset player: {}", ex.toString());
            }
        });
        RESET_LISTENING.add(className);
        BSPTeleport.LOGGER.info("Listening for player resets ({})", className);
        return true;
    }

    // Season reset (BSP-Core's /bsp season reset, SR15)

    /**
     * {@code getter}'s boolean answer on {@code event}, or false when it has no such public method or it fails (an older
     * BSP-Core's event lacks {@code isSeasonReset} and {@code isOrigin}).
     */
    public static boolean flag(Object event, String getter) {
        try {
            return Boolean.TRUE.equals(event.getClass().getMethod(getter).invoke(event));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** {@code getter}'s long answer on {@code event}, or 0 when it has no such public method or it fails. */
    public static long longValue(Object event, String getter) {
        try {
            return event.getClass().getMethod(getter).invoke(event) instanceof Long l ? l : 0L;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return 0L;
        }
    }

    /** BSP-Core's event for a player wiped at login after a season reset; missing from BSP-Core jars before the season reset. */
    public static final String WIPED_EVENT = "com.mrgregles.bsp_core.api.event.SeasonEvent$Wiped";

    /** Whether BSP-Core's season reset wipe is listened for. */
    public static boolean wipeListening() {
        return resetListening(WIPED_EVENT);
    }

    /**
     * Listens for {@code className}, read through its {@code getPlayer} getter, and places the player for the new season
     * each time it fires, a player who never played ({@code isNewPlayer}, only marked by BSP-Core) too ({@link com.mrgregles.bsp_teleport.teleport.SeasonResets#onWiped}). Nothing happens, and false
     * comes back, when the class or the getter is missing (an older BSP-Core). True once listening.
     */
    @SuppressWarnings("unchecked")
    public static synchronized boolean listenForWipes(String className) {
        if (RESET_LISTENING.contains(className)) {
            return true;
        }
        java.lang.reflect.Method player;
        Class<? extends net.minecraftforge.eventbus.api.Event> type;
        try {
            Class<?> found = Class.forName(className, false, BspCore.class.getClassLoader());
            if (!net.minecraftforge.eventbus.api.Event.class.isAssignableFrom(found)) {
                return false;
            }
            type = (Class<? extends net.minecraftforge.eventbus.api.Event>) found;
            player = found.getMethod("getPlayer");
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError e) {
            if (WIPED_EVENT.equals(className)) {
                BSPTeleport.LOGGER.info("This BSP-Core has no season reset: /bsp season reset will not reach BSP-Teleport");
            }
            return false;
        }
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false,
                (Class<net.minecraftforge.eventbus.api.Event>) type, e -> {
            try {
                if (player.invoke(e) instanceof ServerPlayer p) {
                    com.mrgregles.bsp_teleport.teleport.SeasonResets.onWiped(p, flag(e, "isNewPlayer"));
                }
            } catch (ReflectiveOperationException | RuntimeException ex) {
                BSPTeleport.LOGGER.error("Could not place a player wiped by the season reset: {}", ex.toString());
            }
        });
        RESET_LISTENING.add(className);
        BSPTeleport.LOGGER.info("Listening for season reset wipes ({})", className);
        return true;
    }

    // Boards on the Score Screen (R8, D85)

    /** One line of a board this mod shows on BSP-Core's Score Screens: text at the left, value at the right, an icon before the text. */
    public record BoardEntry(Component text, @Nullable Component value, ItemStack icon) {
    }

    /**
     * Registers (or replaces) a board on the client. BSP-Core reads the supplier on the render thread about once a
     * second per screen that shows the board, so it must be cheap and never block; an empty list is "nothing yet".
     */
    public static void registerBoard(ResourceLocation id, Component title, Supplier<List<BoardEntry>> lines) {
        try {
            Boards.register(id, title, lines);
        } catch (LinkageError e) {
            // A BSP-Core jar before 1.4.0 has no BspBoards: everything else works, the board is just not offered.
            BSPTeleport.LOGGER.warn("This BSP-Core has no board API (needs 1.4.0 or newer); the {} board is not registered", id);
        }
    }

    /** The only code naming {@link BspBoards}, kept in its own class so an older BSP-Core fails to load just this. */
    private static final class Boards {
        static void register(ResourceLocation id, Component title, Supplier<List<BoardEntry>> lines) {
            BspBoards.register(id, title, () -> {
                List<BoardEntry> entries = lines.get();
                List<BspBoards.BoardLine> out = new ArrayList<>(entries.size());
                for (BoardEntry e : entries) {
                    out.add(BspBoards.BoardLine.of(e.text(), e.value(), e.icon()));
                }
                return out;
            });
        }
    }

    // Players

    public static boolean isAdmin(Player player) {
        return BspPlayers.isAdmin(player);
    }

    /**
     * B39: BSP-Core's admin rule for a player who is still logging in and has no player object yet: the names in
     * {@code admins}, or every operator (level 2) when that list is empty. Mirrors {@code Admins.isAdmin(Player)}, which
     * needs the player; BSP-Core has no profile form yet (asked in Teleport - Requests for BSP-Core).
     */
    public static boolean isAdminProfile(net.minecraft.server.MinecraftServer server, com.mojang.authlib.GameProfile profile) {
        java.util.List<? extends String> admins = BSPConfig.getOr(BSPConfig.ADMINS, java.util.List.<String>of());
        if (admins.isEmpty()) {
            return server.getProfilePermissions(profile) >= 2;
        }
        for (String name : admins) {
            if (name.equalsIgnoreCase(profile.getName())) {
                return true;
            }
        }
        return false;
    }

    public static boolean isModerator(Player player) {
        return BspPlayers.isModerator(player);
    }

    /** Total Shatter Coin value the player carries, in Copper. */
    public static int coins(ServerPlayer player) {
        return BspPlayers.coinValue(player);
    }

    /** Takes coins worth {@code value} from the player; false when they cannot pay. */
    public static boolean pay(ServerPlayer player, int value) {
        return value <= 0 || BspPlayers.payCoins(player, value);
    }

    // Shatter Pieces, the bank (D163)

    /** Who the bank's log names as the other side of a teleport payment. */
    private static final String BANK_PARTY = "BSP Teleport";

    /** The player's bank balance in pieces (on a network: the last value this server read). */
    public static long pieces(ServerPlayer player) {
        return BspBank.balance(player.server, player.getUUID());
    }

    /**
     * Takes pieces from the player's bank. {@code then} runs on the server thread with true when they were taken: at once
     * on a single server, once the database has answered on a network. Nothing to pay is a success.
     */
    public static void payPieces(ServerPlayer player, long pieces, String reason, Consumer<Boolean> then) {
        if (pieces <= 0) {
            then.accept(true);
            return;
        }
        BspBank.charge(player.server, player.getUUID(), pieces, BANK_PARTY, reason, then);
    }

    /** Gives pieces back (a move that could not go on after the bank was paid); works while they are offline. */
    public static void refundPieces(net.minecraft.server.MinecraftServer server, UUID player, long pieces, String reason) {
        // B34: also used for coins turned into pieces, so the amount may pass an int.
        if (pieces > 0) {
            BspBank.credit(server, player, pieces, BANK_PARTY, reason, ok -> {
                if (!ok) {
                    BSPTeleport.LOGGER.warn("Could not give {} pieces back to {} ({})", pieces, player, reason);
                }
            });
        }
    }

    // Store credit (BSP-Core SC-1, 1.14.0): tickets marked for teleports pay pieces prices before the bank

    /**
     * What a teleport's pieces price took: {@code credit} from a store credit ticket and {@code bank} from the bank.
     * {@code receipt} is BSP-Core's receipt (kept as an Object so nothing outside {@link Credit} names a BSP-Core 1.14
     * type), or null for a payment from the bank alone.
     */
    public record Payment(long credit, long bank, String ticketName, long creditLeft, boolean ticketSpent, @Nullable Object receipt) {
        static Payment bankOnly(long pieces) {
            return new Payment(0, pieces, "", 0, false, null);
        }

        public long total() {
            return credit + bank;
        }
    }

    /** True once a BSP-Core without store credit (before 1.14.0) was found; every call then goes to the bank. */
    private static volatile boolean creditMissing;

    private static void noCredit(LinkageError e) {
        if (!creditMissing) {
            creditMissing = true;
            BSPTeleport.LOGGER.info("BSP-Core has no store credit (needs 1.14.0): teleport prices are paid from the bank ({})", e.toString());
        }
    }

    /** What the player can pay a teleport's pieces price with: the bank plus their teleport store credit. */
    public static long teleportPieces(ServerPlayer player) {
        if (!creditMissing) {
            try {
                return Credit.spendable(player);
            } catch (LinkageError e) {
                noCredit(e);
            } catch (RuntimeException e) {
                // audit: a failure in the credit check counts the bank alone rather than breaking the teleport
                BSPTeleport.LOGGER.warn("Store credit check failed for {}, counting the bank only: {}", player.getGameProfile().getName(), e.toString());
            }
        }
        return pieces(player);
    }

    /**
     * SC-1: takes a teleport's pieces price, store credit first, then the bank, all or nothing. {@code then} runs on the
     * server thread with what was taken, or null when nothing was. Nothing to pay is an empty bank payment.
     */
    public static void payTeleportPieces(ServerPlayer player, long pieces, String reason, Consumer<Payment> then) {
        if (pieces <= 0) {
            then.accept(Payment.bankOnly(0));
            return;
        }
        if (!creditMissing) {
            try {
                Credit.charge(player, pieces, reason, then);
                return;
            } catch (LinkageError e) {
                noCredit(e);
            }
        }
        payPieces(player, pieces, reason, ok -> then.accept(ok ? Payment.bankOnly(pieces) : null));
    }

    /**
     * Gives back what {@link #payTeleportPieces} took: the credit part to the ticket it came from and the bank part to
     * the bank (BSP-Core does both from the receipt; a second refund of the same receipt does nothing). Works offline.
     */
    public static void refundTeleportPieces(net.minecraft.server.MinecraftServer server, UUID player, Payment payment, String reason) {
        if (payment.receipt() != null) {
            Credit.refund(server, payment.receipt(), reason);
        } else {
            refundPieces(server, player, payment.bank(), reason);
        }
    }

    /** The only class here that names BSP-Core 1.14's store credit types, so an older BSP-Core fails only when it runs. */
    private static final class Credit {
        private static final com.mrgregles.bsp_core.api.BspStoreCredit.Use USE = com.mrgregles.bsp_core.api.BspStoreCredit.Use.TELEPORT;

        static long spendable(ServerPlayer player) {
            return com.mrgregles.bsp_core.api.BspStoreCredit.spendable(player, USE);
        }

        static void charge(ServerPlayer player, long pieces, String reason, Consumer<Payment> then) {
            com.mrgregles.bsp_core.api.BspStoreCredit.charge(player, pieces, USE, BANK_PARTY, reason, receipt -> then.accept(receipt == null ? null
                    : new Payment(receipt.credit(), receipt.bank(), receipt.ticketName(), receipt.creditLeft(), receipt.ticketSpent(), receipt)));
        }

        static void refund(net.minecraft.server.MinecraftServer server, Object receipt, String reason) {
            com.mrgregles.bsp_core.api.BspStoreCredit.refund(server, (com.mrgregles.bsp_core.api.BspStoreCredit.Receipt) receipt, reason);
        }

        /** GameTests only: a teleport ticket worth {@code pieces} in the player's inventory. */
        static net.minecraft.world.item.ItemStack testTicket(ServerPlayer player, long pieces) {
            return com.mrgregles.bsp_core.api.BspStoreCredit.testTicket(player, pieces, USE);
        }
    }

    /** GameTests only: puts a store credit ticket for teleports worth {@code pieces} in the inventory (nothing on a BSP-Core without store credit). */
    public static net.minecraft.world.item.ItemStack testTeleportTicket(ServerPlayer player, long pieces) {
        try {
            return Credit.testTicket(player, pieces);
        } catch (LinkageError e) {
            noCredit(e);
            return net.minecraft.world.item.ItemStack.EMPTY;
        }
    }

    /** Gives coins worth {@code value} Copper back into the inventory (B34: a move that did not happen). */
    public static void giveCoins(ServerPlayer player, int value) {
        if (value > 0) {
            BspPlayers.giveCoins(player, value);
        }
    }

    /** What coins worth {@code copper} turn into at the bank, for a refund to a player who is no longer here (B34). */
    public static long coinsAsPieces(int copper) {
        long rate;
        try {
            rate = BSPConfig.getOr(BSPConfig.BANK_PIECES_PER_COPPER, 1000);
        } catch (LinkageError e) {
            rate = 1000; // an older BSP-Core without the setting
        }
        return (long) Math.max(0, copper) * Math.max(1, rate);
    }

    /** An amount of pieces as players read it, for example {@code 12,500 pieces}. */
    public static String piecesText(long pieces) {
        return BspBank.format(pieces);
    }

    // Totem upgrades (R3): one home slot per Extra Homes level, 25 % off the cooldown per Swift Travel level

    public static int extraHomeSlots(ServerPlayer player) {
        return BspTotems.highestLevel(player, TotemUpgrades.Buff.EXTRA_HOMES);
    }

    public static int swiftTravelLevel(ServerPlayer player) {
        return Math.min(3, BspTotems.highestLevel(player, TotemUpgrades.Buff.SWIFT_TRAVEL));
    }

    public static int cooldownSeconds(ServerPlayer player, int base) {
        int level = Math.min(3, BspTotems.highestLevel(player, TotemUpgrades.Buff.SWIFT_TRAVEL));
        return level <= 0 ? base : (int) Math.ceil(base * (1.0 - 0.25 * level));
    }

    // Anti Totem zones (R4)

    public static boolean canTeleportFrom(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        return !BspZones.isBlocked(level, pos, BspZones.TELEPORT_OUT);
    }

    public static boolean canTeleportTo(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        return !BspZones.isBlocked(level, pos, BspZones.TELEPORT_IN);
    }

    public static boolean canSetHome(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        return !BspZones.isBlocked(level, pos, BspZones.SET_HOME);
    }

    // Raids (D18)

    /** Whether one of the player's totems, on any server of the network, is being stolen right now (R6). */
    public static boolean beingRaided(ServerPlayer player) {
        return beingRaided(player.server, player.getUUID());
    }

    public static boolean beingRaided(net.minecraft.server.MinecraftServer server, UUID owner) {
        return !BspTotems.stealsAnywhere(server, owner).isEmpty();
    }

    /**
     * Whether a spot on {@code targetServer} (the proxy name, or empty for this server) in {@code dimensionId} is
     * within {@code distance} blocks, horizontally, of one of {@code owner}'s totems being stolen right now, on any
     * server (R6). A remote steal may lag the cache by {@code storage.noticeSeconds} without Redis.
     */
    public static boolean nearRaid(net.minecraft.server.MinecraftServer server, UUID owner, String targetServer, String dimensionId, double x, double z, int distance) {
        String target = targetServer.isEmpty() ? TeleportConfig.serverName() : targetServer;
        for (BspTotems.StealAnywhere steal : BspTotems.stealsAnywhere(server, owner)) {
            if (!proxyNameFor(steal.serverId()).equals(target) || !steal.dimension().location().toString().equals(dimensionId)) {
                continue;
            }
            BlockPos t = steal.pos();
            double dx = t.getX() + 0.5 - x, dz = t.getZ() + 0.5 - z;
            if (dx * dx + dz * dz < (double) distance * distance) {
                return true;
            }
        }
        return false;
    }

    /** The same check for a spot on this server. */
    public static boolean nearRaid(ServerPlayer player, ServerLevel level, double x, double z, int distance) {
        return nearRaid(player.server, player.getUUID(), "", level.dimension().location().toString(), x, z, distance);
    }

    /**
     * Whether a spot is within {@code distance} blocks, horizontally, of <em>any</em> totem being stolen right now,
     * whoever owns it (D91: team teleports must not land behind a thief). Same server naming and cache lag as above.
     */
    public static boolean nearAnySteal(net.minecraft.server.MinecraftServer server, String targetServer, String dimensionId, double x, double z, int distance) {
        String target = targetServer.isEmpty() ? TeleportConfig.serverName() : targetServer;
        for (BspTotems.StealAnywhere steal : BspTotems.stealsAnywhere(server)) {
            if (!proxyNameFor(steal.serverId()).equals(target) || !steal.dimension().location().toString().equals(dimensionId)) {
                continue;
            }
            BlockPos t = steal.pos();
            double dx = t.getX() + 0.5 - x, dz = t.getZ() + 0.5 - z;
            if (dx * dx + dz * dz < (double) distance * distance) {
                return true;
            }
        }
        return false;
    }

    /** Seconds left of the no-teleport window after the player stole a totem; 0 when none. */
    public static long thiefBlockLeft(ServerPlayer player) {
        Long until = THIEF_UNTIL.get(player.getUUID());
        if (until == null) {
            return 0;
        }
        long left = until - System.currentTimeMillis();
        if (left <= 0) {
            THIEF_UNTIL.remove(player.getUUID());
            return 0;
        }
        return (left + 999) / 1000;
    }

    private static void onStealEnded(TotemEvent.StealEnded event) {
        if (!event.isSuccess()) {
            return;
        }
        int seconds = BSPConfig.getOr(BSPConfig.STEAL_INVINCIBILITY_SECONDS, 0);
        if (seconds > 0) {
            THIEF_UNTIL.put(event.getThief(), System.currentTimeMillis() + seconds * 1000L);
        }
    }

    // Transfers (R5)

    /** Just before a real server transfer: BSP-Core takes the carried totems along instead of placing them on logout. */
    public static void beginTransfer(ServerPlayer player) {
        BspTransfer.beginTransfer(player);
    }

    public static void endTransfer(ServerPlayer player) {
        BspTransfer.endTransfer(player);
    }

    /** Whether BSP-Core holds a transfer open for this player (between {@link #beginTransfer} and the logout or end). */
    public static boolean isTransferring(UUID player) {
        return BspTransfer.isTransferring(player);
    }

    // Seasons (D13)

    /**
     * A season's end. A season reset ({@code isSeasonReset()}, SR15) starts every player over here
     * ({@link com.mrgregles.bsp_teleport.teleport.SeasonResets#apply}); the shared rows change only on the server it was
     * typed on ({@code isOrigin()}) at once, by the others as a fallback. These and {@code getResetMs()} are read by reflection: this mod builds against a BSP-Core without them, and an
     * older BSP-Core's event answers false. Otherwise a full reset wipes every home (D13). Public for the GameTests.
     */
    public static void onSeasonEnded(SeasonEvent.Ended event) {
        if (flag(event, "isSeasonReset")) {
            com.mrgregles.bsp_teleport.teleport.SeasonResets.apply(event.getServer(), event.getEndedNumber(),
                    flag(event, "isOrigin"), longValue(event, "getResetMs"));
            return;
        }
        if (!event.isFullReset()) {
            return;
        }
        TeleportData.get(event.getServer()).clearHomes();
        Storage.wipeHomes();
        Messenger.homesWiped();
        BSPTeleport.LOGGER.info("Season {} ended with a full reset: every home wiped", event.getEndedNumber());
    }

    // Cross-server Recall (R3)

    private static void onRecall(RecallEvent.CrossServer event) {
        if (!(event.getOwner() instanceof ServerPlayer owner)) {
            return;
        }
        String target = proxyNameFor(event.getTargetServer());
        if (BspTeleportApi.get().sendToServer(owner, target)) {
            event.setHandled();
        }
    }

    // Teams (T-1 to T-3, D91 and D92)

    /** A team as the band shows it: {@code colour} is the RGB of its chat colour, {@code members} in joining order. */
    public record TeamInfo(UUID id, String name, int colour, UUID leader, List<UUID> members) {
    }

    private static final int DEFAULT_TEAM_COLOUR = 0x19D3B0;

    public static Optional<TeamInfo> teamOf(net.minecraft.server.MinecraftServer server, UUID player) {
        return BspTeams.teamOf(server, player).map(t -> {
            Integer rgb = t.colour() == null ? null : t.colour().getColor();
            return new TeamInfo(t.id(), t.name(), rgb == null ? DEFAULT_TEAM_COLOUR : rgb, t.leader(), t.members());
        });
    }

    /** The members of a team with where they are, in joining order; servers as proxy names; empty when the team is gone. */
    public static List<TeamTeleports.Mate> teamMembers(net.minecraft.server.MinecraftServer server, UUID teamId) {
        List<TeamTeleports.Mate> out = new ArrayList<>();
        for (BspTeams.Member m : BspTeams.members(server, teamId)) {
            String where = m.onlineHere() ? TeleportConfig.serverName() : m.server().isEmpty() ? "" : proxyNameFor(m.server());
            out.add(new TeamTeleports.Mate(m.uuid(), m.name(), m.leader(), m.onlineHere(), where, m.seenMs()));
        }
        return out;
    }

    /** BSP-Core's Team screen: a member pressed TELEPORT on a teammate's row. Moved or refused with a reason, it is handled. */
    private static void onTeamTeleport(TeamEvent.TeleportRequest event) {
        ServerPlayer player = event.getPlayer();
        if (player == null || event.getTarget() == null) {
            return;
        }
        event.setHandled();
        TeamTeleports.go(player, event.getTarget());
    }

    private static void onTeamCreated(TeamEvent.Created event) {
        teamChanged(event, event.getLeader());
    }

    private static void onTeamJoined(TeamEvent.Joined event) {
        teamChanged(event, event.getPlayer());
    }

    private static void onTeamLeft(TeamEvent.Left event) {
        teamChanged(event, event.getPlayer());
    }

    private static void onTeamLeaderChanged(TeamEvent.LeaderChanged event) {
        teamChanged(event, null);
    }

    private static void onTeamDisbanded(TeamEvent.Disbanded event) {
        teamChanged(event, null);
    }

    /** Refreshes the band's TEAM tab for every member online here, plus the player the change was about (D92). */
    private static void teamChanged(TeamEvent event, @Nullable UUID also) {
        LinkedHashSet<UUID> who = new LinkedHashSet<>();
        if (also != null) {
            who.add(also);
        }
        BspTeams.team(event.getServer(), event.getTeamId()).ifPresent(t -> who.addAll(t.members()));
        com.mrgregles.bsp_teleport.band.BandService.refreshTeam(event.getServer(), who);
    }

    // Alliances (BSP-Core's A-1 to A-3, D167 to D171)

    /** Whether two players are allies: in two different teams of the same alliance (teammates are not). */
    public static boolean allied(net.minecraft.server.MinecraftServer server, UUID a, UUID b) {
        return BspTeams.allied(server, a, b);
    }

    /** The name of the player's alliance, or "" when their team is in none. */
    public static String allianceName(net.minecraft.server.MinecraftServer server, UUID player) {
        return BspTeams.allianceOf(server, player).map(BspTeams.Alliance::name).orElse("");
    }

    /** Whether the player is the thief of a steal running anywhere on the network. */
    public static boolean isStealing(net.minecraft.server.MinecraftServer server, UUID player) {
        for (BspTotems.StealAnywhere steal : BspTotems.stealsAnywhere(server)) {
            if (player.equals(steal.thief())) {
                return true;
            }
        }
        return false;
    }

    /** The player's allies with where they are; servers as proxy names, "" when offline. */
    public static List<com.mrgregles.bsp_teleport.team.AllyTeleports.Ally> allies(net.minecraft.server.MinecraftServer server, UUID player) {
        List<com.mrgregles.bsp_teleport.team.AllyTeleports.Ally> out = new ArrayList<>();
        for (BspTeams.Ally a : BspTeams.allies(server, player)) {
            boolean here = server.getPlayerList().getPlayer(a.uuid()) != null;
            String where = here ? TeleportConfig.serverName() : a.server().isEmpty() ? "" : proxyNameFor(a.server());
            Integer rgb = a.colour() == null ? null : a.colour().getColor();
            out.add(new com.mrgregles.bsp_teleport.team.AllyTeleports.Ally(a.uuid(), a.name(), a.teamName(), rgb == null ? DEFAULT_TEAM_COLOUR : rgb,
                    here, where, a.dimension(), a.pos().orElse(null), a.seenMs()));
        }
        return out;
    }

    /** BSP-Core's ALLIES page: a player pressed TELEPORT on an ally's row. The ally is asked first; always handled. */
    private static void onAllyTeleport(TeamEvent.AllyTeleportRequest event) {
        ServerPlayer player = event.getPlayer();
        event.setHandled();
        if (player != null && event.getTarget() != null) {
            com.mrgregles.bsp_teleport.team.AllyTeleports.ask(player, event.getTarget());
        }
    }

    private static void onAllied(TeamEvent.Allied event) {
        allianceChanged(event.getServer());
    }

    private static void onAllianceLeft(TeamEvent.AllianceLeft event) {
        allianceChanged(event.getServer());
    }

    /** Also fired, with no AllianceLeft first, when a team steals from one it left within {@code alliance.leftStealHours}. */
    private static void onAllianceBroken(TeamEvent.AllianceBroken event) {
        allianceChanged(event.getServer());
    }

    /**
     * An alliance changed on this server: asks and warm-ups between players no longer allied end, and every open band
     * here refreshes (refresh-only, so closed screens ignore it). Changes made on other servers fire nothing here; the
     * ask and the move check {@link #allied} again on accept and when the warm-up ends.
     */
    private static void allianceChanged(net.minecraft.server.MinecraftServer server) {
        com.mrgregles.bsp_teleport.team.AllyTeleports.recheck(server);
        List<UUID> online = new ArrayList<>();
        server.getPlayerList().getPlayers().forEach(p -> online.add(p.getUUID()));
        com.mrgregles.bsp_teleport.band.BandService.refreshTeam(server, online);
    }

    /**
     * BSP-Core names servers by its {@code storage.serverId}; the proxy by {@code network.serverName}. Config
     * {@code network.serverAliases} maps one to the other as {@code bspCoreId=proxyName}; unmapped ids are used as they are.
     */
    static String proxyNameFor(String bspCoreServerId) {
        for (String alias : TeleportConfig.getOr(TeleportConfig.SERVER_ALIASES, List.of())) {
            int eq = alias.indexOf('=');
            if (eq > 0 && alias.substring(0, eq).trim().equals(bspCoreServerId)) {
                return alias.substring(eq + 1).trim();
            }
        }
        return bspCoreServerId;
    }

    public static Optional<String> describeSteal(ServerPlayer player) {
        return BspTotems.stealsAnywhere(player.server, player.getUUID()).stream().findFirst()
                .map(s -> s.thiefName() + " at " + s.pos().toShortString() + " on " + proxyNameFor(s.serverId()));
    }
}
