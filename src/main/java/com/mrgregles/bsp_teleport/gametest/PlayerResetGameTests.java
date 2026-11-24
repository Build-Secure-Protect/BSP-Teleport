package com.mrgregles.bsp_teleport.gametest;

import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.access.AccessGrant;
import com.mrgregles.bsp_teleport.access.AccessService;
import com.mrgregles.bsp_teleport.api.Destination;
import com.mrgregles.bsp_teleport.compat.BspCore;
import com.mrgregles.bsp_teleport.data.Home;
import com.mrgregles.bsp_teleport.data.Position;
import com.mrgregles.bsp_teleport.data.TeleportData;
import com.mrgregles.bsp_teleport.data.Warp;
import com.mrgregles.bsp_teleport.request.TeleportRequests;
import com.mrgregles.bsp_teleport.teleport.PendingLandings;
import com.mrgregles.bsp_teleport.teleport.PlayerResets;
import com.mrgregles.bsp_teleport.teleport.Teleports;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * PR20: BSP-Core's player reset forgets the player here. The handler is called directly (this mod builds against a
 * BSP-Core without the event), with the shared delete and the move swapped for recorders. The SQL itself and the Redis
 * notices need a network and are the owner's check.
 */
@GameTestHolder(BSPTeleport.MODID)
@PrefixGameTestTemplate(false)
public class PlayerResetGameTests {
    private static final Position SPOT = new Position("", "minecraft:overworld", 12.5, 64, -3.5, 0f, 0f);

    /** One call of the shared delete. */
    private record Delete(UUID id, long cutoffMs, @Nullable String rejoinName, boolean fresh) {
    }

    /** Swaps the shared delete and the move for recorders, runs {@code body}, puts them back. */
    private static void recording(List<Delete> deletes, List<ServerPlayer> placed, Runnable body) {
        PlayerResets.SharedDelete delete = PlayerResets.sharedDelete;
        Consumer<ServerPlayer> placer = PlayerResets.placer;
        PlayerResets.sharedDelete = (id, cutoff, rejoin, fresh, done, failed) -> deletes.add(new Delete(id, cutoff, rejoin, fresh));
        PlayerResets.placer = placed::add;
        try {
            body.run();
        } finally {
            PlayerResets.sharedDelete = delete;
            PlayerResets.placer = placer;
        }
    }

    private static long count(List<Delete> deletes, UUID id) {
        return deletes.stream().filter(d -> d.id().equals(id)).count();
    }

    /** Gives the player a home, a grant, a logout spot, the ignore, a name, a cooldown, a /back spot, a landing and tpa requests. */
    private static void fill(MinecraftServer server, ServerPlayer player, String friend, long grantedMs) {
        UUID id = player.getUUID();
        String name = player.getGameProfile().getName();
        TeleportData data = TeleportData.get(server);
        data.setHome(id, "base", SPOT);
        data.replaceAccess(id, List.of(new AccessGrant(id, AccessGrant.Kind.SERVER, "BSP-Elsewhere", AccessGrant.Tier.FULL, 0, grantedMs)));
        data.setOffline(id, SPOT);
        data.setIgnoring(id, true);
        data.rememberName(id, name);
        Teleports.restore(id, System.currentTimeMillis() + 600_000L, SPOT);
        PendingLandings.expect(id, new Destination("", "minecraft:overworld", 1.5, 64, 1.5, ""));
        TeleportRequests.testOpen(name, friend, SPOT); // to them
        TeleportRequests.testOpen(friend, name, SPOT); // from them
    }

    private static void cleanUp(MinecraftServer server, ServerPlayer player, String friend) {
        TeleportData.get(server).forgetPlayer(player.getUUID());
        Teleports.forget(player.getUUID());
        PendingLandings.forget(player.getUUID());
        TeleportRequests.forget(player.getGameProfile().getName());
        TeleportRequests.forget(friend);
    }

    @GameTest(template = "empty")
    public static void a_reset_forgets_the_players_local_data_and_nobody_elses(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TeleportData data = TeleportData.get(server);
        ServerPlayer player = TestPlayers.newPlayer(h);
        ServerPlayer other = TestPlayers.newPlayer(h);
        UUID id = player.getUUID();
        String name = player.getGameProfile().getName();
        String friend = other.getGameProfile().getName();
        String warp = "reset_test_warp";
        List<Delete> deletes = new ArrayList<>();
        try {
            fill(server, player, friend, System.currentTimeMillis());
            data.setHome(other.getUUID(), "theirs", SPOT);
            data.setWarp(new Warp(warp, SPOT, 0, false));
            if (Teleports.cooldownLeft(player) <= 0 || Teleports.back(player) == null || !PendingLandings.isExpected(id) || !TeleportRequests.hasOpen(name)) {
                h.fail("the test could not set the player's data up");
                return;
            }
            PlayerResets.Result[] r = new PlayerResets.Result[1];
            recording(deletes, new ArrayList<>(), () -> r[0] = PlayerResets.forget(server, id, name, System.currentTimeMillis(), false, null, null));
            if (!r[0].applied() || r[0].placing() || r[0].keptNew()) {
                h.fail("a reset of a player who is not here is applied and moves nobody: " + r[0]);
                return;
            }
            if (!data.homesOf(id).isEmpty() || !data.accessOf(id).isEmpty() || !AccessService.grantsOf(server, id).isEmpty()) {
                h.fail("homes and access grants are forgotten");
                return;
            }
            if (data.offline(id) != null || data.isIgnoring(id) || data.nameOf(id) != null || id.equals(data.findByName(name))) {
                h.fail("the logout spot, the tpa ignore and the name are forgotten");
                return;
            }
            if (Teleports.cooldownLeft(player) != 0 || Teleports.back(player) != null) {
                h.fail("the cooldown and /back are forgotten");
                return;
            }
            if (PendingLandings.isExpected(id)) {
                h.fail("a landing announced for them is dropped");
                return;
            }
            if (TeleportRequests.hasOpen(name) || TeleportRequests.hasOpen(friend)) {
                h.fail("tpa requests to them and from them are dropped");
                return;
            }
            if (data.homesOf(other.getUUID()).size() != 1 || data.warp(warp) == null) {
                h.fail("other players' homes and the warps stay");
                return;
            }
            if (count(deletes, id) != 1 || deletes.get(0).rejoinName() != null) {
                h.fail("the shared rows are deleted once, with no user row written back for a player who is not here: " + deletes);
                return;
            }
            h.succeed();
        } finally {
            cleanUp(server, player, friend);
            data.forgetPlayer(other.getUUID());
            data.deleteWarp(warp);
        }
    }

    @GameTest(template = "empty")
    public static void every_server_deletes_the_shared_rows_from_before_the_reset(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        long resetMs = System.currentTimeMillis();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        List<Delete> deletes = new ArrayList<>();
        recording(deletes, new ArrayList<>(), () -> {
            PlayerResets.forget(server, a, "tp_reset_a", resetMs, false, null, null);
            PlayerResets.forget(server, b, "tp_reset_b", resetMs, true, null, null);
        });
        if (count(deletes, a) != 1 || count(deletes, b) != 1) {
            h.fail("the origin and every other server the reset reaches delete the shared rows: " + deletes);
            return;
        }
        for (Delete d : deletes) {
            if (d.cutoffMs() != resetMs + PlayerResets.GRACE_MS) {
                h.fail("the delete is bounded by the reset time plus the grace: " + d);
                return;
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void a_repeat_or_an_older_reset_does_nothing(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TeleportData data = TeleportData.get(server);
        ServerPlayer player = TestPlayers.newPlayer(h);
        UUID id = player.getUUID();
        String name = player.getGameProfile().getName();
        long resetMs = System.currentTimeMillis();
        List<Delete> deletes = new ArrayList<>();
        try {
            fill(server, player, "tp_reset_friend", resetMs);
            recording(deletes, new ArrayList<>(), () -> {
                PlayerResets.forget(server, id, name, resetMs, true, null, null);
                // the new player makes a home and sets the ignore; then the same reset reaches this server again
                data.setHome(id, "fresh", SPOT);
                data.setIgnoring(id, true);
                PlayerResets.Result again = PlayerResets.forget(server, id, name, resetMs, true, null, null);
                PlayerResets.Result older = PlayerResets.forget(server, id, name, resetMs - 60_000L, true, null, null);
                if (again.applied() || older.applied() || count(deletes, id) != 1) {
                    throw new IllegalStateException("a repeat and an older reset do nothing, the shared delete included: " + again + ", " + older + ", " + deletes);
                }
                if (data.home(id, "fresh") == null || !data.isIgnoring(id)) {
                    throw new IllegalStateException("what the player made since the reset stays");
                }
                PlayerResets.Result newer = PlayerResets.forget(server, id, name, System.currentTimeMillis() + 60_000L, true, null, null);
                if (!newer.applied() || data.home(id, "fresh") != null || count(deletes, id) != 2) {
                    throw new IllegalStateException("a later reset of the same player is applied: " + newer);
                }
            });
            h.succeed();
        } catch (IllegalStateException e) {
            h.fail(e.getMessage());
        } finally {
            cleanUp(server, player, "tp_reset_friend");
        }
    }

    @GameTest(template = "empty")
    public static void a_player_online_through_the_reset_is_forgotten_and_placed(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TeleportData data = TeleportData.get(server);
        ServerPlayer player = TestPlayers.newPlayer(h);
        UUID id = player.getUUID();
        String name = player.getGameProfile().getName();
        long resetMs = System.currentTimeMillis();
        List<Delete> deletes = new ArrayList<>();
        List<ServerPlayer> placed = new ArrayList<>();
        try {
            fill(server, player, "tp_reset_friend2", resetMs - 60_000L);
            PlayerResets.Result[] r = new PlayerResets.Result[1];
            recording(deletes, placed, () -> r[0] = PlayerResets.forget(server, id, name, resetMs, false, player, resetMs - 30_000L));
            if (!r[0].applied() || !r[0].placing() || r[0].keptNew() || placed.size() != 1 || placed.get(0) != player) {
                h.fail("a player who logged in before the reset is placed at the network spawn: " + r[0] + ", " + placed);
                return;
            }
            if (!data.homesOf(id).isEmpty() || !data.accessOf(id).isEmpty() || data.isIgnoring(id) || data.offline(id) != null) {
                h.fail("their homes, grants, ignore and logout spot are forgotten");
                return;
            }
            if (Teleports.cooldownLeft(player) != 0 || Teleports.back(player) != null || TeleportRequests.hasOpen(name)) {
                h.fail("their cooldown, /back and requests are forgotten");
                return;
            }
            if (!name.equals(data.nameOf(id))) {
                h.fail("the name of a player still here is kept for lookups");
                return;
            }
            if (count(deletes, id) != 1 || !name.equals(deletes.get(0).rejoinName()) || !deletes.get(0).fresh()) {
                h.fail("their user row comes back, emptied, after the delete: " + deletes);
                return;
            }
            h.succeed();
        } finally {
            cleanUp(server, player, "tp_reset_friend2");
        }
    }

    @GameTest(template = "empty")
    public static void a_player_who_logged_in_since_keeps_what_they_made(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TeleportData data = TeleportData.get(server);
        ServerPlayer player = TestPlayers.newPlayer(h);
        UUID id = player.getUUID();
        String name = player.getGameProfile().getName();
        // A reset a minute from now, so everything made now is from before it.
        long resetMs = System.currentTimeMillis() + 60_000L;
        long after = resetMs + PlayerResets.GRACE_MS;
        List<Delete> deletes = new ArrayList<>();
        List<ServerPlayer> placed = new ArrayList<>();
        try {
            fill(server, player, "tp_reset_friend3", resetMs - 60_000L);
            data.putHome(id, "new", new Home("new", SPOT, after));
            List<AccessGrant> grants = new ArrayList<>(data.accessOf(id));
            grants.add(new AccessGrant(id, AccessGrant.Kind.SERVER, "BSP-Newer", AccessGrant.Tier.MAIN, 0, after));
            data.replaceAccess(id, grants);
            PlayerResets.Result[] r = new PlayerResets.Result[1];
            recording(deletes, placed, () -> r[0] = PlayerResets.forget(server, id, name, resetMs, false, player, resetMs + 1_000L));
            if (!r[0].applied() || r[0].placing() || !r[0].keptNew() || !placed.isEmpty()) {
                h.fail("a player who logged in since the reset is the new player and is not moved: " + r[0]);
                return;
            }
            if (data.home(id, "base") != null || data.home(id, "new") == null) {
                h.fail("homes from before the reset go, the new player's stay");
                return;
            }
            List<AccessGrant> left = data.accessOf(id);
            if (left.size() != 1 || !left.get(0).target().equals("BSP-Newer")) {
                h.fail("grants from before the reset go, the new player's stay: " + left);
                return;
            }
            if (Teleports.cooldownLeft(player) <= 0 || Teleports.back(player) == null || !data.isIgnoring(id) || !TeleportRequests.hasOpen(name)) {
                h.fail("their cooldown, /back, ignore and requests are the new player's and stay");
                return;
            }
            if (count(deletes, id) != 1 || !name.equals(deletes.get(0).rejoinName()) || deletes.get(0).fresh()) {
                h.fail("the shared delete runs and their user row is written back as it is: " + deletes);
                return;
            }
            h.succeed();
        } finally {
            cleanUp(server, player, "tp_reset_friend3");
        }
    }

    @GameTest(template = "empty")
    public static void a_player_dead_at_the_move_is_placed_after_their_respawn(GameTestHelper h) {
        ServerPlayer player = TestPlayers.newPlayer(h);
        player.setHealth(0f);
        PlayerResets.placeNew(player);
        if (!PlayerResets.waitsForRespawn(player.getUUID())) {
            h.fail("a dead player waits for their respawn to be placed");
            return;
        }
        if (PlayerResets.onlineThroughReset(null, 1_000L) || PlayerResets.onlineThroughReset(2_000L, 1_000L) || !PlayerResets.onlineThroughReset(500L, 1_000L)) {
            h.fail("only a login before the reset counts as online through it");
            return;
        }
        h.succeed();
    }

    /** Stands in for BSP-Core's event, with the same getters, so the listener's reflection runs. */
    public static class FakeResetEvent extends Event {
        private final MinecraftServer server;
        private final UUID player;

        public FakeResetEvent() {
            this(null, new UUID(0, 0));
        }

        public FakeResetEvent(MinecraftServer server, UUID player) {
            this.server = server;
            this.player = player;
        }

        public MinecraftServer getServer() {
            return server;
        }

        public UUID getPlayer() {
            return player;
        }

        public String getName() {
            return "tp_reset_fake";
        }

        public long getResetMs() {
            return System.currentTimeMillis();
        }

        public boolean isOrigin() {
            return false;
        }
    }

    @GameTest(template = "empty")
    public static void the_listener_reads_the_event_by_class_name_and_needs_it(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        boolean present;
        try {
            Class.forName(BspCore.RESET_EVENT, false, BspCore.class.getClassLoader());
            present = true;
        } catch (ClassNotFoundException e) {
            present = false;
        }
        if (BspCore.resetListening() != present) {
            h.fail("the listener is on exactly when this BSP-Core has the reset event (present: " + present + ")");
            return;
        }
        String missing = "com.mrgregles.bsp_core.api.event.NoSuchResetEvent";
        if (BspCore.listenForResets(missing) || BspCore.listenForResets("java.lang.String") || BspCore.resetListening(missing)) {
            h.fail("a missing class, or one that is not an event, registers nothing");
            return;
        }
        if (!present && (BspCore.listenForResets(BspCore.RESET_EVENT) || BspCore.resetListening())) {
            h.fail("this BSP-Core has no reset event: nothing is registered for it");
            return;
        }
        String fake = FakeResetEvent.class.getName();
        if (!BspCore.listenForResets(fake) || !BspCore.listenForResets(fake) || !BspCore.resetListening(fake)) {
            h.fail("an event class with the getters is listened for");
            return;
        }
        UUID id = UUID.randomUUID();
        List<Delete> deletes = new ArrayList<>();
        recording(deletes, new ArrayList<>(), () -> MinecraftForge.EVENT_BUS.post(new FakeResetEvent(server, id)));
        if (count(deletes, id) != 1) {
            h.fail("the event reaches the handler through the getters, once however often it was registered: " + deletes);
            return;
        }
        h.succeed();
    }
}
