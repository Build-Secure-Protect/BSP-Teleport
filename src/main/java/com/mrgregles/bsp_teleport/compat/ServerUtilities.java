package com.mrgregles.bsp_teleport.compat;

import com.mrgregles.bsp_teleport.BSPTeleport;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * BSP-Server Utilities, optional at runtime and never compiled against (its request SU-TP2). Its Streamer Mode draws a
 * second, clean picture of the game for OBS; while it draws that picture, the band and the portal screen ask here whether
 * the streamer hid their coordinates, and draw a placeholder instead of the numbers when so.
 *
 * <p>{@code StreamerMode.hidesNow(String)} is looked up once by class name, on the first question. Absent mod, failed
 * lookup or a throw from the other mod: the answer is false (the numbers are drawn). Never keep the answer: it is true
 * only while the stream picture is being drawn, and the first question with an id is also how Server Utilities learns
 * that this mod hides that item itself (until then it hides the whole screen in the stream).
 */
public final class ServerUtilities {
    public static final String MODID = "bsp_server_utilities";
    public static final String STREAMER_MODE = "com.mrgregles.bsp_server_utilities.api.StreamerMode";
    /** The x, y, z under the band's homes and warps and its TEAM tab's allies. */
    public static final String BAND_COORDINATES = "bsp_teleport:band_coordinates";
    /** The portal screen's position lines (its own position, a picked portal's, a position destination's) and the portal chooser's. */
    public static final String PORTAL_COORDINATES = "bsp_teleport:portal_coordinates";

    private static final MethodType HIDES_NOW = MethodType.methodType(boolean.class, String.class);

    private static volatile boolean looked;
    @Nullable
    private static volatile MethodHandle hidesNow;
    private static volatile boolean warned;

    private ServerUtilities() {
    }

    /**
     * Whether Server Utilities is drawing the stream picture now and the streamer hid this item. Ask every time the item
     * is drawn. False whenever Server Utilities is missing, its api could not be found, or the call fails.
     */
    public static boolean hidesNow(String id) {
        MethodHandle h = handle();
        if (h == null) {
            return false;
        }
        try {
            return (boolean) h.invokeExact(id);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                BSPTeleport.LOGGER.warn("BSP-Server Utilities' Streamer Mode could not be asked about {} (coordinates are drawn): {}", id, t.toString());
            }
            return false;
        }
    }

    @Nullable
    private static MethodHandle handle() {
        if (!looked) {
            synchronized (ServerUtilities.class) {
                if (!looked) {
                    if (ModList.get() != null && ModList.get().isLoaded(MODID)) {
                        String failure = resolve(STREAMER_MODE);
                        if (failure == null) {
                            BSPTeleport.LOGGER.info("BSP-Server Utilities found: Streamer Mode can hide the band's and the portal screen's coordinates");
                        } else {
                            BSPTeleport.LOGGER.warn("BSP-Server Utilities is loaded but its Streamer Mode api could not be used ({}): coordinates are always drawn", failure);
                        }
                    }
                    looked = true;
                }
            }
        }
        return hidesNow;
    }

    /**
     * Looks up {@code static boolean hidesNow(String)} on the named class and uses it from now on. Returns null when it
     * was found, else why not (and every answer is false). Public for the GameTest, which points it at a stand-in class.
     */
    @Nullable
    public static String resolve(String className) {
        hidesNow = null;
        warned = false;
        try {
            Class<?> api = Class.forName(className, false, ServerUtilities.class.getClassLoader());
            hidesNow = MethodHandles.publicLookup().findStatic(api, "hidesNow", HIDES_NOW);
            return null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return e.toString();
        } finally {
            // Set last, so a reader that sees the lookup done also sees its result.
            looked = true;
        }
    }

    /** Forgets the lookup, so the next question looks Server Utilities up again (the GameTest's clean-up). */
    public static void clear() {
        synchronized (ServerUtilities.class) {
            hidesNow = null;
            warned = false;
            looked = false;
        }
    }

    public static boolean isPresent() {
        return handle() != null;
    }
}
