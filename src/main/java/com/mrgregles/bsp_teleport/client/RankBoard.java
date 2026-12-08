package com.mrgregles.bsp_teleport.client;

import com.mrgregles.bsp_teleport.access.AccessRule;
import com.mrgregles.bsp_teleport.access.RankInfo;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.List;

/**
 * B53 (D241): the rank board of the warp rules (admin panel) and the portal ACCESS tab. Every LuckPerms rank as a
 * button, each track on its own line or lines with its name first, then the ranks on no track. A rank already on the
 * list is turquoise; the screen adds or removes the rule on a click.
 */
final class RankBoard {
    static final int ROW = 13;

    /** A clickable rank, for the screen's own hit list. */
    record Spot(int x, int y, int w, String rank) {
    }

    private RankBoard() {
    }

    /**
     * Lays the board out from {@code (x, y)} within {@code width}, drawing it when {@code g} is not null. Ranks below
     * {@code maxHeight} are left out and counted in {@code hidden[0]}. Returns the height used.
     */
    static int draw(@Nullable GuiGraphics g, Font font, int x, int y, int width, int maxHeight, List<RankInfo> ranks, List<AccessRule> rules,
                    List<Spot> spots, int[] hidden) {
        int cx = x, cy = y, bottom = y;
        String lane = null;
        hidden[0] = 0;
        for (int i = 0; i < ranks.size(); i++) {
            RankInfo r = ranks.get(i);
            if (!r.lane().equals(lane)) {
                if (lane != null) {
                    cx = x;
                    cy += ROW;
                }
                lane = r.lane();
                String label = (lane.isEmpty() ? Component.translatable("screen.bsp_teleport.rank.other").getString() : lane).toUpperCase(java.util.Locale.ROOT);
                if (cy + 12 > y + maxHeight) {
                    hidden[0] = ranks.size() - i;
                    break;
                }
                if (g != null) {
                    small(g, font, label, cx, cy + 3, BandClient.MUTED);
                }
                bottom = Math.max(bottom, cy + 12);
                cx += (int) (font.width(label) * 0.75f) + 5;
            }
            String step = r.step() > 0 ? " " + r.step() : "";
            int w = (int) ((font.width(r.display()) + font.width(step)) * 0.75f) + 8;
            if (cx + w > x + width && cx > x) {
                cx = x;
                cy += ROW;
            }
            if (cy + 12 > y + maxHeight) {
                hidden[0] = ranks.size() - i;
                break;
            }
            boolean used = isUsed(rules, r.name());
            if (g != null) {
                g.fill(cx, cy, cx + w, cy + 12, used ? BandClient.TQ : BandClient.DIM);
                g.fill(cx + 1, cy + 1, cx + w - 1, cy + 11, BandClient.SLOT);
                small(g, font, r.display(), cx + 4, cy + 3, used ? BandClient.TQ : BandClient.TEXT);
                if (!step.isEmpty()) {
                    small(g, font, step, cx + 4 + (int) (font.width(r.display()) * 0.75f), cy + 3, BandClient.MUTED);
                }
            }
            spots.add(new Spot(cx, cy, w, r.name()));
            bottom = Math.max(bottom, cy + 12);
            cx += w + 3;
        }
        // B53 audit: the bottom of what was laid out, not of a row that was started and then did not fit.
        return bottom - y;
    }

    /** Where this rank's rule is on the list, or -1. */
    static int indexOf(List<AccessRule> rules, String rank) {
        for (int i = 0; i < rules.size(); i++) {
            AccessRule r = rules.get(i);
            if (r.kind() == AccessRule.Kind.RANK && r.value().equalsIgnoreCase(rank)) {
                return i;
            }
        }
        return -1;
    }

    static boolean isUsed(List<AccessRule> rules, String rank) {
        return indexOf(rules, rank) >= 0;
    }

    /** A rule's line on the list: a known rank by its display name, "(and above)" when higher ranks inherit it (D243). */
    static String describe(AccessRule rule, List<RankInfo> ranks) {
        if (rule.kind() != AccessRule.Kind.RANK || ranks.isEmpty()) {
            return rule.describe();
        }
        RankInfo r = RankInfo.find(ranks, rule.value());
        if (r == null) {
            return rule.describe();
        }
        return "rank " + r.display() + (r.andAbove() ? " " + Component.translatable("screen.bsp_teleport.rank.and_above").getString() : "");
    }

    /** D244: a RANK rule naming a rank LuckPerms does not have (only known when the list came with the screen). */
    static boolean unknown(AccessRule rule, List<RankInfo> ranks) {
        return rule.kind() == AccessRule.Kind.RANK && !ranks.isEmpty() && RankInfo.find(ranks, rule.value()) == null
                && !com.mrgregles.bsp_teleport.access.Ranks.isDefault(rule.value());
    }

    /** The red "not in LuckPerms" tag, drawn right-aligned ending at {@code rightX}; returns its left edge. */
    static int unknownTag(GuiGraphics g, Font font, int rightX, int y) {
        String label = Component.translatable("screen.bsp_teleport.rank.unknown").getString().toUpperCase(java.util.Locale.ROOT);
        int w = (int) (font.width(label) * 0.75f) + 8;
        int x = rightX - w;
        g.fill(x, y, x + w, y + 12, BandClient.BAD);
        g.fill(x + 1, y + 1, x + w - 1, y + 11, BandClient.SLOT);
        small(g, font, label, x + 4, y + 3, BandClient.BAD);
        return x;
    }

    private static void small(GuiGraphics g, Font font, String text, int x, int y, int colour) {
        g.pose().pushPose();
        g.pose().scale(0.75f, 0.75f, 1f);
        g.drawString(font, text, (int) (x / 0.75f), (int) (y / 0.75f), colour, false);
        g.pose().popPose();
    }
}
