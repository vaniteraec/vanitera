package com.stradaos.launcher;

final class LaneGuidance {
    private static final int VALID = 256;

    private LaneGuidance() { }

    /** -1 = left, 1 = right, 0 = no clear edge recommendation. */
    static int requiredSide(int[] lanes) {
        if (lanes == null || lanes.length < 2) return 0;
        int first = -1, last = -1;
        for (int i = 0; i < lanes.length; i++) {
            if ((lanes[i] & VALID) != 0) {
                if (first < 0) first = i;
                last = i;
            }
        }
        if (first < 0 || first == 0 && last == lanes.length - 1) return 0;
        for (int i = first; i <= last; i++) if ((lanes[i] & VALID) == 0) return 0;
        if (first == 0) return -1;
        if (last == lanes.length - 1) return 1;
        return 0;
    }
}
