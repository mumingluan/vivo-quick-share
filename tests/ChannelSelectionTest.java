package com.axuan.vivoquickshare;

import java.util.Arrays;
import java.util.List;

public final class ChannelSelectionTest {
    private static int checks;

    private static List<Integer> list(Integer... channels) {
        return Arrays.asList(channels);
    }

    private static void same(int mhz, List<?> mlo, List<?> channels, boolean dbs) {
        if (ChannelSelection.select(mhz, mlo, channels, dbs) != channels)
            throw new AssertionError("Expected original for " + mhz + " " + mlo + " " + channels);
        checks++;
    }

    private static void expect(int mhz, List<?> mlo, List<Integer> channels, List<Integer> expected) {
        Object[] original = channels.toArray();
        List<?> actual = ChannelSelection.select(mhz, mlo, channels, true);
        if (!expected.equals(actual) || !Arrays.equals(original, channels.toArray()))
            throw new AssertionError(mhz + " " + channels + " -> " + actual);
        checks++;
    }

    public static void main(String[] args) {
        expect(5785, list(), list(149), list(6));
        expect(5180, list(2), list(44, 149), list(6));
        expect(5745, list(2), list(6, 44), list(6));
        expect(2412, list(1), list(6, 149, 44), list(149, 44));
        expect(2437, list(), list(44, 6), list(44));
        expect(2462, list(), list(44, 6, 149), list(44, 149));
        same(2412, list(), list(149), true);
        same(2412, list(), list(6), true);
        same(2412, list(1, 2), list(6, 149), true);
        same(2412, list(1, 8), list(6, 149), true);
        same(5785, list(1, 2), list(149), true);
        same(5785, list(16), list(149), true);
        same(5785, list(), list(149), false);
        same(2412, list(), list(6, 149), false);
        same(5955, list(), list(149), true);
        same(0, list(), list(149), true);
        same(5785, null, list(149), true);
        same(5785, list(), null, true);
        same(5785, list(), list(), true);
        same(5785, list(), list(149, 36), true);
        same(5785, list(), Arrays.asList(44, "149"), true);
        same(5785, Arrays.asList("2"), list(149), true);
        System.out.println(checks + " checks passed");
    }
}
