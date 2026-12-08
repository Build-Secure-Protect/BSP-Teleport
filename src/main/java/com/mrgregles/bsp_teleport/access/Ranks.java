package com.mrgregles.bsp_teleport.access;

import com.mrgregles.bsp_teleport.compat.LuckPerms;
import com.mrgregles.bsp_teleport.util.ServerText;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * B53: the ranks an admin may pick for a RANK rule, from LuckPerms' Forge edition (D241, D242), and the check that a
 * new RANK rule names one of them (D244). Without LuckPerms the list is empty and any name is taken as before (D246).
 */
public final class Ranks {
    /** Where the list comes from; the GameTests put a stand-in here. */
    public static volatile Supplier<List<RankInfo>> source = LuckPerms::ranks;

    private Ranks() {
    }

    public static List<RankInfo> list() {
        try {
            return List.copyOf(source.get());
        } catch (RuntimeException | LinkageError e) {
            return List.of();
        }
    }

    /**
     * The rule to store: a RANK rule naming a known rank comes back with the rank's own name; an unknown one is refused
     * with the closest real rank named (null, and the player is told). Other rules, and any rule without a rank list,
     * come back as they are.
     */
    @Nullable
    public static AccessRule checked(ServerPlayer player, AccessRule rule) {
        if (rule == null || rule.kind() != AccessRule.Kind.RANK) {
            return rule;
        }
        List<RankInfo> ranks = list();
        if (ranks.isEmpty()) {
            return rule;
        }
        if (isDefault(rule.value())) {
            return new AccessRule(rule.kind(), "default", rule.count(), rule.consume()); // audit: real, just not listed (D242)
        }
        RankInfo known = RankInfo.find(ranks, rule.value());
        if (known == null) {
            known = ranks.stream().filter(r -> r.display().equalsIgnoreCase(rule.value().trim())).findFirst().orElse(null);
        }
        if (known != null) {
            return new AccessRule(rule.kind(), known.name(), rule.count(), rule.consume());
        }
        RankInfo near = closest(ranks, rule.value());
        player.displayClientMessage(ServerText.msg("access.rank_unknown", rule.value(), near == null ? "" : near.name()), false);
        return null;
    }

    /** LuckPerms' {@code default} group: every player has it, so it is left off the board but is not unknown. */
    public static boolean isDefault(String name) {
        return name.trim().equalsIgnoreCase("default");
    }

    /** Where the RANK rule naming this rank is on the list (case does not matter), or -1. */
    public static int indexOfRank(List<AccessRule> rules, String rank) {
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).kind() == AccessRule.Kind.RANK && rules.get(i).value().equalsIgnoreCase(rank.trim())) {
                return i;
            }
        }
        return -1;
    }

    /** B53 audit: a RANK rule for a rank already on the list adds nothing (a double click on the board). */
    public static boolean duplicate(List<AccessRule> rules, AccessRule rule) {
        return rule.kind() == AccessRule.Kind.RANK && indexOfRank(rules, rule.value()) >= 0;
    }

    /** The rank whose name or display name is the fewest edits away. */
    @Nullable
    public static RankInfo closest(List<RankInfo> ranks, String typed) {
        String t = typed.trim().toLowerCase(Locale.ROOT);
        RankInfo best = null;
        int bestCost = Integer.MAX_VALUE;
        for (RankInfo r : ranks) {
            int cost = Math.min(distance(t, r.name().toLowerCase(Locale.ROOT)), distance(t, r.display().toLowerCase(Locale.ROOT)));
            if (cost < bestCost) {
                bestCost = cost;
                best = r;
            }
        }
        return best;
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
            int[] swap = prev;
            prev = cur;
            cur = swap;
        }
        return prev[b.length()];
    }
}
