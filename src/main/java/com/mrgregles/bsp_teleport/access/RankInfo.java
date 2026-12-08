package com.mrgregles.bsp_teleport.access;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * B53 (D241 to D243): one LuckPerms group as the rank board shows it.
 *
 * @param name     the group's name, what a RANK rule stores
 * @param display  its display name, or the name when it has none
 * @param lane     the track it is on, or empty for a group on no track
 * @param step     its place on that track, from 1; 0 off a track
 * @param andAbove whether a higher rank on its track inherits it, so a rule naming it lets those in too
 */
public record RankInfo(String name, String display, String lane, int step, boolean andAbove) {

    public static void writeList(FriendlyByteBuf buf, List<RankInfo> ranks) {
        buf.writeVarInt(ranks.size());
        for (RankInfo r : ranks) {
            buf.writeUtf(r.name()).writeUtf(r.display()).writeUtf(r.lane());
            buf.writeVarInt(r.step());
            buf.writeBoolean(r.andAbove());
        }
    }

    public static List<RankInfo> readList(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        List<RankInfo> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String name = buf.readUtf(), display = buf.readUtf(), lane = buf.readUtf();
            int step = buf.readVarInt();
            out.add(new RankInfo(name, display, lane, step, buf.readBoolean()));
        }
        return out;
    }

    /** The rank of this name in the list (case does not matter), or null. */
    public static RankInfo find(List<RankInfo> ranks, String name) {
        for (RankInfo r : ranks) {
            if (r.name().equalsIgnoreCase(name.trim())) {
                return r;
            }
        }
        return null;
    }
}
