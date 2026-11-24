package com.mrgregles.bsp_teleport.gametest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A stand-in for {@code com.mrgregles.bsp_server_utilities.api.StreamerMode} with the same static signature, so the
 * GameTest can point {@code compat/ServerUtilities.resolve} at it and go through the adapter's real lookup. Each
 * question is written into {@link #ASKED}; the answer is whether the id is in {@link #HIDDEN} at that moment.
 */
public final class FakeStreamerMode {
    static final List<String> ASKED = new ArrayList<>();
    static final Set<String> HIDDEN = new HashSet<>();
    static boolean throwOnAsk;

    private FakeStreamerMode() {
    }

    static void reset() {
        ASKED.clear();
        HIDDEN.clear();
        throwOnAsk = false;
    }

    public static boolean hidesNow(String id) {
        ASKED.add(id);
        if (throwOnAsk) {
            throw new IllegalStateException("stand-in failure");
        }
        return HIDDEN.contains(id);
    }

    /** The right name with the wrong return type: the lookup must refuse it. */
    public static final class WrongSignature {
        private WrongSignature() {
        }

        public static Boolean hidesNow(String id) {
            return Boolean.TRUE;
        }
    }
}
