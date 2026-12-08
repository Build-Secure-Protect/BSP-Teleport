package com.mrgregles.bsp_teleport.gametest;

import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.access.AccessRule;
import com.mrgregles.bsp_teleport.access.RankInfo;
import com.mrgregles.bsp_teleport.access.Ranks;
import com.mrgregles.bsp_teleport.admin.AdminData;
import com.mrgregles.bsp_teleport.admin.AdminService;
import com.mrgregles.bsp_teleport.block.PortalCoreBlockEntity;
import com.mrgregles.bsp_teleport.compat.LuckPerms;
import com.mrgregles.bsp_teleport.portal.PortalActions;
import com.mrgregles.bsp_teleport.registry.ModBlocks;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.function.Supplier;

/**
 * B53 (D241 to D246): RANK rules name a rank LuckPerms has. LuckPerms is not on the test server, so the rank list is a
 * stand-in put in {@link Ranks#source} and taken out again in the same tick.
 */
@GameTestHolder(BSPTeleport.MODID)
@PrefixGameTestTemplate(false)
public class RankRuleGameTests {
    private static final List<RankInfo> RANKS = List.of(
            new RankInfo("wanderer", "Wanderer", "rankup", 1, true),
            new RankInfo("warden", "Warden", "rankup", 2, true),
            new RankInfo("legend", "Legend", "rankup", 3, false),
            new RankInfo("admin", "Admin", "staff", 1, false),
            new RankInfo("season_champion", "Season Champion", "", 0, false));

    private static <T> T withRanks(List<RankInfo> ranks, Supplier<T> body) {
        Supplier<List<RankInfo>> before = Ranks.source;
        Ranks.source = () -> ranks;
        try {
            return body.get();
        } finally {
            Ranks.source = before;
        }
    }

    @GameTest(template = "empty")
    public static void a_rank_rule_takes_the_ranks_own_name_and_an_unknown_rank_is_refused(GameTestHelper h) {
        ServerPlayer player = TestPlayers.mockServerPlayer(h);
        withRanks(RANKS, () -> {
            AccessRule known = Ranks.checked(player, AccessRule.of("RANK", "WARDEN", 0, false));
            h.assertTrue(known != null && known.value().equals("warden"), "a known rank in other case is stored by its own name, got " + known);
            h.assertTrue(Ranks.checked(player, AccessRule.of("RANK", "wardne", 0, false)) == null, "a misspelt rank is refused");
            RankInfo near = Ranks.closest(RANKS, "wardne");
            h.assertTrue(near != null && near.name().equals("warden"), "the closest rank to wardne is warden, got " + near);
            RankInfo byDisplay = Ranks.closest(RANKS, "Season Champ");
            h.assertTrue(byDisplay != null && byDisplay.name().equals("season_champion"), "display names count too, got " + byDisplay);
            AccessRule shown = Ranks.checked(player, AccessRule.of("RANK", "season champion", 0, false));
            h.assertTrue(shown != null && shown.value().equals("season_champion"), "a display name is taken as its rank, got " + shown);
            AccessRule everyone = Ranks.checked(player, AccessRule.of("RANK", "Default", 0, false));
            h.assertTrue(everyone != null && everyone.value().equals("default"), "default is real though not listed, got " + everyone);
            AccessRule coins = AccessRule.of("COINS", "", 50, false);
            h.assertTrue(Ranks.checked(player, coins) == coins, "other rules pass untouched");
            return null;
        });
        // D246: without a rank list any name is taken, as before.
        AccessRule typed = withRanks(List.of(), () -> Ranks.checked(player, AccessRule.of("RANK", "anything", 0, false)));
        h.assertTrue(typed != null && typed.value().equals("anything"), "without LuckPerms a typed rank is kept");
        h.assertTrue(LuckPerms.ranks().isEmpty(), "with no LuckPerms on the server the real list is empty");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void a_portal_refuses_an_unknown_rank_and_keeps_a_known_one(GameTestHelper h) {
        ServerPlayer player = TestPlayers.mockServerPlayer(h);
        BlockPos at = h.absolutePos(new BlockPos(1, 1, 1));
        h.getLevel().setBlock(at, ModBlocks.PORTAL_CORE.get().defaultBlockState(), 3);
        PortalCoreBlockEntity core = (PortalCoreBlockEntity) h.getLevel().getBlockEntity(at);
        withRanks(RANKS, () -> {
            PortalActions.addRule(player, core, AccessRule.of("RANK", "legnd", 0, false));
            h.assertTrue(core.rules().isEmpty(), "a misspelt rank must not reach the portal, got " + core.rules());
            PortalActions.addRule(player, core, AccessRule.of("RANK", "Legend", 0, false));
            h.assertTrue(core.rules().size() == 1 && core.rules().get(0).value().equals("legend"), "a known rank is added by its own name, got " + core.rules());
            // Audit: a double click on the board adds nothing twice, and removing goes by name, not by a stale index.
            PortalActions.addRule(player, core, AccessRule.of("RANK", "legend", 0, false));
            PortalActions.addRule(player, core, AccessRule.of("COINS", "", 50, false));
            h.assertTrue(core.rules().size() == 2, "the same rank twice should be one rule, got " + core.rules());
            PortalActions.removeRankRule(player, core, "legend");
            PortalActions.removeRankRule(player, core, "legend");
            h.assertTrue(core.rules().size() == 1 && core.rules().get(0).kind() == AccessRule.Kind.COINS, "removing the rank twice must leave the coins rule, got " + core.rules());
            // The portal screen carries the list too.
            com.mrgregles.bsp_teleport.portal.PortalScreenData sent = com.mrgregles.bsp_teleport.portal.PortalScreenService.build(player, core);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            sent.encode(buf);
            com.mrgregles.bsp_teleport.portal.PortalScreenData got = com.mrgregles.bsp_teleport.portal.PortalScreenData.decode(buf);
            h.assertTrue(got.ranks().equals(RANKS) && buf.readableBytes() == 0, "the portal screen's ranks should arrive whole, got " + got.ranks());
            return null;
        });
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void the_admin_panel_carries_the_rank_list_to_the_client(GameTestHelper h) {
        ServerPlayer player = TestPlayers.mockServerPlayer(h);
        AdminData sent = withRanks(RANKS, () -> AdminService.build(player));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        sent.encode(buf);
        AdminData got = AdminData.decode(buf);
        h.assertTrue(got.ranks().equals(RANKS), "the ranks should arrive whole and in order, got " + got.ranks());
        h.assertTrue(buf.readableBytes() == 0, "nothing should be left in the packet");
        h.succeed();
    }
}
