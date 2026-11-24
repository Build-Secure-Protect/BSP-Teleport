package com.mrgregles.bsp_teleport.gametest;

import com.mrgregles.bsp_core.api.event.SeasonEvent;
import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.access.AccessGrant;
import com.mrgregles.bsp_teleport.access.AccessService;
import com.mrgregles.bsp_teleport.api.Destination;
import com.mrgregles.bsp_teleport.compat.BspCore;
import com.mrgregles.bsp_teleport.data.Position;
import com.mrgregles.bsp_teleport.data.TeleportData;
import com.mrgregles.bsp_teleport.data.Warp;
import com.mrgregles.bsp_teleport.request.TeleportRequests;
import com.mrgregles.bsp_teleport.teleport.PendingLandings;
import com.mrgregles.bsp_teleport.teleport.SeasonResets;
import com.mrgregles.bsp_teleport.teleport.Teleports;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * SR15: BSP-Core's season reset starts every player over here. The handler is reached through
 * {@link BspCore#onSeasonEnded} with a stand-in for BSP-Core's event (this mod builds against a BSP-Core whose event
 * has no {@code isSeasonReset} or {@code isOrigin}), with the shared wipe and the move swapped for recorders. A season
 * reset forgets every player on this server, so each test has a batch of its own and runs alone. The SQL and the Redis
 * notices need a network and are the owner's check.
 */
@GameTestHolder(BSPTeleport.MODID)
@PrefixGameTestTemplate(false)
public class SeasonResetGameTests {
    private static final Position SPOT = new Position("", "minecraft:overworld", 12.5, 64, -3.5, 0f, 0f);

    /** BSP-Core's season end as a season reset posts it, the two new getters given here. */
    public static class FakeSeasonReset extends SeasonEvent.Ended {
        private final boolean seasonReset;
        private final boolean origin;
        private final long resetMs;

        public FakeSeasonReset(MinecraftServer server, int endedNumber, boolean seasonReset, boolean origin, long resetMs) {
            super(server, endedNumber, true, "season_reset_test");
            this.seasonReset = seasonReset;
            this.origin = origin;
            this.resetMs = resetMs;
        }

        public long getResetMs() {
            return resetMs;
        }

        public boolean isSeasonReset() {
            return seasonReset;
        }

        public boolean isOrigin() {
            return origin;
        }
    }

    /** What the recorders saw: shared wipes run now, fallbacks put off, logout spots emptied, and the cutoff of the last wipe. */
    private static final class Seen {
        int wipes;
        final List<Runnable> fallbacks = new ArrayList<>();
        final List<UUID> spotsCleared = new ArrayList<>();
        long cutoff;
    }

    /** Swaps the shared wipe, the fallback timer, the logout-spot clear and the move for recorders, runs {@code body}, puts them back. */
    private static void recording(Seen seen, List<ServerPlayer> placed, Runnable body) {
        SeasonResets.SharedWipe wipe = SeasonResets.sharedWipe;
        Consumer<ServerPlayer> placer = SeasonResets.placer;
        Consumer<Runnable> later = SeasonResets.fallbackLater;
        BiConsumer<UUID, Long> clear = SeasonResets.offlineClear;
        SeasonResets.sharedWipe = (n, cutoff, done, failed) -> {
            seen.wipes++;
            seen.cutoff = cutoff;
        };
        SeasonResets.placer = placed::add;
        SeasonResets.fallbackLater = seen.fallbacks::add;
        SeasonResets.offlineClear = (id, upTo) -> seen.spotsCleared.add(id);
        try {
            body.run();
        } finally {
            SeasonResets.sharedWipe = wipe;
            SeasonResets.placer = placer;
            SeasonResets.fallbackLater = later;
            SeasonResets.offlineClear = clear;
        }
    }

    /** Gives the player a home, a grant, a logout spot, the ignore, a name, a cooldown, a /back spot, a landing and a tpa request. */
    private static void fill(MinecraftServer server, ServerPlayer player, String friend) {
        UUID id = player.getUUID();
        String name = player.getGameProfile().getName();
        TeleportData data = TeleportData.get(server);
        data.setHome(id, "base", SPOT);
        data.replaceAccess(id, List.of(new AccessGrant(id, AccessGrant.Kind.SERVER, "BSP-Elsewhere", AccessGrant.Tier.FULL, 0, System.currentTimeMillis())));
        data.setOffline(id, SPOT);
        data.setIgnoring(id, true);
        data.rememberName(id, name);
        Teleports.restore(id, System.currentTimeMillis() + 600_000L, SPOT);
        PendingLandings.expect(id, new Destination("", "minecraft:overworld", 1.5, 64, 1.5, ""));
        TeleportRequests.testOpen(name, friend, SPOT);
    }

    private static void cleanUp(MinecraftServer server, ServerPlayer... players) {
        for (ServerPlayer p : players) {
            TeleportData.get(server).forgetPlayer(p.getUUID());
            Teleports.forget(p.getUUID());
            PendingLandings.forget(p.getUUID());
            TeleportRequests.forget(p.getGameProfile().getName());
            SeasonResets.loggedOut(p.getUUID());
            SeasonResets.leaving(p.getUUID());
        }
    }

    @GameTest(template = "empty", batch = "season_reset_every_player")
    public static void a_season_reset_forgets_every_players_local_data(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TeleportData data = TeleportData.get(server);
        ServerPlayer here = TestPlayers.newPlayer(h);
        ServerPlayer away = TestPlayers.newPlayer(h);
        String warp = "season_reset_warp";
        Seen seen = new Seen();
        List<ServerPlayer> placed = new ArrayList<>();
        try {
            fill(server, here, "sr_friend_a");
            fill(server, away, "sr_friend_b");
            data.setWarp(new Warp(warp, SPOT, 0, false));
            if (Teleports.cooldownLeft(here) <= 0 || Teleports.back(away) == null || !PendingLandings.isExpected(away.getUUID())) {
                h.fail("the test could not set the players' data up");
                return;
            }
            SeasonResets.Result[] r = new SeasonResets.Result[1];
            recording(seen, placed, () -> r[0] = SeasonResets.apply(server, 7, false, 0L, List.of(here)));
            if (seen.wipes != 0 || r[0].sharedWipe() || !r[0].fallback() || seen.fallbacks.size() != 1) {
                h.fail("a server that only heard of the reset leaves the shared rows to the origin, with a fallback for later: " + r[0]);
                return;
            }
            recording(seen, placed, () -> seen.fallbacks.get(0).run());
            if (seen.wipes != 1) {
                h.fail("the fallback runs the shared wipe (it does nothing when the origin's is done)");
                return;
            }
            if (r[0].homes() < 2 || r[0].grants() < 2 || r[0].offline() < 2 || r[0].online() != 1) {
                h.fail("the counts are of what went: " + r[0]);
                return;
            }
            for (ServerPlayer p : List.of(here, away)) {
                UUID id = p.getUUID();
                String name = p.getGameProfile().getName();
                if (!data.homesOf(id).isEmpty() || !data.accessOf(id).isEmpty() || !AccessService.grantsOf(server, id).isEmpty() || data.offline(id) != null) {
                    h.fail("homes, access grants and logout spots go for every player, online or not");
                    return;
                }
                if (Teleports.cooldownLeft(p) != 0 || Teleports.back(p) != null || PendingLandings.isExpected(id) || TeleportRequests.hasOpen(name)) {
                    h.fail("cooldowns, /back spots, landings and tpa requests go for every player");
                    return;
                }
                if (!data.isIgnoring(id) || !id.equals(data.findByName(name))) {
                    h.fail("the tpa ignore and the name stay");
                    return;
                }
            }
            if (data.warp(warp) == null) {
                h.fail("warps stay");
                return;
            }
            if (!placed.isEmpty()) {
                h.fail("nobody is moved at the reset itself (BSP-Core sends them off; they are placed at their next login)");
                return;
            }
            h.succeed();
        } finally {
            data.deleteWarp(warp);
            cleanUp(server, here, away);
        }
    }

    @GameTest(template = "empty", batch = "season_reset_origin")
    public static void only_the_server_it_was_typed_on_wipes_the_shared_rows(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        ServerPlayer player = TestPlayers.newPlayer(h);
        Seen seen = new Seen();
        try {
            fill(server, player, "sr_friend_c");
            long resetMs = System.currentTimeMillis() - 2_000L;
            recording(seen, new ArrayList<>(), () -> BspCore.onSeasonEnded(new FakeSeasonReset(server, 7, true, true, resetMs)));
            if (seen.wipes != 1 || !seen.fallbacks.isEmpty()) {
                h.fail("the origin runs the shared wipe at once, with no fallback: " + seen.wipes);
                return;
            }
            if (seen.cutoff != resetMs + com.mrgregles.bsp_teleport.teleport.PlayerResets.GRACE_MS) {
                h.fail("the wipe is bounded by BSP-Core's reset time plus the grace: " + seen.cutoff);
                return;
            }
            if (!TeleportData.get(server).homesOf(player.getUUID()).isEmpty() || Teleports.cooldownLeft(player) != 0) {
                h.fail("the origin forgets its own copies too");
                return;
            }
            recording(seen, new ArrayList<>(), () -> BspCore.onSeasonEnded(new FakeSeasonReset(server, 7, true, false, resetMs)));
            if (seen.wipes != 1 || seen.fallbacks.size() != 1) {
                h.fail("a server that heard of it does not, it only keeps a fallback: " + seen.wipes);
                return;
            }
            h.succeed();
        } finally {
            cleanUp(server, player);
        }
    }

    @GameTest(template = "empty", batch = "season_reset_not_one")
    public static void a_full_reset_or_an_older_bsp_core_is_not_a_season_reset(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TeleportData data = TeleportData.get(server);
        ServerPlayer player = TestPlayers.newPlayer(h);
        UUID id = player.getUUID();
        Seen seen = new Seen();
        try {
            fill(server, player, "sr_friend_d");
            // BSP-Core's own event: before the season reset it has no isSeasonReset, since then it answers false here
            recording(seen, new ArrayList<>(), () -> BspCore.onSeasonEnded(new SeasonEvent.Ended(server, 7, false, "season_reset_test")));
            if (seen.wipes != 0 || data.homesOf(id).isEmpty() || data.accessOf(id).isEmpty() || Teleports.cooldownLeft(player) <= 0) {
                h.fail("a plain season end changes nothing here");
                return;
            }
            recording(seen, new ArrayList<>(), () -> BspCore.onSeasonEnded(new FakeSeasonReset(server, 7, false, true, 0L)));
            if (seen.wipes != 0 || !data.homesOf(id).isEmpty()) {
                h.fail("a full reset wipes the homes only (D13), not the season reset's rows");
                return;
            }
            if (data.accessOf(id).isEmpty() || data.offline(id) == null || Teleports.cooldownLeft(player) <= 0 || Teleports.back(player) == null) {
                h.fail("a full reset keeps grants, logout spots, cooldowns and /back");
                return;
            }
            h.succeed();
        } finally {
            cleanUp(server, player);
        }
    }

    @GameTest(template = "empty", batch = "season_reset_logout")
    public static void the_logout_a_season_reset_sends_leaves_no_logout_spot(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TeleportData data = TeleportData.get(server);
        ServerPlayer player = TestPlayers.newPlayer(h);
        UUID id = player.getUUID();
        try {
            recording(new Seen(), new ArrayList<>(), () -> SeasonResets.apply(server, 7, false, 0L, List.of(player)));
            PendingLandings.onPlayerLoggedOut(new PlayerEvent.PlayerLoggedOutEvent(player));
            if (data.offline(id) != null) {
                h.fail("the logout the reset sent them off with saves no logout spot");
                return;
            }
            PendingLandings.onPlayerLoggedOut(new PlayerEvent.PlayerLoggedOutEvent(player));
            if (data.offline(id) == null) {
                h.fail("a later logout saves it as before");
                return;
            }
            // A server that hears late: the proxy sent the player off first, and the spot written then is emptied.
            ServerPlayer early = TestPlayers.newPlayer(h);
            long resetMs = System.currentTimeMillis() - 1_000L;
            PendingLandings.onPlayerLoggedOut(new PlayerEvent.PlayerLoggedOutEvent(early));
            Seen seen = new Seen();
            SeasonResets.Result[] r = new SeasonResets.Result[1];
            recording(seen, new ArrayList<>(), () -> r[0] = SeasonResets.apply(server, 7, false, resetMs, List.of()));
            if (!seen.spotsCleared.contains(early.getUUID()) || r[0].lateSpots() < 1 || data.offline(early.getUUID()) != null) {
                h.fail("a logout spot written here since the reset is emptied in the database and here: " + r[0]);
                return;
            }
            seen.spotsCleared.clear();
            recording(seen, new ArrayList<>(), () -> SeasonResets.apply(server, 7, false, System.currentTimeMillis() + 60_000L, List.of()));
            if (seen.spotsCleared.contains(early.getUUID())) {
                h.fail("a logout from before the reset is left alone");
                return;
            }
            cleanUp(server, early);
            h.succeed();
        } finally {
            cleanUp(server, player);
        }
    }

    @GameTest(template = "empty", batch = "season_reset_wiped")
    public static void a_player_wiped_at_login_starts_at_the_network_spawn(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TeleportData data = TeleportData.get(server);
        ServerPlayer player = TestPlayers.newPlayer(h);
        ServerPlayer arrived = TestPlayers.newPlayer(h);
        UUID id = player.getUUID();
        List<ServerPlayer> placed = new ArrayList<>();
        try {
            recording(new Seen(), placed, () -> {
                SeasonResets.onWiped(player, false);
                // the login's read of a database the shared wipe had not reached yet answers after the wipe event
                Teleports.restore(id, System.currentTimeMillis() + 600_000L, SPOT);
                if (!SeasonResets.placeDue(id) || !placed.isEmpty()) {
                    throw new IllegalStateException("the placement waits a moment after the wipe");
                }
                // leaving before the move: no logout spot, and the placement waits for their next login here
                PendingLandings.onPlayerLoggedOut(new PlayerEvent.PlayerLoggedOutEvent(player));
                if (data.offline(id) != null || !SeasonResets.placeDue(id)) {
                    throw new IllegalStateException("a logout before the placement leaves no spot and keeps the placement due");
                }
                SeasonResets.settleNow(player);
            });
            if (placed.size() != 1 || placed.get(0) != player) {
                h.fail("the player is placed at the network spawn: " + placed);
                return;
            }
            if (Teleports.cooldownLeft(player) != 0 || Teleports.back(player) != null) {
                h.fail("what this server read of them at the login goes, even when the read came after the wipe");
                return;
            }
            // an arrival by a landing is left where it landed
            PendingLandings.testLanded(arrived.getUUID());
            recording(new Seen(), new ArrayList<>(), () -> SeasonResets.onWiped(arrived, false));
            if (SeasonResets.placeDue(arrived.getUUID())) {
                h.fail("a player who arrived by a landing is not placed again");
                return;
            }
            h.succeed();
        } catch (IllegalStateException e) {
            h.fail(e.getMessage());
        } finally {
            cleanUp(server, player, arrived);
        }
    }

    /** BSP-Core's {@code SeasonEvent.Wiped} as this mod reads it: {@code getPlayer} and {@code isNewPlayer}. */
    public static class FakeWipedEvent extends Event {
        private final ServerPlayer player;
        private final boolean newPlayer;

        public FakeWipedEvent() {
            this(null, false);
        }

        public FakeWipedEvent(ServerPlayer player, boolean newPlayer) {
            this.player = player;
            this.newPlayer = newPlayer;
        }

        public ServerPlayer getPlayer() {
            return player;
        }

        public boolean isNewPlayer() {
            return newPlayer;
        }
    }

    @GameTest(template = "empty", batch = "season_reset_listener")
    public static void the_wipe_listener_reads_the_event_by_class_name_and_needs_it(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        boolean present;
        try {
            Class.forName(BspCore.WIPED_EVENT, false, BspCore.class.getClassLoader());
            present = true;
        } catch (ClassNotFoundException e) {
            present = false;
        }
        if (BspCore.wipeListening() != present) {
            h.fail("the listener is on exactly when this BSP-Core has the wipe event (present: " + present + ")");
            return;
        }
        String missing = "com.mrgregles.bsp_core.api.event.NoSuchWipedEvent";
        if (BspCore.listenForWipes(missing) || BspCore.listenForWipes("java.lang.String") || BspCore.resetListening(missing)) {
            h.fail("a missing class, or one that is not an event, registers nothing");
            return;
        }
        String fake = FakeWipedEvent.class.getName();
        if (!BspCore.listenForWipes(fake) || !BspCore.listenForWipes(fake) || !BspCore.resetListening(fake)) {
            h.fail("an event class with the getter is listened for");
            return;
        }
        ServerPlayer player = TestPlayers.newPlayer(h);
        ServerPlayer neverPlayed = TestPlayers.newPlayer(h);
        List<ServerPlayer> placed = new ArrayList<>();
        try {
            recording(new Seen(), placed, () -> {
                MinecraftForge.EVENT_BUS.post(new FakeWipedEvent(player, false));
                SeasonResets.settleNow(player);
            });
            if (placed.size() != 1 || placed.get(0) != player) {
                h.fail("the event reaches the handler through the getter, once however often it was registered: " + placed);
                return;
            }
            // BSP-Core only marks a player who never played, and posts the event for them too (isNewPlayer)
            Teleports.restore(neverPlayed.getUUID(), System.currentTimeMillis() + 600_000L, SPOT);
            recording(new Seen(), placed, () -> {
                MinecraftForge.EVENT_BUS.post(new FakeWipedEvent(neverPlayed, true));
                SeasonResets.settleNow(neverPlayed);
            });
            if (placed.size() != 2 || placed.get(1) != neverPlayed || Teleports.cooldownLeft(neverPlayed) != 0 || Teleports.back(neverPlayed) != null) {
                h.fail("a player who never played is placed at the network spawn as well, their cooldown and /back gone: " + placed);
                return;
            }
            h.succeed();
        } finally {
            cleanUp(server, player, neverPlayed);
        }
    }
}
