package com.mrgregles.bsp_teleport.gametest;

import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.api.Destination;
import com.mrgregles.bsp_teleport.api.event.HeldMove;
import com.mrgregles.bsp_teleport.api.event.TeleportStartEvent;
import com.mrgregles.bsp_teleport.compat.RegionGuard;
import com.mrgregles.bsp_teleport.teleport.HeldMoves;
import com.mrgregles.bsp_teleport.teleport.TeleportKind;
import com.mrgregles.bsp_teleport.teleport.TeleportService;
import com.mrgregles.bsp_teleport.teleport.Teleports;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * T90 (BSP-InventorySync's T2, D210 to D216): Region Guard trigger moves post the start event with kind REGION and a
 * cause, and a listener can hold a move and carry it on. A portal's hold needs a built portal and is the owner's
 * in-game check.
 */
@GameTestHolder(BSPTeleport.MODID)
@PrefixGameTestTemplate(false)
public class HeldMoveGameTests {
    /** What the one test listener does; set only while a test body runs (each body runs straight through on the server thread). */
    private static Consumer<TeleportStartEvent> listener;
    private static boolean registered;

    private static void listen(Consumer<TeleportStartEvent> what) {
        if (!registered) {
            registered = true;
            MinecraftForge.EVENT_BUS.addListener((TeleportStartEvent e) -> {
                if (listener != null) {
                    listener.accept(e);
                }
            });
        }
        listener = what;
    }

    private static Destination here(GameTestHelper h) {
        BlockPos at = h.absolutePos(new BlockPos(1, 2, 1));
        return new Destination("", h.getLevel().dimension().location().toString(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5, "");
    }

    private static boolean start(ServerPlayer player, GameTestHelper h) {
        return Teleports.start(player, here(h), Component.literal("test"), TeleportKind.HOME, null);
    }

    @GameTest(template = "empty")
    public static void a_held_move_resumes_once_and_says_it_was_resumed(GameTestHelper h) {
        ServerPlayer player = TestPlayers.mockServerPlayer(h);
        List<TeleportStartEvent> seen = new ArrayList<>();
        HeldMove[] held = new HeldMove[1];
        try {
            listen(e -> {
                if (e.player() != player) {
                    return;
                }
                seen.add(e);
                if (!e.resumed()) {
                    held[0] = e.defer();
                }
            });
            if (start(player, h) || Teleports.isWaiting(player)) {
                h.fail("a held move is refused for now: no warm-up");
                return;
            }
            if (held[0] == null || !held[0].isLive() || !HeldMoves.isHeld(player) || held[0] != seen.get(0).defer()) {
                h.fail("defer() gives one live handle");
                return;
            }
            if (!held[0].resume()) {
                h.fail("resume() carries a live hold on");
                return;
            }
            if (seen.size() != 2 || !seen.get(1).resumed() || !"HOME".equals(seen.get(1).kind()) || !seen.get(1).cause().isEmpty()) {
                h.fail("the move posts the event again with resumed() set: " + seen.size());
                return;
            }
            if (!Teleports.isWaiting(player)) {
                h.fail("the resumed move goes on to its warm-up");
                return;
            }
            if (held[0].isLive() || held[0].resume() || seen.size() != 2) {
                h.fail("a hold resumes once only");
                return;
            }
            h.succeed();
        } finally {
            listener = null;
            Teleports.cancel(player, "cancelled");
        }
    }

    @GameTest(template = "empty")
    public static void a_hold_ends_on_drop_on_a_newer_move_and_after_thirty_seconds(GameTestHelper h) {
        ServerPlayer player = TestPlayers.mockServerPlayer(h);
        boolean[] defer = {true};
        HeldMove[] held = new HeldMove[1];
        try {
            listen(e -> {
                if (e.player() == player && defer[0]) {
                    held[0] = e.defer();
                }
            });
            start(player, h);
            HeldMove first = held[0];
            first.drop();
            if (first.isLive() || HeldMoves.isHeld(player) || first.resume()) {
                h.fail("a dropped hold is over and cannot be resumed");
                return;
            }
            start(player, h);
            HeldMove second = held[0];
            defer[0] = false;
            start(player, h);
            if (second.isLive() || second.resume()) {
                h.fail("a newer move replaces the held one (D216)");
                return;
            }
            Teleports.cancel(player, "cancelled");
            defer[0] = true;
            start(player, h);
            HeldMove third = held[0];
            HeldMoves.expire(System.currentTimeMillis() + (HeldMove.HOLD_SECONDS - 1) * 1000L);
            if (!third.isLive()) {
                h.fail("a hold lives for its 30 seconds");
                return;
            }
            HeldMoves.expire(System.currentTimeMillis() + HeldMove.HOLD_SECONDS * 1000L);
            if (HeldMoves.isHeld(player) || third.resume()) {
                h.fail("after 30 seconds the hold is over (D213)");
                return;
            }
            h.succeed();
        } finally {
            listener = null;
            Teleports.cancel(player, "cancelled");
        }
    }

    @GameTest(template = "empty")
    public static void a_region_trigger_move_posts_region_with_its_cause(GameTestHelper h) {
        ServerPlayer player = TestPlayers.mockServerPlayer(h);
        Destination there = new Destination("BSP-Elsewhere", "minecraft:overworld", 100.5, 70, -16.5, "");
        List<TeleportStartEvent> seen = new ArrayList<>();
        List<TeleportStartEvent> region = new ArrayList<>();
        String[] mode = {"cancel"};
        HeldMove[] held = new HeldMove[1];
        try {
            listen(e -> {
                if ("REGION".equals(e.kind())) {
                    region.add(e);
                }
                if (e.player() != player) {
                    return;
                }
                seen.add(e);
                if (e.resumed()) {
                    return;
                }
                if (mode[0].equals("cancel")) {
                    e.setCanceled(true);
                } else if (mode[0].equals("defer")) {
                    held[0] = e.defer();
                }
            });
            RegionGuard.triggerMove(player, there, "EDGE", false);
            if (seen.size() != 1 || !"REGION".equals(seen.get(0).kind()) || !"EDGE".equals(seen.get(0).cause()) || seen.get(0).resumed()
                    || !"BSP-Elsewhere".equals(seen.get(0).destination().server())) {
                h.fail("a trigger move posts REGION with its cause and destination (D210)");
                return;
            }
            if (TeleportService.isDeparting(player)) {
                h.fail("a cancelled trigger move leaves the player here");
                return;
            }
            mode[0] = "defer";
            RegionGuard.triggerMove(player, there, "TIMER", false);
            if (held[0] == null || !held[0].isLive() || TeleportService.isDeparting(player)) {
                h.fail("a held trigger move waits");
                return;
            }
            held[0].resume();
            if (seen.size() != 3 || !seen.get(2).resumed() || !"TIMER".equals(seen.get(2).cause()) || !TeleportService.isDeparting(player)) {
                h.fail("resumed, the trigger move goes, its event saying resumed");
                return;
            }
            TeleportService.finishDepartures();
            int before = region.size();
            mode[0] = "cancel";
            ServerPlayer other = TestPlayers.mockServerPlayer(h);
            RegionGuard.triggerMove(other, there, "SHUTDOWN", false);
            if (region.size() != before || !TeleportService.isDeparting(other)) {
                h.fail("SHUTDOWN posts no event and moves the player (D219)");
                return;
            }
            h.succeed();
        } finally {
            listener = null;
            TeleportService.finishDepartures();
        }
    }
}
