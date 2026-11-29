package com.mrgregles.bsp_teleport.gametest;

import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.TeleportConfig;
import com.mrgregles.bsp_teleport.block.PortalCoreBlockEntity;
import com.mrgregles.bsp_teleport.data.PortalRow;
import com.mrgregles.bsp_teleport.data.Position;
import com.mrgregles.bsp_teleport.data.TeleportData;
import com.mrgregles.bsp_teleport.api.Destination;
import com.mrgregles.bsp_teleport.mixin.PlayerListAccessor;
import com.mrgregles.bsp_teleport.network.PlayerDirectory;
import com.mrgregles.bsp_teleport.portal.PortalChunks;
import com.mrgregles.bsp_teleport.portal.PortalDestination;
import com.mrgregles.bsp_teleport.portal.PortalStatus;
import com.mrgregles.bsp_teleport.portal.Portals;
import com.mrgregles.bsp_teleport.registry.ModBlocks;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * B52 (D234 to D236): portal rows stay true while nobody is near; T94 (D237 to D240): every portal on this server held
 * shut, and the portal commands from the console. Each portal is a real 4 by 4 frame (2 by 2 opening) with its core in
 * the bottom corner, standing along X at a given z.
 */
@GameTestHolder(BSPTeleport.MODID)
@PrefixGameTestTemplate(false)
public class PortalHoldGameTests {
    private static final String EMPTY = "empty";
    private static final String OTHER = "B52-Other";

    private static PortalCoreBlockEntity portal(GameTestHelper h, int z, String name, PortalDestination to) {
        ServerLevel level = h.getLevel();
        for (int x = 1; x <= 4; x++) {
            for (int y = 0; y <= 3; y++) {
                if (x == 1 || x == 4 || y == 0 || y == 3) {
                    level.setBlock(h.absolutePos(new BlockPos(x, y, z)), ModBlocks.PORTAL_FRAME.get().defaultBlockState(), 3);
                }
            }
        }
        BlockPos at = h.absolutePos(new BlockPos(1, 0, z));
        level.setBlock(at, ModBlocks.PORTAL_CORE.get().defaultBlockState(), 3);
        PortalCoreBlockEntity core = (PortalCoreBlockEntity) level.getBlockEntity(at);
        if (core == null) {
            throw new IllegalStateException("no core block entity");
        }
        core.setName(name);
        core.setDestinations(List.of(to));
        Portals.rescan(core);
        return core;
    }

    private static void clear(GameTestHelper h, int z) {
        for (int x = 1; x <= 4; x++) {
            for (int y = 0; y <= 3; y++) {
                h.getLevel().setBlock(h.absolutePos(new BlockPos(x, y, z)), Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    private static PortalDestination spot(GameTestHelper h, String server) {
        BlockPos p = h.absolutePos(new BlockPos(6, 1, 6));
        return PortalDestination.position(new Position(server, h.getLevel().dimension().location().toString(), p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, 0f));
    }

    /** The console, with every reply kept. */
    private static CommandSourceStack console(MinecraftServer server, List<String> said) {
        CommandSource sink = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                said.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        return server.createCommandSourceStack().withSource(sink);
    }

    @GameTest(template = EMPTY)
    public static void a_portal_core_holds_a_chunk_ticket_while_it_stands(GameTestHelper h) {
        if (!PortalChunks.keepLoaded()) {
            h.fail("portals.keepLoaded should be on by default (D234)");
            return;
        }
        PortalCoreBlockEntity core = portal(h, 2, "B52 Kept", spot(h, TeleportConfig.serverName()));
        BlockPos at = core.getBlockPos();
        h.runAfterDelay(2, () -> {
            if (!PortalChunks.isForced(h.getLevel(), at)) {
                h.fail("the core's chunk should be kept loaded by a ticket");
                return;
            }
            clear(h, 2);
            if (PortalChunks.isForced(h.getLevel(), at)) {
                h.fail("breaking the core should give its chunk back");
                return;
            }
            h.succeed();
        });
    }

    @GameTest(template = EMPTY)
    public static void an_unloaded_down_portal_is_rechecked_to_ready_once_its_server_reports(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        PlayerDirectory.markDown(OTHER);
        PortalCoreBlockEntity core = portal(h, 2, "B52 Recheck", spot(h, OTHER));
        h.runAfterDelay(2, () -> {
            try {
                PortalRow before = Portals.rowById(core.rowId());
                if (core.status() != PortalStatus.DOWN || before == null || !"DOWN".equals(before.status())) {
                    h.fail("with " + OTHER + " not reporting the portal should be down, got " + core.status() + " / " + (before == null ? "no row" : before.status()));
                    return;
                }
                // As at start-up: the core scanned before the other server's heartbeat, then its chunk unloaded.
                Portals.forget(core);
                PlayerDirectory.update(OTHER, List.of(), true);
                Portals.destinationsChanged();
                PortalRow stale = Portals.rowById(core.rowId());
                if (stale == null || !"DOWN".equals(stale.status())) {
                    h.fail("an unloaded core should not have changed its row by itself, got " + (stale == null ? "no row" : stale.status()));
                    return;
                }
                // B52: the re-check loads it for a moment and writes the true row, doors and all.
                PortalChunks.queueUnloaded(server);
                if (!PortalChunks.queuedIds().contains(core.rowId())) {
                    h.fail("the unloaded portal should be queued for a re-check");
                    return;
                }
                PortalChunks.runQueue(server);
                PortalRow after = Portals.rowById(core.rowId());
                if (after == null || !"READY".equals(after.status()) || !"open".equals(after.doors())) {
                    h.fail("after the re-check the row should say ready and open, got " + (after == null ? "no row" : after.status() + ", " + after.doors()));
                    return;
                }
                h.succeed();
            } finally {
                PlayerDirectory.markDown(OTHER);
                clear(h, 2);
            }
        });
    }

    @GameTest(template = EMPTY)
    public static void portal_all_close_holds_every_portal_shut_and_open_gives_each_its_own_setting_back(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        PortalCoreBlockEntity open = portal(h, 2, "B52 Hold Open", spot(h, TeleportConfig.serverName()));
        PortalCoreBlockEntity shut = portal(h, 5, "B52 Hold Shut", spot(h, TeleportConfig.serverName()));
        shut.setOpen(false);
        Portals.doorsChanged(shut);
        h.runAfterDelay(2, () -> {
            List<String> said = new ArrayList<>();
            CommandSourceStack src = console(server, said);
            try {
                if (!open.wantsOpen() || shut.wantsOpen()) {
                    h.fail("before the hold one portal is open and one closed by hand");
                    return;
                }
                server.getCommands().performPrefixedCommand(src, "bsptp portal all close");
                if (!TeleportData.get(server).portalsHeld() || open.wantsOpen() || shut.wantsOpen() || open.doorTarget() == 0) {
                    h.fail("all close should hold every portal shut, said " + said);
                    return;
                }
                PortalRow held = Portals.rowById(open.rowId());
                if (held == null || held.doors().equals("open") || !said.stream().anyMatch(s -> s.contains("held shut"))) {
                    h.fail("the row should no longer say open and the console should be told, row " + (held == null ? "none" : held.doors()) + ", said " + said);
                    return;
                }
                server.getCommands().performPrefixedCommand(src, "bsptp portal all open");
                if (TeleportData.get(server).portalsHeld() || !open.wantsOpen() || shut.wantsOpen()) {
                    h.fail("all open should give each portal its own setting back (the hand-closed one stays closed), said " + said);
                    return;
                }
                // D237, D240: the list and the name commands work from the console; a name with a space comes quoted.
                said.clear();
                server.getCommands().performPrefixedCommand(src, "bsptp portal list");
                if (!said.stream().anyMatch(s -> s.contains("\"B52 Hold Open\""))) {
                    h.fail("the console's list should name the portal in quotes, said " + said);
                    return;
                }
                server.getCommands().performPrefixedCommand(src, "bsptp portal \"B52 Hold Open\" close");
                if (open.isOpen() || open.wantsOpen()) {
                    h.fail("the console should close a portal by name, said " + said);
                    return;
                }
                h.succeed();
            } finally {
                if (TeleportData.get(server).portalsHeld()) {
                    Portals.holdAll(server, false);
                }
                clear(h, 2);
                clear(h, 5);
            }
        });
    }

    @GameTest(template = EMPTY)
    public static void a_move_that_reaches_a_held_portal_late_does_not_go(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        PortalCoreBlockEntity core = portal(h, 2, "B52 Hold Late", spot(h, TeleportConfig.serverName()));
        ServerPlayer player = TestPlayers.mockServerPlayer(h);
        Vec3 start = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(2, 1, 4)));
        player.setPos(start);
        List<ServerPlayer> players = ((PlayerListAccessor) server.getPlayerList()).bsp_teleport$players();
        players.add(player);
        BlockPos p = h.absolutePos(new BlockPos(6, 1, 6));
        Destination to = new Destination(TeleportConfig.serverName(), h.getLevel().dimension().location().toString(), p.getX() + 0.5, p.getY(), p.getZ() + 0.5, "");
        try {
            // As at the end of a warm-up or a chooser answer that began before the hold (warmed = true).
            Portals.holdAll(server, true);
            Portals.go(core, player, to, null, true);
            if (player.position().distanceTo(start) > 0.01) {
                h.fail("a held portal should not move the player, they are at " + player.position());
                return;
            }
            Portals.holdAll(server, false);
            h.succeed();
        } finally {
            if (TeleportData.get(server).portalsHeld()) {
                Portals.holdAll(server, false);
            }
            players.remove(player);
            clear(h, 2);
        }
    }
}
