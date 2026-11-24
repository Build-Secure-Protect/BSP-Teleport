package com.mrgregles.bsp_teleport.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SR15: the season reset's flags are read by reflection, and anything but a getter answering true reads as false. */
class SeasonResetFlagTest {
    public static class NewEvent {
        public boolean isSeasonReset() {
            return true;
        }

        public boolean isOrigin() {
            return false;
        }

        public Boolean isBoxed() {
            return Boolean.TRUE;
        }

        public String isText() {
            return "true";
        }

        public boolean isThrowing() {
            throw new IllegalStateException("broken getter");
        }

        public long getResetMs() {
            return 1_700_000_000_000L;
        }
    }

    public static class OldEvent {
        public boolean isFullReset() {
            return true;
        }
    }

    @Test
    void a_getter_answering_true_reads_as_true() {
        assertTrue(BspCore.flag(new NewEvent(), "isSeasonReset"));
        assertTrue(BspCore.flag(new NewEvent(), "isBoxed"));
    }

    @Test
    void false_a_missing_getter_or_a_broken_one_reads_as_false() {
        assertFalse(BspCore.flag(new NewEvent(), "isOrigin"));
        assertFalse(BspCore.flag(new OldEvent(), "isSeasonReset"));
        assertFalse(BspCore.flag(new OldEvent(), "isOrigin"));
        assertFalse(BspCore.flag(new NewEvent(), "isText"));
        assertFalse(BspCore.flag(new NewEvent(), "isThrowing"));
    }

    @Test
    void the_reset_time_is_read_and_a_missing_one_is_zero() {
        assertEquals(1_700_000_000_000L, BspCore.longValue(new NewEvent(), "getResetMs"));
        assertEquals(0L, BspCore.longValue(new OldEvent(), "getResetMs"));
        assertEquals(0L, BspCore.longValue(new NewEvent(), "isOrigin"));
    }
}
