package com.mrgregles.bsp_teleport.gametest;

import com.mrgregles.bsp_teleport.BSPTeleport;
import com.mrgregles.bsp_teleport.compat.ServerUtilities;
import com.mrgregles.bsp_teleport.data.Position;
import com.mrgregles.bsp_teleport.portal.PortalChoice;
import com.mrgregles.bsp_teleport.portal.PortalDestination;
import com.mrgregles.bsp_teleport.portal.Portals;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * GameTests for request SU-TP2 from BSP-Server Utilities: the band and the portal screen ask Streamer Mode, by class
 * name, whether to hide their coordinates. The dev run has no Server Utilities; the later tests point the adapter's real
 * lookup at {@link FakeStreamerMode}. The drawing itself is client side and not tested here.
 */
@GameTestHolder(BSPTeleport.MODID)
@PrefixGameTestTemplate(false)
public class StreamerModeGameTests {
    private static final String EMPTY = "empty";

    @GameTest(template = EMPTY)
    public static void without_server_utilities_coordinates_are_never_hidden(GameTestHelper h) {
        if (ModList.get().isLoaded(ServerUtilities.MODID)) {
            h.fail("this test expects a dev run without bsp_server_utilities");
            return;
        }
        ServerUtilities.clear();
        try {
            if (ServerUtilities.hidesNow(ServerUtilities.BAND_COORDINATES) || ServerUtilities.hidesNow(ServerUtilities.PORTAL_COORDINATES)) {
                h.fail("a missing Server Utilities must answer false");
                return;
            }
            if (ServerUtilities.isPresent()) {
                h.fail("the adapter should report itself absent");
                return;
            }
        } finally {
            ServerUtilities.clear();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public static void a_missing_class_or_a_wrong_signature_answers_false(GameTestHelper h) {
        try {
            if (ServerUtilities.resolve("com.mrgregles.bsp_server_utilities.api.NoSuchClass") == null) {
                h.fail("a missing class should not resolve");
                return;
            }
            if (ServerUtilities.hidesNow(ServerUtilities.BAND_COORDINATES)) {
                h.fail("a missing class must answer false");
                return;
            }
            if (ServerUtilities.resolve(FakeStreamerMode.WrongSignature.class.getName()) == null) {
                h.fail("hidesNow returning Boolean instead of boolean should not resolve");
                return;
            }
            if (ServerUtilities.hidesNow(ServerUtilities.BAND_COORDINATES)) {
                h.fail("a wrong signature must answer false");
                return;
            }
        } finally {
            ServerUtilities.clear();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public static void every_draw_asks_again_and_a_failure_answers_false(GameTestHelper h) {
        FakeStreamerMode.reset();
        try {
            String failure = ServerUtilities.resolve(FakeStreamerMode.class.getName());
            if (failure != null) {
                h.fail("the stand-in should resolve: " + failure);
                return;
            }
            // The band's coordinates hidden, the portal screen's not.
            FakeStreamerMode.HIDDEN.add(ServerUtilities.BAND_COORDINATES);
            if (!ServerUtilities.hidesNow(ServerUtilities.BAND_COORDINATES)) {
                h.fail("the band's coordinates should be hidden");
                return;
            }
            if (ServerUtilities.hidesNow(ServerUtilities.PORTAL_COORDINATES)) {
                h.fail("the portal screen's coordinates should be shown");
                return;
            }
            // The next frame is the player's own window: the answer changes, and nothing kept the old one.
            FakeStreamerMode.HIDDEN.clear();
            if (ServerUtilities.hidesNow(ServerUtilities.BAND_COORDINATES)) {
                h.fail("the answer was kept from the frame before");
                return;
            }
            // A throw from the other mod answers false and does not reach the screen.
            FakeStreamerMode.HIDDEN.add(ServerUtilities.PORTAL_COORDINATES);
            FakeStreamerMode.throwOnAsk = true;
            if (ServerUtilities.hidesNow(ServerUtilities.PORTAL_COORDINATES)) {
                h.fail("a failing call must answer false");
                return;
            }
            // And the adapter keeps asking after a failure.
            FakeStreamerMode.throwOnAsk = false;
            if (!ServerUtilities.hidesNow(ServerUtilities.PORTAL_COORDINATES)) {
                h.fail("after a failure the next question should be asked again");
                return;
            }
            List<String> expected = List.of(ServerUtilities.BAND_COORDINATES, ServerUtilities.PORTAL_COORDINATES,
                    ServerUtilities.BAND_COORDINATES, ServerUtilities.PORTAL_COORDINATES, ServerUtilities.PORTAL_COORDINATES);
            if (!FakeStreamerMode.ASKED.equals(expected)) {
                h.fail("every question should reach Streamer Mode once, got " + FakeStreamerMode.ASKED);
                return;
            }
        } finally {
            FakeStreamerMode.reset();
            ServerUtilities.clear();
        }
        h.succeed();
    }

    /**
     * The portal chooser's text (SU-TP2): the server's own label and detail for a position destination, sent through the
     * chooser's packet as the client gets them, lose every digit of their x, y, z and read "position • • •"; a label an
     * admin typed and other destinations come back unchanged.
     */
    @GameTest(template = EMPTY)
    public static void the_portal_chooser_hides_a_position_destinations_coordinates(GameTestHelper h) {
        PortalDestination plain = PortalDestination.position(new Position("BSP-Far", "minecraft:overworld", 1234.5, 77, -5678.2, 0, 0));
        PortalDestination named = new PortalDestination(PortalDestination.Kind.POSITION, "", plain.position(), "Market");
        PortalDestination random = PortalDestination.random("BSP-Far");
        PortalChoice sent = new PortalChoice(Component.literal("Gate"), List.of(
                new PortalChoice.Option(0, Portals.labelOf(plain), Component.translatable("message.bsp_teleport.portal.leads_to", Portals.ownName(plain), "BSP-Far"), PortalChoice.State.OK, false),
                new PortalChoice.Option(1, Portals.labelOf(named), Component.translatable("message.bsp_teleport.portal.leads_to", Portals.ownName(named), "BSP-Far"), PortalChoice.State.OK, false),
                new PortalChoice.Option(2, Portals.labelOf(random), Portals.ownName(random), PortalChoice.State.OK, false)));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        sent.encode(buf);
        PortalChoice got = PortalChoice.decode(buf);
        for (int i = 0; i < 2; i++) {
            for (Component c : List.of(got.options().get(i).label(), got.options().get(i).detail())) {
                String before = Component.Serializer.toJson(c);
                String after = Component.Serializer.toJson(PortalChoice.hidePositions(c));
                boolean position = before.contains(PortalChoice.POSITION_AT);
                for (String digits : List.of("1234", "77", "-5678")) {
                    if (after.contains(digits)) {
                        h.fail("option " + i + " still carries " + digits + ": " + after);
                        return;
                    }
                }
                if (position != after.contains(PortalChoice.POSITION_HIDDEN) || after.contains(PortalChoice.POSITION_AT)) {
                    h.fail("option " + i + " should read position \u2022 \u2022 \u2022 exactly where it read position x, y, z: " + before + " -> " + after);
                    return;
                }
                if (!position && !after.equals(before)) {
                    h.fail("option " + i + " without a position changed: " + before + " -> " + after);
                    return;
                }
            }
        }
        if (!Component.Serializer.toJson(got.options().get(0).detail()).contains(PortalChoice.POSITION_AT)
                || !Component.Serializer.toJson(got.options().get(1).detail()).contains("BSP-Far")) {
            h.fail("the test's own setup is wrong: the packet should keep the position piece and the server");
            return;
        }
        if (!"Market".equals(PortalChoice.hidePositions(got.options().get(1).label()).getString())) {
            h.fail("a label an admin typed should stay as typed");
            return;
        }
        Component other = got.options().get(2).detail();
        if (!Component.Serializer.toJson(PortalChoice.hidePositions(other)).equals(Component.Serializer.toJson(other))) {
            h.fail("a random destination's text should not change");
            return;
        }
        h.succeed();
    }
}
