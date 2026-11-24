package com.mrgregles.bsp_teleport.portal;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.List;

/**
 * The chooser a player sees in a portal with several usable destinations (D97, D100): the portal's name and one
 * option per entry. An empty option list closes the screen (the choice was cancelled or answered elsewhere).
 */
public record PortalChoice(Component portal, List<Option> options) {

    /**
     * One entry: its label, a detail line (where it leads, or why it cannot be pressed), whether it may be pressed, and
     * whether it is the Back entry, which the card draws as one wide key on top (D126).
     */
    public record Option(int index, Component label, Component detail, State state, boolean back) {
    }

    public enum State { OK, DOWN, DENIED }

    public static final PortalChoice CLOSE = new PortalChoice(Component.empty(), List.of());

    public boolean isClose() {
        return options.isEmpty();
    }

    /** The server's name for a position destination, "position x, y, z" ({@code Portals.ownName}). */
    public static final String POSITION_AT = "message.bsp_teleport.portal.position_at";
    /** What the stream picture shows in its place: "position • • •" (SU-TP2). */
    public static final String POSITION_HIDDEN = "message.bsp_teleport.portal.position_hidden";

    /**
     * A copy of a label or detail line with every "position x, y, z" piece swapped for "position • • •", anywhere in it
     * (inside "%s on %s" too), for the stream picture while Streamer Mode hides portal coordinates (SU-TP2). Styles,
     * siblings and every other piece stay as they are; a label an admin typed has no such piece and comes back the same.
     */
    public static Component hidePositions(Component c) {
        MutableComponent out;
        if (c.getContents() instanceof TranslatableContents t) {
            if (POSITION_AT.equals(t.getKey())) {
                out = Component.translatable(POSITION_HIDDEN, Component.translatable("screen.bsp_teleport.coords_hidden"));
            } else {
                Object[] args = t.getArgs().clone();
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof Component a) {
                        args[i] = hidePositions(a);
                    }
                }
                out = Component.translatableWithFallback(t.getKey(), t.getFallback(), args);
            }
        } else {
            out = MutableComponent.create(c.getContents());
        }
        out.setStyle(c.getStyle());
        for (Component sibling : c.getSiblings()) {
            out.append(hidePositions(sibling));
        }
        return out;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeComponent(portal);
        buf.writeVarInt(options.size());
        for (Option o : options) {
            buf.writeVarInt(o.index());
            buf.writeComponent(o.label());
            buf.writeComponent(o.detail());
            buf.writeEnum(o.state());
            buf.writeBoolean(o.back());
        }
    }

    public static PortalChoice decode(FriendlyByteBuf buf) {
        Component portal = buf.readComponent();
        int n = buf.readVarInt();
        List<Option> options = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            options.add(new Option(buf.readVarInt(), buf.readComponent(), buf.readComponent(), buf.readEnum(State.class), buf.readBoolean()));
        }
        return new PortalChoice(portal, options);
    }
}
