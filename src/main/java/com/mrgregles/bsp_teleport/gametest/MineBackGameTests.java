package com.mrgregles.bsp_teleport.gametest;

import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.TeleportConfig;
import com.mrgregles.bsp_teleport.api.Destination;
import com.mrgregles.bsp_teleport.compat.RegionGuard;
import com.mrgregles.bsp_teleport.data.Position;
import com.mrgregles.bsp_teleport.data.TeleportData;
import com.mrgregles.bsp_teleport.data.Warp;
import com.mrgregles.bsp_teleport.teleport.TeleportService;
import com.mrgregles.bsp_teleport.teleport.Teleports;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * B51 (D226 to D229): a /back spot recorded inside a Region Guard mine goes to the mine's back warp or reset spawn.
 * Region Guard is compileOnly, so a stand-in answers for it here ({@code RegionGuard.mineLookupForTest}); the real
 * calls into Region Guard 0.9.0 are the owner's in-game check.
 */
@GameTestHolder(BSPTeleport.MODID)
@PrefixGameTestTemplate(false)
public class MineBackGameTests {
    private static final String WARP = "apitest_minewarp";

    private static ServerPlayer playerAt(GameTestHelper h) {
        ServerPlayer player = TestPlayers.mockServerPlayer(h);
        BlockPos at = h.absolutePos(new BlockPos(1, 2, 1));
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return player;
    }

    private static Position spawn() {
        return new Position(TeleportConfig.serverName(), "minecraft:overworld", 40.5, 90, -12.5, 0f, 0f);
    }

    @GameTest(template = "empty")
    public static void a_back_spot_in_a_mine_goes_to_its_back_warp_or_its_spawn(GameTestHelper h) {
        TeleportData data = TeleportData.get(h.getLevel().getServer());
        ServerPlayer player = playerAt(h);
        Position warpAt = new Position("BSP-Elsewhere", "minecraft:overworld", 7.5, 65, 7.5, 90f, 0f);
        String[] warp = {"APITest_MineWarp"};
        try {
            data.setWarp(new Warp(WARP, warpAt, 25, true));
            RegionGuard.mineLookupForTest(p -> p == player ? new RegionGuard.MineHold("mine_a", warp[0], spawn()) : null);
            Teleports.recordBack(player);
            if (!warpAt.equals(Teleports.back(player))) {
                h.fail("the mine's back warp, matched ignoring capitals, even priced, restricted and on another server (D226, D228): " + Teleports.back(player));
                return;
            }
            warp[0] = "";
            Teleports.recordBack(player);
            if (!spawn().equals(Teleports.back(player))) {
                h.fail("no back warp set: the mine's reset spawn: " + Teleports.back(player));
                return;
            }
            warp[0] = "gone_warp";
            Teleports.recordBack(player);
            if (!spawn().equals(Teleports.back(player))) {
                h.fail("a back warp that no longer exists: the mine's reset spawn (D229): " + Teleports.back(player));
                return;
            }
            RegionGuard.mineLookupForTest(p -> null);
            Teleports.recordBack(player);
            Position back = Teleports.back(player);
            if (back == null || back.x() != player.getX() || back.z() != player.getZ()) {
                h.fail("outside a mine the spot is where the player stands: " + back);
                return;
            }
            h.succeed();
        } finally {
            RegionGuard.mineLookupForTest(null);
            data.deleteWarp(WARP);
        }
    }

    @GameTest(template = "empty")
    public static void leaving_for_another_server_or_dying_in_a_mine_records_the_mine_spot(GameTestHelper h) {
        ServerPlayer player = playerAt(h);
        try {
            RegionGuard.mineLookupForTest(p -> p == player ? new RegionGuard.MineHold("mine_a", "", spawn()) : null);
            TeleportService.INSTANCE.teleport(player, new Destination("BSP-Elsewhere", "minecraft:overworld", 0.5, 70, 0.5, ""));
            if (!spawn().equals(Teleports.back(player))) {
                h.fail("a move to another server from a mine records the mine's spot (D227): " + Teleports.back(player));
                return;
            }
            TeleportService.finishDepartures();
            RegionGuard.mineLookupForTest(p -> p == player ? new RegionGuard.MineHold("mine_a", "", null) : null);
            Teleports.onDeath(new LivingDeathEvent(player, player.damageSources().generic()));
            Position back = Teleports.back(player);
            if (back == null || back.x() != player.getX()) {
                h.fail("Region Guard gave no spot at all: the spot where the player died stays: " + back);
                return;
            }
            RegionGuard.mineLookupForTest(p -> p == player ? new RegionGuard.MineHold("mine_a", "", spawn()) : null);
            Teleports.onDeath(new LivingDeathEvent(player, player.damageSources().generic()));
            if (!spawn().equals(Teleports.back(player))) {
                h.fail("a death in a mine records the mine's spot (D227): " + Teleports.back(player));
                return;
            }
            h.succeed();
        } finally {
            RegionGuard.mineLookupForTest(null);
            TeleportService.finishDepartures();
        }
    }
}
